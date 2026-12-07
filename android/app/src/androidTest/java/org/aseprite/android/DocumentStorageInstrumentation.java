package org.aseprite.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class DocumentStorageInstrumentation extends Instrumentation {
    private int mPassed;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN)
                .setClassName(getTargetContext().getPackageName(), AsepriteActivity.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            AsepriteActivity activity = (AsepriteActivity)startActivitySync(launch);
            waitForIdleSync();
            exerciseStorage(activity);
            result.putString("stream", "\nPASS: " + mPassed + " document storage assertions\n");
            finish(Activity.RESULT_OK, result);
        }
        catch (Throwable error) {
            result.putString("stream", "\nFAIL: " + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
        ++mPassed;
    }

    private static String read(Context context, Uri uri) throws Exception {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1)
                bytes.write(buffer, 0, count);
            return bytes.toString("UTF-8");
        }
    }

    private void exerciseStorage(AsepriteActivity activity) throws Exception {
        Uri tree = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.AUTHORITY, "root");
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, "root");
        String session = "run-" + System.currentTimeMillis();
        Uri folder = DocumentsContract.createDocument(activity.getContentResolver(), root,
            DocumentsContract.Document.MIME_TYPE_DIR, session);
        Uri file = DocumentsContract.createDocument(activity.getContentResolver(), folder,
            "application/x-aseprite", "warna-\ud83c\udfa8.aseprite");
        try (OutputStream output = activity.getContentResolver().openOutputStream(file, "wt")) {
            output.write("original".getBytes(StandardCharsets.UTF_8));
        }
        Method stage = AsepriteActivity.class.getDeclaredMethod("stageDocument", Uri.class,
            boolean.class, boolean.class);
        stage.setAccessible(true);
        String localPath = (String)stage.invoke(activity, file, true, true);
        File local = new File(localPath);
        check(local.isFile(), "Selected document was not staged");
        check(local.getName().equals("warna-\ud83c\udfa8.aseprite"), "Unicode filename changed");
        check(new String(Files.readAllBytes(local.toPath()), StandardCharsets.UTF_8).equals("original"),
            "Import bytes differ");
        Files.write(local.toPath(), "updated".getBytes(StandardCharsets.UTF_8));
        check(activity.commitDocument(localPath), "Save failed: " + activity.getDocumentError());
        check(read(activity, file).equals("updated"), "Save did not update the original provider URI");

        // URI grants and staging names must survive Activity/process recreation.
        check(activity.getSharedPreferences("documents", Context.MODE_PRIVATE)
                .getString("uri:" + localPath, "").equals(file.toString()), "URI mapping was not persisted");

        Uri other = DocumentsContract.createDocument(activity.getContentResolver(), root,
            "application/x-aseprite", local.getName());
        String otherPath = (String)stage.invoke(activity, other, true, true);
        check(!otherPath.equals(localPath), "Equal names from different URIs collide");

        stage.invoke(activity, file, true, false);
        Files.write(local.toPath(), "unsaved".getBytes(StandardCharsets.UTF_8));
        check(!activity.commitDocument(localPath), "Read-only grant incorrectly reported success");
        check(read(activity, file).equals("updated"), "Read-only document was modified");

        File sibling = new File(local.getParentFile(), "frame0002.png");
        Files.write(sibling.toPath(), "extra frame".getBytes(StandardCharsets.UTF_8));
        check(!activity.commitDocument(sibling.getPath()),
            "A single-document grant silently accepted an unexported sibling");

        Uri noSuffix = DocumentsContract.createDocument(activity.getContentResolver(), folder,
            "application/x-aseprite", "no-suffix");
        Method stageSave = AsepriteActivity.class.getDeclaredMethod("stageSaveDocument", Uri.class,
            String.class);
        stageSave.setAccessible(true);
        String savePath = (String)stageSave.invoke(activity, noSuffix, "sprite.aseprite");
        check(savePath.endsWith("no-suffix.aseprite"), "Save format extension was lost");
        Files.write(new File(savePath).toPath(), "save as".getBytes(StandardCharsets.UTF_8));
        check(activity.commitDocument(savePath) && read(activity, noSuffix).equals("save as"),
            "Extension fallback lost the provider URI mapping");

        Method stageTree = AsepriteActivity.class.getDeclaredMethod("stageTree", Uri.class);
        stageTree.setAccessible(true);
        Uri folderTree = DocumentsContract.buildTreeDocumentUri(TestDocumentsProvider.AUTHORITY,
            DocumentsContract.getDocumentId(folder));
        String treePath = (String)stageTree.invoke(activity, folderTree);
        File frame = new File(treePath, "frames/frame0001.png");
        frame.getParentFile().mkdirs();
        Files.write(frame.toPath(), "frame bytes".getBytes(StandardCharsets.UTF_8));
        File metadata = new File(treePath, "sheet.json");
        Files.write(metadata.toPath(), "{\"frames\":1}".getBytes(StandardCharsets.UTF_8));
        check(activity.commitDocument(frame.getPath()), "Sequence save failed: " + activity.getDocumentError());
        check(activity.commitDocument(metadata.getPath()), "Sidecar save failed: " + activity.getDocumentError());
        Uri exportedFrame = DocumentsContract.buildDocumentUriUsingTree(folderTree,
            DocumentsContract.getDocumentId(folder) + "/frames/frame0001.png");
        Uri exportedMetadata = DocumentsContract.buildDocumentUriUsingTree(folderTree,
            DocumentsContract.getDocumentId(folder) + "/sheet.json");
        check(read(activity, exportedFrame).equals("frame bytes"), "Sequence frame was not exported");
        check(read(activity, exportedMetadata).equals("{\"frames\":1}"), "JSON sidecar was not exported");

        Uri shared = AsepriteFileProvider.uriForFile(activity, metadata);
        check(read(activity, shared).equals("{\"frames\":1}"), "Shared file bytes differ");
        try (Cursor query = activity.getContentResolver().query(shared,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            check(query != null && query.moveToFirst() && query.getString(0).equals("sheet.json"),
                "Share metadata is unavailable");
        }
        boolean denied = false;
        try {
            activity.getContentResolver().openOutputStream(shared, "wt");
        }
        catch (Exception expected) {
            denied = true;
        }
        check(denied, "Shared file unexpectedly permits external writes");
        denied = false;
        try {
            AsepriteFileProvider.uriForFile(activity, new File("/proc/version"));
        }
        catch (Exception expected) {
            denied = true;
        }
        check(denied, "Provider exposed a file outside application storage");
    }
}
