// Aseprite
// Copyright (C) 2026  Igara Studio S.A.
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

package org.aseprite.android;

import android.app.AlertDialog;
import android.app.NativeActivity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.system.Os;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.window.OnBackInvokedDispatcher;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class AsepriteActivity extends NativeActivity {
    private static final String TAG = "aseprite";
    private static final int REQUEST_DOCUMENT = 1;
    private static final int PICK_MULTIPLE = 1;
    private static final int PICK_FOLDER = 2;
    private static final int PICK_SAVE = 3;
    private static final int PICK_SAVE_FOLDER = 4;

    static {
        // Load the library before NativeActivity does it, so the JNI
        // methods (native*) can be found from Java.
        System.loadLibrary("aseprite");
    }

    // Implemented in laf/os/android/android_app.cpp
    private static native void nativeOnTextInput(String text);
    private static native void nativeOnOpenFile(String path);
    private static native void nativeOnBackPressed();
    private static native void nativeOnDocumentPickerResult(String[] paths);
    private static native void nativeOnImeKey(int keyCode, int action, int metaState);
    private static native void nativeOnDeleteSurroundingText(int beforeLength, int afterLength,
                                                             boolean codePoints);

    private TextInputView mInputView;
    private ClipboardManager mClipboard;
    private Uri mOwnClipboardImage;
    private boolean mKeyboardVisible = false;
    private boolean mPickerOutstanding;
    private int mPickerType;
    private String mPickerSaveName;
    private volatile String mDocumentError = "";
    private final java.util.concurrent.ExecutorService mDocumentExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setupEnvironment();

        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        mClipboard = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        if (savedInstanceState != null) {
            mPickerOutstanding = savedInstanceState.getBoolean("pickerOutstanding");
            mPickerType = savedInstanceState.getInt("pickerType");
            mPickerSaveName = savedInstanceState.getString("pickerSaveName");
        }

        // Hidden view used to receive text from the on-screen keyboard
        mInputView = new TextInputView(this);
        addContentView(mInputView, new ViewGroup.LayoutParams(1, 1));
        if (mKeyboardVisible)
            showSoftKeyboard(true);

        // The back button/gesture is converted to the Esc key (on
        // Android 13+ the back key event is not delivered to the
        // native input queue when predictive back is enabled)
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                () -> nativeOnBackPressed());
        }

        handleIntent(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("pickerOutstanding", mPickerOutstanding);
        state.putInt("pickerType", mPickerType);
        state.putString("pickerSaveName", mPickerSaveName);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        updateHomeDirectory();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus)
            hideSystemBars();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Android < 13: the back key is converted to Esc in the native
        // code, this is called only if the native code didn't handle it.
        nativeOnBackPressed();
    }

    // ------------------------------------------------------------------
    // Environment & data files

    private void setupEnvironment() {
        File filesDir = getFilesDir();
        File appDir = new File(filesDir, "aseprite");
        File dataDir = new File(appDir, "data");

        extractDataIfNeeded(appDir, dataDir);

        try {
            // $BINDIR = files/aseprite, so data files are located in
            // files/aseprite/data (see ResourceFinder::includeDataDir())
            Os.setenv("LAF_APP_PATH", new File(appDir, "aseprite").getAbsolutePath(), true);
            // User configuration in files/aseprite (aseprite.ini,
            // extensions, palettes, etc.)
            Os.setenv("ASEPRITE_USER_FOLDER", appDir.getAbsolutePath(), true);
            Os.setenv("XDG_CONFIG_HOME", filesDir.getAbsolutePath(), true);
            Os.setenv("TMPDIR", getCacheDir().getAbsolutePath(), true);
            Os.setenv("LAF_DOCUMENTS_DIR", documentDirectory().getAbsolutePath(), true);
            Os.unsetenv("ASEPRITE_ANDROID_TEST_SCRIPT");
            if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
                getIntent() != null) {
                String scriptName = getIntent().getStringExtra("org.aseprite.android.TEST_SCRIPT");
                if (scriptName != null) {
                    File script = new File(scriptName).getCanonicalFile();
                    if (script.isFile() && script.getPath().startsWith(
                            filesDir.getCanonicalPath() + File.separator))
                        Os.setenv("ASEPRITE_ANDROID_TEST_SCRIPT", script.getPath(), true);
                }
            }
        }
        catch (Exception ex) {
            Log.e(TAG, "Cannot set environment variables", ex);
        }

        updateHomeDirectory();
    }

    // The native file selector can still browse the application's own files.
    private void updateHomeDirectory() {
        File home = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (home == null)
            home = new File(getFilesDir(), "documents");
        home.mkdirs();
        try {
            Os.setenv("HOME", home.getAbsolutePath(), true);
        }
        catch (Exception ex) {
            Log.e(TAG, "Cannot set HOME", ex);
        }
    }

    private void extractDataIfNeeded(File appDir, File dataDir) {
        String version = "unknown";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionCode + "-" + info.lastUpdateTime;
        }
        catch (PackageManager.NameNotFoundException ignored) {
        }

        File versionFile = new File(dataDir, ".android-version");
        if (versionFile.exists() && version.equals(readFile(versionFile)))
            return;

        File staging = new File(appDir, ".data-install");
        File previous = new File(appDir, ".data-previous");
        deleteRecursive(staging);
        if (!staging.isDirectory() && !staging.mkdirs())
            throw new IllegalStateException("Cannot prepare the Aseprite data directory");

        try (InputStream raw = getAssets().open("data.zip");
             ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw, 65536))) {
            Log.i(TAG, "Installing Aseprite data files to " + dataDir);
            byte[] buffer = new byte[65536];
            ZipEntry entry;
            String rootPath = staging.getCanonicalPath() + File.separator;
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(staging, entry.getName());
                if (!out.getCanonicalPath().startsWith(rootPath))
                    throw new IOException("Invalid data archive entry");
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs())
                        throw new IOException("Cannot create " + out);
                    continue;
                }
                File parent = out.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs())
                    throw new IOException("Cannot create " + parent);
                try (OutputStream output = new FileOutputStream(out)) {
                    int count;
                    while ((count = zip.read(buffer)) != -1)
                        output.write(buffer, 0, count);
                }
            }
            File stagedData = new File(staging, "data");
            if (!stagedData.isDirectory())
                throw new IOException("The data archive is incomplete");
            writeFile(new File(stagedData, ".android-version"), version);
            deleteRecursive(previous);
            if (dataDir.exists() && !dataDir.renameTo(previous))
                throw new IOException("Cannot replace the previous data directory");
            if (!stagedData.renameTo(dataDir)) {
                previous.renameTo(dataDir);
                throw new IOException("Cannot install the data directory");
            }
            deleteRecursive(previous);
        }
        catch (IOException ex) {
            throw new IllegalStateException("Cannot install the Aseprite data files", ex);
        }
        finally {
            deleteRecursive(staging);
        }
    }

    private static void deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children)
                    deleteRecursive(child);
            }
        }
        file.delete();
    }

    private static String readFile(File file) {
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        }
        catch (IOException ex) {
            return "";
        }
    }

    private static void writeFile(File file, String content) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.getFD().sync();
        }
    }

    // ------------------------------------------------------------------
    // Android document providers

    @SuppressWarnings("unused")
    public void showDocumentPicker(final int type, final String suggestedName,
                                   final String mimeType) {
        runOnUiThread(() -> {
            try {
                if (mPickerOutstanding) {
                    nativeOnDocumentPickerResult(null);
                    return;
                }
                mPickerOutstanding = true;
                if (type == PICK_SAVE) {
                    mPickerSaveName = safeName(new File(suggestedName == null ? "sprite.aseprite"
                                                                              : suggestedName).getName());
                    // A document URI represents one file. A tree grant is needed
                    // when exporting numbered animation frames or JSON sidecars.
                    new AlertDialog.Builder(this)
                        .setTitle(R.string.save_document)
                        .setItems(new String[]{getString(R.string.save_one_file),
                                               getString(R.string.save_export_folder)}, (dialog, choice) ->
                            launchDocumentPicker(choice == 0 ? PICK_SAVE : PICK_SAVE_FOLDER,
                                                 mPickerSaveName, mimeType))
                        .setOnCancelListener(dialog -> cancelDocumentPicker())
                        .show();
                }
                else {
                    launchDocumentPicker(type, suggestedName, mimeType);
                }
            }
            catch (RuntimeException ex) {
                reportDocumentError("Cannot open the Android document picker", ex);
                cancelDocumentPicker();
            }
        });
    }

    private void cancelDocumentPicker() {
        mPickerOutstanding = false;
        nativeOnDocumentPickerResult(null);
    }

    private void launchDocumentPicker(int type, String suggestedName, String mimeType) {
        mPickerType = type;
        Intent intent;
        if (type == PICK_FOLDER || type == PICK_SAVE_FOLDER) {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        }
        else if (type == PICK_SAVE) {
            intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            String name = safeName(suggestedName);
            intent.setType(mimeType == null || mimeType.isEmpty() ? mimeForName(name) : mimeType);
            intent.putExtra(Intent.EXTRA_TITLE, name);
        }
        else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            // Providers frequently classify .aseprite files as binary data.
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, type == PICK_MULTIPLE);
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_DOCUMENT);
        }
        catch (RuntimeException ex) {
            reportDocumentError("Cannot open the Android document picker", ex);
            cancelDocumentPicker();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_DOCUMENT)
            return;
        mPickerOutstanding = false;
        if (resultCode != RESULT_OK || data == null) {
            nativeOnDocumentPickerResult(null);
            return;
        }
        final int pickerType = mPickerType;
        final String saveName = mPickerSaveName;
        final int flags = data.getFlags();
        final java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); ++i) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null && !uris.contains(uri))
                    uris.add(uri);
            }
        }
        else if (data.getData() != null) {
            uris.add(data.getData());
        }
        mDocumentExecutor.execute(() -> {
            java.util.ArrayList<String> paths = new java.util.ArrayList<>();
            try {
                for (Uri uri : uris) {
                    persistPermission(uri, flags);
                    if (pickerType == PICK_FOLDER)
                        paths.add(stageTree(uri));
                    else if (pickerType == PICK_SAVE_FOLDER)
                        paths.add(new File(stageTree(uri), safeName(saveName)).getCanonicalPath());
                    else if (pickerType == PICK_SAVE) {
                        if (!canWrite(uri, flags))
                            throw new IOException("The selected document is not writable");
                        paths.add(stageSaveDocument(uri, saveName));
                    }
                    else
                        paths.add(stageDocument(uri, true, canWrite(uri, flags)));
                }
                nativeOnDocumentPickerResult(paths.isEmpty() ? null : paths.toArray(new String[0]));
            }
            catch (Exception ex) {
                reportDocumentError("Cannot access the selected document", ex);
                nativeOnDocumentPickerResult(null);
            }
        });
    }

    private void persistPermission(Uri uri, int flags) {
        int access = flags & (Intent.FLAG_GRANT_READ_URI_PERMISSION |
                              Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (access == 0)
            return;
        try {
            getContentResolver().takePersistableUriPermission(uri, access);
        }
        catch (SecurityException ignored) {
            // Intents from other applications can grant session-only access.
        }
    }

    private boolean canWrite(Uri uri, int flags) {
        return (flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0 ||
            checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                               Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private File documentDirectory() throws IOException {
        File dir = new File(getFilesDir(), "documents");
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create the documents directory");
        return dir;
    }

    private boolean isPrivateFile(File file) throws IOException {
        String path = file.getCanonicalPath();
        File[] roots = {getFilesDir(), getCacheDir(), getExternalFilesDir(null),
                        getExternalCacheDir()};
        for (File root : roots) {
            if (root != null && path.startsWith(root.getCanonicalPath() + File.separator))
                return true;
        }
        return false;
    }

    private String displayName(Uri uri, String fallback) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0))
                return safeName(cursor.getString(0));
        }
        catch (RuntimeException ignored) {
        }
        return safeName(fallback);
    }

    private static String safeName(String value) {
        StringBuilder cleaned = new StringBuilder();
        if (value != null) {
            for (int i = 0; i < value.length(); ++i) {
                char chr = value.charAt(i);
                cleaned.append(chr == '/' || chr == '\\' || chr < 32 || chr == 127 ? '_' : chr);
            }
        }
        String name = cleaned.toString();
        if (name.isEmpty() || name.equals(".") || name.equals(".."))
            return "sprite.aseprite";
        if (name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 180) {
            int dot = name.lastIndexOf('.');
            String suffix = dot > 0 && name.length() - dot < 20 ? name.substring(dot) : "";
            StringBuilder shortName = new StringBuilder();
            int bytes = suffix.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            int end = suffix.isEmpty() ? name.length() : dot;
            for (int i = 0; i < end;) {
                int point = name.codePointAt(i);
                String part = new String(Character.toChars(point));
                int length = part.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                if (bytes + length > 180)
                    break;
                shortName.append(part);
                bytes += length;
                i += Character.charCount(point);
            }
            name = shortName + suffix;
        }
        return name;
    }

    private static String documentKey(Uri uri) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(uri.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (int i = 0; i < 16; ++i)
                key.append(String.format(java.util.Locale.ROOT, "%02x", digest[i] & 0xff));
            return key.toString();
        }
        catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private String stageDocument(Uri uri, boolean copyContents, boolean writable) throws IOException {
        if ("file".equals(uri.getScheme())) {
            File local = new File(uri.getPath());
            if (!local.canRead())
                throw new IOException("The file cannot be read");
            // Never hand an arbitrary external file URI directly to the
            // editor: a later Save would otherwise overwrite the sender's
            // path. App-private files are already owned by this process;
            // every other file is imported into a read-only staging copy.
            if (isPrivateFile(local))
                return local.getCanonicalPath();
            File dir = new File(documentDirectory(), documentKey(uri));
            if (!dir.isDirectory() && !dir.mkdirs())
                throw new IOException("Cannot create a working document folder");
            File staged = new File(dir, safeName(local.getName()));
            try (InputStream input = new java.io.FileInputStream(local);
                 OutputStream output = new FileOutputStream(staged)) {
                copy(input, output);
                output.flush();
            }
            String path = staged.getCanonicalPath();
            if (!getSharedPreferences("documents", MODE_PRIVATE).edit()
                    .putString("uri:" + path, uri.toString())
                    .putBoolean("write:" + path, false).commit())
                throw new IOException("Cannot remember this imported file");
            return path;
        }
        File dir = new File(documentDirectory(), documentKey(uri));
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create a working document folder");
        File file = new File(dir, displayName(uri, "sprite.aseprite"));
        if (copyContents) {
            File temporary = new File(dir, ".import-" + java.util.UUID.randomUUID());
            try (InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(temporary)) {
                if (input == null)
                    throw new IOException("The document provider did not supply the file");
                copy(input, output);
                output.getFD().sync();
            }
            catch (IOException | RuntimeException ex) {
                temporary.delete();
                throw ex;
            }
            try {
                java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            }
            catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        String path = file.getCanonicalPath();
        if (!getSharedPreferences("documents", MODE_PRIVATE).edit()
                .putString("uri:" + path, uri.toString())
                .putBoolean("write:" + path, writable).commit())
            throw new IOException("Cannot remember this document location");
        return path;
    }

    private String stageSaveDocument(Uri uri, String suggestedName) throws IOException {
        String path = stageDocument(uri, false, true);
        File file = new File(path);
        // A SAVE_DOCUMENT picker normally returns a URI for a new provider
        // entry. stageDocument() intentionally does not read from that URI,
        // so there is no local source file yet. Materialize the empty working
        // file before applying a format extension; File.renameTo() cannot
        // rename a path that has not been created.
        if (!file.exists() && !file.createNewFile())
            throw new IOException("Cannot create the saved document");
        String name = file.getName();
        if (name.indexOf('.') < 0 && suggestedName != null) {
            int dot = suggestedName.lastIndexOf('.');
            if (dot > 0) {
                File renamed = new File(file.getParentFile(), name + suggestedName.substring(dot));
                String renamedPath = renamed.getCanonicalPath();
                if (!file.renameTo(renamed))
                    throw new IOException("Cannot apply the selected document extension");
                if (!getSharedPreferences("documents", MODE_PRIVATE).edit()
                        .remove("uri:" + path).remove("write:" + path)
                        .putString("uri:" + renamedPath, uri.toString())
                        .putBoolean("write:" + renamedPath, true).commit())
                    throw new IOException("Cannot remember the saved document location");
                path = renamedPath;
            }
        }
        return path;
    }

    private String stageTree(Uri uri) throws IOException {
        File dir = new File(new File(documentDirectory(), "folders"), documentKey(uri));
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create a working folder");
        String path = dir.getCanonicalPath();
        if (!getSharedPreferences("documents", MODE_PRIVATE).edit()
                .putString("tree:" + path, uri.toString()).commit())
            throw new IOException("Cannot remember this document folder");
        return path;
    }

    // Called after the native file operation has finished writing its local
    // file. The caller is a native worker, so provider I/O stays off the UI thread.
    @SuppressWarnings("unused")
    public synchronized boolean commitDocument(String localPath) {
        mDocumentError = "";
        try {
            File local = new File(localPath).getCanonicalFile();
            android.content.SharedPreferences prefs = getSharedPreferences("documents", MODE_PRIVATE);
            String uriValue = prefs.getString("uri:" + local.getPath(), null);
            Uri uri = null;
            if (uriValue != null) {
                if (!prefs.getBoolean("write:" + local.getPath(), false))
                    throw new IOException("This document is read-only. Use Save As to choose a writable copy.");
                uri = Uri.parse(uriValue);
            }
            else {
                String bestRoot = null;
                String treeValue = null;
                for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                    if (!entry.getKey().startsWith("tree:") || !(entry.getValue() instanceof String))
                        continue;
                    String root = entry.getKey().substring(5);
                    if (local.getPath().startsWith(root + File.separator) &&
                        (bestRoot == null || root.length() > bestRoot.length())) {
                        bestRoot = root;
                        treeValue = (String)entry.getValue();
                    }
                }
                if (bestRoot != null) {
                    uri = treeDocument(Uri.parse(treeValue), local.getPath().substring(bestRoot.length() + 1));
                }
                else {
                    // An output beside a single-file grant cannot be written
                    // to that provider without a separately selected folder.
                    for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                        if (entry.getKey().startsWith("uri:")) {
                            File mapped = new File(entry.getKey().substring(4));
                            if (local.getParentFile().equals(mapped.getParentFile()))
                                throw new IOException("Choose an export folder in Save As to save multiple files.");
                        }
                    }
                }
            }
            if (uri == null)
                return true;
            try (InputStream input = new java.io.FileInputStream(local);
                 OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null)
                    throw new IOException("The document provider did not accept the save");
                copy(input, output);
                output.flush();
            }
            return true;
        }
        catch (IOException | RuntimeException ex) {
            reportDocumentError("Cannot save to the selected document", ex);
            return false;
        }
    }

    private Uri treeDocument(Uri tree, String relativePath) throws IOException {
        String[] parts = relativePath.split("/");
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        for (int i = 0; i < parts.length; ++i) {
            boolean folder = i + 1 < parts.length;
            Uri child = findTreeChild(tree, parent, parts[i]);
            if (child == null)
                child = DocumentsContract.createDocument(getContentResolver(), parent,
                    folder ? DocumentsContract.Document.MIME_TYPE_DIR : mimeForName(parts[i]), parts[i]);
            if (child == null)
                throw new IOException("Cannot create " + parts[i] + " in the selected folder");
            parent = child;
        }
        return parent;
    }

    private Uri findTreeChild(Uri tree, Uri parent, String name) throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,
            DocumentsContract.getDocumentId(parent));
        try (Cursor cursor = getContentResolver().query(children,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                             DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    if (name.equals(cursor.getString(1)))
                        return DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                }
            }
        }
        catch (RuntimeException ex) {
            throw new IOException("Cannot read the selected folder", ex);
        }
        return null;
    }

    @SuppressWarnings("unused")
    public String getDocumentError() {
        return mDocumentError;
    }

    private void reportDocumentError(String message, Exception ex) {
        final String error = message + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
        mDocumentError = error;
        Log.e(TAG, error, ex);
        runOnUiThread(() -> android.widget.Toast.makeText(this, error,
            android.widget.Toast.LENGTH_LONG).show());
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[65536];
        int count;
        while ((count = input.read(buffer)) != -1)
            output.write(buffer, 0, count);
    }

    static String mimeForName(String name) {
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        if (extension.equals("aseprite") || extension.equals("ase"))
            return "application/x-aseprite";
        if (extension.equals("lua"))
            return "text/x-lua";
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return mime == null ? "application/octet-stream" : mime;
    }

    private void handleIntent(Intent intent) {
        if (intent == null)
            return;
        java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) || Intent.ACTION_EDIT.equals(action)) {
            if (intent.getData() != null)
                uris.add(intent.getData());
        }
        else if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null)
                uris.add(uri);
        }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            java.util.ArrayList<Uri> streams = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (streams != null)
                uris.addAll(streams);
        }
        if (uris.isEmpty())
            return;
        int flags = intent.getFlags();
        intent.setAction(Intent.ACTION_MAIN);
        mDocumentExecutor.execute(() -> {
            for (Uri uri : uris) {
                try {
                    persistPermission(uri, flags);
                    nativeOnOpenFile(stageDocument(uri, true, canWrite(uri, flags)));
                }
                catch (Exception ex) {
                    reportDocumentError("Cannot open the shared document", ex);
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // UI helpers

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        View decor = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = decor.getWindowInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
        else {
            decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    // ------------------------------------------------------------------
    // Methods called from the native code (JNI)

    @SuppressWarnings("unused")
    public void showSoftKeyboard(final boolean state) {
        runOnUiThread(() -> {
            mKeyboardVisible = state;
            if (mInputView == null)
                return;
            InputMethodManager imm =
                (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm == null)
                return;
            if (state) {
                mInputView.setFocusableInTouchMode(true);
                mInputView.requestFocus();
                imm.showSoftInput(mInputView, InputMethodManager.SHOW_IMPLICIT);
            }
            else {
                imm.hideSoftInputFromWindow(mInputView.getWindowToken(), 0);
                mInputView.clearFocus();
                hideSystemBars();
            }
        });
    }

    @SuppressWarnings("unused")
    public int getUnicodeChar(int keyCode, int metaState) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode).getUnicodeChar(metaState);
    }

    @SuppressWarnings("unused")
    public void hapticFeedback() {
        runOnUiThread(() -> getWindow().getDecorView().performHapticFeedback(
            HapticFeedbackConstants.LONG_PRESS));
    }

    @SuppressWarnings("unused")
    public boolean openUrl(String url) {
        if (url == null)
            return false;
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        final Intent intent;
        try {
            if (scheme == null || "file".equalsIgnoreCase(scheme)) {
                File file = new File(scheme == null ? url : uri.getPath());
                if (!file.isFile())
                    return false;
                Uri shared = AsepriteFileProvider.uriForFile(this, file);
                intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(shared, mimeForName(file.getName()))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri(file.getName(), shared));
            }
            else if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme) ||
                     "mailto".equalsIgnoreCase(scheme)) {
                intent = new Intent(Intent.ACTION_VIEW, uri);
            }
            else {
                return false;
            }
            runOnUiThread(() -> {
                try {
                    startActivity(intent);
                }
                catch (RuntimeException ex) {
                    reportDocumentError("No application could open this item", ex);
                }
            });
            return true;
        }
        catch (IOException | RuntimeException ex) {
            reportDocumentError("Cannot open this item", ex);
            return false;
        }
    }

    @SuppressWarnings("unused")
    public boolean shareFile(String path) {
        try {
            File file = new File(path);
            Uri uri = AsepriteFileProvider.uriForFile(this, file);
            Intent intent = new Intent(Intent.ACTION_SEND)
                .setType(mimeForName(file.getName()))
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri(file.getName(), uri));
            runOnUiThread(() -> {
                try {
                    startActivity(Intent.createChooser(intent, getString(R.string.share_document)));
                }
                catch (RuntimeException ex) {
                    reportDocumentError("Cannot share this file", ex);
                }
            });
            return true;
        }
        catch (IOException | RuntimeException ex) {
            reportDocumentError("Cannot share this file", ex);
            return false;
        }
    }

    @SuppressWarnings("unused")
    public boolean setClipboardText(String text) {
        try {
            mClipboard.setPrimaryClip(ClipData.newPlainText("Aseprite", text));
            return true;
        }
        catch (Exception ex) {
            return false;
        }
    }

    @SuppressWarnings("unused")
    public String getClipboardText() {
        try {
            ClipData clip = mClipboard.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence text = clip.getItemAt(0).coerceToText(this);
                if (text != null)
                    return text.toString();
            }
        }
        catch (Exception ignored) {
        }
        return null;
    }

    @SuppressWarnings("unused")
    public boolean setClipboardImage(String path) {
        try {
            File file = new File(path);
            Uri uri = AsepriteFileProvider.uriForFile(this, file);
            return onUiThread(() -> {
                mClipboard.setPrimaryClip(ClipData.newUri(getContentResolver(), "Aseprite image", uri));
                mOwnClipboardImage = uri;
                return true;
            }, false);
        }
        catch (IOException | RuntimeException ex) {
            Log.w(TAG, "Cannot publish the clipboard image", ex);
            return false;
        }
    }

    @SuppressWarnings("unused")
    public boolean hasClipboardImage() {
        return onUiThread(() -> {
            android.content.ClipDescription description = mClipboard.getPrimaryClipDescription();
            return description != null && description.hasMimeType("image/*");
        }, false);
    }

    @SuppressWarnings("unused")
    public boolean isOwnClipboardImage() {
        return onUiThread(() -> {
            if (mOwnClipboardImage == null)
                return false;
            ClipData clip = mClipboard.getPrimaryClip();
            return clip != null && clip.getItemCount() > 0 &&
                mOwnClipboardImage.equals(clip.getItemAt(0).getUri());
        }, false);
    }

    @SuppressWarnings("unused")
    public String getClipboardImage() {
        Uri uri = onUiThread(() -> {
            ClipData clip = mClipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0)
                return null;
            Uri image = clip.getItemAt(0).getUri();
            if (image == null || !"content".equals(image.getScheme()))
                return null;
            String type = getContentResolver().getType(image);
            return clip.getDescription().hasMimeType("image/*") ||
                (type != null && type.startsWith("image/")) ? image : null;
        }, null);
        if (uri == null)
            return null;
        File directory = new File(getCacheDir(), "clipboard");
        if (!directory.isDirectory() && !directory.mkdirs())
            return null;
        String mime = null;
        try {
            mime = getContentResolver().getType(uri);
        }
        catch (RuntimeException ex) {
            Log.w(TAG, "Cannot read the clipboard image type", ex);
        }
        String extension = mime == null ? "img"
            : android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (extension == null || !extension.matches("[A-Za-z0-9]+"))
            extension = "img";
        File file = new File(directory, "paste-" + java.util.UUID.randomUUID() + "." + extension);
        try (InputStream input = getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(file)) {
            if (input == null)
                throw new IOException("Clipboard image is unavailable");
            byte[] buffer = new byte[65536];
            long total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 128L * 1024 * 1024)
                    throw new IOException("Clipboard image exceeds 128 MiB");
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
            return file.getAbsolutePath();
        }
        catch (IOException | RuntimeException ex) {
            file.delete();
            Log.w(TAG, "Cannot read the clipboard image", ex);
            return null;
        }
    }

    private <T> T onUiThread(java.util.concurrent.Callable<T> action, T failure) {
        try {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                return action.call();
            java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(action);
            runOnUiThread(task);
            return task.get(3, java.util.concurrent.TimeUnit.SECONDS);
        }
        catch (Exception ex) {
            Log.w(TAG, "Cannot access the Android clipboard", ex);
            return failure;
        }
    }

    // Called from TextInputView (UI thread)
    static void sendText(String text) {
        nativeOnTextInput(text);
    }

    static void deleteSurroundingText(int beforeLength, int afterLength, boolean codePoints) {
        // Resolve lengths against the native widget's current text and caret,
        // including edits and cursor movement made outside the IME.
        nativeOnDeleteSurroundingText(beforeLength, afterLength, codePoints);
    }

    static void sendImeKey(int keyCode, int action, int metaState) {
        nativeOnImeKey(keyCode, action, metaState);
    }
}
