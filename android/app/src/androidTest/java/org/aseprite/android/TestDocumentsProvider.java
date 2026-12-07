package org.aseprite.android;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

// A real provider in the test APK exercises ContentResolver and tree URIs.
public final class TestDocumentsProvider extends DocumentsProvider {
    static final String AUTHORITY = "org.aseprite.android.test.documents";
    private static final String[] DOCUMENT_COLUMNS = {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_FLAGS,
        DocumentsContract.Document.COLUMN_SIZE
    };

    private File root() {
        File root = new File(getContext().getFilesDir(), "provider-documents");
        root.mkdirs();
        return root;
    }

    private File file(String documentId) throws FileNotFoundException {
        try {
            File root = root().getCanonicalFile();
            File file = documentId.equals("root") ? root
                : new File(root, documentId.substring("root/".length())).getCanonicalFile();
            if (!documentId.equals("root") &&
                (!documentId.startsWith("root/") ||
                 !file.getPath().startsWith(root.getPath() + File.separator)))
                throw new FileNotFoundException("Invalid document ID");
            return file;
        }
        catch (IOException | RuntimeException ex) {
            throw new FileNotFoundException(ex.getMessage());
        }
    }

    @Override
    public boolean onCreate() {
        getContext().grantUriPermission("org.aseprite.android",
            DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root"),
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION |
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
            android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        String[] columns = projection == null ? new String[]{
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_FLAGS
        } : projection;
        MatrixCursor result = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = result.newRow();
        for (String column : columns) {
            Object value = null;
            if (column.equals(DocumentsContract.Root.COLUMN_ROOT_ID) ||
                column.equals(DocumentsContract.Root.COLUMN_DOCUMENT_ID))
                value = "root";
            else if (column.equals(DocumentsContract.Root.COLUMN_TITLE))
                value = "Aseprite test documents";
            else if (column.equals(DocumentsContract.Root.COLUMN_FLAGS))
                value = DocumentsContract.Root.FLAG_SUPPORTS_CREATE;
            row.add(value);
        }
        return result;
    }

    private void addDocument(MatrixCursor cursor, String id) throws FileNotFoundException {
        File file = file(id);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : cursor.getColumnNames()) {
            Object value = null;
            if (column.equals(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
                value = id;
            else if (column.equals(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                value = file.getName();
            else if (column.equals(DocumentsContract.Document.COLUMN_MIME_TYPE))
                value = file.isDirectory() ? DocumentsContract.Document.MIME_TYPE_DIR
                    : "application/octet-stream";
            else if (column.equals(DocumentsContract.Document.COLUMN_FLAGS))
                value = file.isDirectory() ? DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
                    : DocumentsContract.Document.FLAG_SUPPORTS_WRITE;
            else if (column.equals(DocumentsContract.Document.COLUMN_SIZE))
                value = file.length();
            row.add(value);
        }
    }

    @Override
    public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection == null ? DOCUMENT_COLUMNS : projection);
        addDocument(cursor, id);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parentId, String[] projection, String sortOrder)
            throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection == null ? DOCUMENT_COLUMNS : projection);
        File[] files = file(parentId).listFiles();
        if (files != null) {
            for (File child : files)
                addDocument(cursor, parentId + "/" + child.getName());
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public boolean isChildDocument(String parentId, String documentId) {
        try {
            return file(documentId).getPath().startsWith(file(parentId).getPath() + File.separator);
        }
        catch (FileNotFoundException ex) {
            return false;
        }
    }

    @Override
    public String createDocument(String parentId, String mimeType, String name)
            throws FileNotFoundException {
        if (name.contains("/") || name.equals(".") || name.equals(".."))
            throw new FileNotFoundException("Invalid document name");
        String id = parentId + "/" + name;
        File file = file(id);
        try {
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType)) {
                if (!file.isDirectory() && !file.mkdir())
                    throw new IOException("Cannot create directory");
            }
            else if (!file.exists() && !file.createNewFile()) {
                throw new IOException("Cannot create file");
            }
            return id;
        }
        catch (IOException ex) {
            throw new FileNotFoundException(ex.getMessage());
        }
    }
}
