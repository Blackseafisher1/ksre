package org.renpy.android;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

/**
 * Exposes one app folder through the Android Storage Access
 * Framework. The root mainly appears in the system DocumentsUI
 * (the stock Android file picker/browser); third-party file
 * managers generally delegate to DocumentsUI for provider roots
 * rather than rendering them natively, so this is where users
 * browse and copy files in and out. Games using this provider
 * only configure manifest meta-data (see below); all
 * DocumentsProvider boilerplate lives here.
 *
 * Configuration (manifest meta-data on the <provider> element):
 *   org.renpy.android.FOLDER_PROVIDER_TITLE   root title
 *   org.renpy.android.FOLDER_PROVIDER_SUMMARY root summary
 *   org.renpy.android.FOLDER_PROVIDER_ROOT_ID root id (default "app_files")
 *   org.renpy.android.FOLDER_PROVIDER_SUBDIR  subdir of the external
 *                                             files dir to expose
 *                                             (default: dir itself)
 *
 * Authority must be declared in the manifest as
 * "<applicationId>.documents"; see provider-manifest.xml.
 */
public class FolderDocumentsProvider extends DocumentsProvider {

    private static final String META_PREFIX = "org.renpy.android.FOLDER_PROVIDER_";
    private static final String ROOT_DOC_ID = "root";

    private String rootId = "app_files";
    private String rootTitle = "App files";
    private String rootSummary = "";
    private String rootSubdir = "";

    private String metaString(String key, String fallback) {
        try {
            // Meta-data is declared on the <provider> element, so it
            // lives on ProviderInfo, not ApplicationInfo.
            android.content.ComponentName cn =
                    new android.content.ComponentName(getContext(), getClass());
            android.content.pm.ProviderInfo info = getContext().getPackageManager()
                    .getProviderInfo(cn, android.content.pm.PackageManager.GET_META_DATA);
            if (info != null && info.metaData != null) {
                String v = info.metaData.getString(META_PREFIX + key);
                if (v != null) {
                    return v;
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    @Override
    public boolean onCreate() {
        rootId = metaString("ROOT_ID", rootId);
        rootTitle = metaString("TITLE", rootTitle);
        rootSummary = metaString("SUMMARY", rootSummary);
        rootSubdir = metaString("SUBDIR", rootSubdir);
        return true;
    }


    private File baseDir() {
        File base = getContext().getExternalFilesDir(null);
        if (base == null) {
            base = getContext().getFilesDir();
        }
        if (rootSubdir != null && !rootSubdir.isEmpty()) {
            base = new File(base, rootSubdir);
        }
        base.mkdirs();
        return base;
    }

    private File resolveDocId(String docId) throws FileNotFoundException {
        File root = baseDir();
        if (ROOT_DOC_ID.equals(docId)) {
            return root;
        }
        File file = new File(root, docId);
        try {
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.startsWith(rootPath + File.separator)) {
                throw new FileNotFoundException("Invalid document id: " + docId);
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return file;
    }

    private File fileForDocId(String docId) throws FileNotFoundException {
        File file = resolveDocId(docId);
        if (!file.exists()) {
            throw new FileNotFoundException("No such document: " + docId);
        }
        return file;
    }

    private String docIdFor(File file) {
        if (file.equals(baseDir())) {
            return ROOT_DOC_ID;
        }
        return baseDir().toURI().relativize(file.toURI()).getPath();
    }

    private String mimeFor(File file) {
        if (file.isDirectory()) {
            return DocumentsContract.Document.MIME_TYPE_DIR;
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (mime != null) {
                return mime;
            }
        }
        return "application/octet-stream";
    }

    private void includeFile(MatrixCursor cursor, File file, String[] projection) {
        String docId = docIdFor(file);
        MatrixCursor.RowBuilder row = cursor.newRow();
        // Only add columns present in the requested projection:
        // RowBuilder.add throws for columns not in it, and callers
        // (e.g. DocumentsUI write-support checks) may request subsets.
        java.util.Set<String> cols = projection == null ? null
                : new java.util.HashSet<>(java.util.Arrays.asList(projection));
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
            row.add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, docId);
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
            row.add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.getName());
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_MIME_TYPE))
            row.add(DocumentsContract.Document.COLUMN_MIME_TYPE, mimeFor(file));
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_FLAGS))
            row.add(DocumentsContract.Document.COLUMN_FLAGS,
                    (file.isDirectory()
                            ? DocumentsContract.Document.FLAG_DIR_PREFERS_GRID
                              | DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
                            : 0)
                            | DocumentsContract.Document.FLAG_SUPPORTS_WRITE
                            | DocumentsContract.Document.FLAG_SUPPORTS_RENAME
                            | DocumentsContract.Document.FLAG_SUPPORTS_DELETE);
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_LAST_MODIFIED))
            row.add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified());
        if (cols == null || cols.contains(DocumentsContract.Document.COLUMN_SIZE))
            row.add(DocumentsContract.Document.COLUMN_SIZE, file.length());
        // No COLUMN_ICON for documents: DocumentsUI assigns icons
        // by MIME type (folder icon for directories, type-specific
        // icons for files). Setting one here overrides that with a
        // generic floppy-disk for everything.
    }

    private static final String[] DEFAULT_ROOT_PROJECTION = {
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_ICON,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
    };

    private static final String[] DEFAULT_DOCUMENT_PROJECTION = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_ICON,
    };

    @Override
    public DocumentsContract.Path findDocumentPath(
            String parentDocumentId, String childDocumentId)
            throws FileNotFoundException {
        // Used by DocumentsUI to build the breadcrumb stack when
        // navigating into a document (e.g. pasting into a folder).
        // The default implementation throws
        // UnsupportedOperationException, which makes DocumentsUI
        // fail to enter this provider's documents.
        File child = fileForDocId(childDocumentId);
        File parent = parentDocumentId != null
                ? fileForDocId(parentDocumentId)
                : baseDir();
        java.util.List<String> path = new java.util.ArrayList<>();
        File cur = child;
        while (cur != null) {
            path.add(0, docIdFor(cur));
            if (cur.equals(parent)) {
                break;
            }
            cur = cur.getParentFile();
        }
        if (cur == null) {
            throw new FileNotFoundException("Document is not under parent");
        }
        return new DocumentsContract.Path(
                parentDocumentId == null ? rootId : null, path);
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DEFAULT_ROOT_PROJECTION);
        MatrixCursor.RowBuilder row = cursor.newRow();
        String[] rootCols = projection;
        java.util.Set<String> cols = rootCols == null ? null
                : new java.util.HashSet<>(java.util.Arrays.asList(rootCols));
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_ROOT_ID))
            row.add(DocumentsContract.Root.COLUMN_ROOT_ID, rootId);
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_FLAGS))
            row.add(DocumentsContract.Root.COLUMN_FLAGS,
                    DocumentsContract.Root.FLAG_LOCAL_ONLY
                            | DocumentsContract.Root.FLAG_SUPPORTS_CREATE
                            | DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD);
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_ICON)) {
            int iconRes = getContext().getResources().getIdentifier(
                    "icon", "mipmap", getContext().getPackageName());
            row.add(DocumentsContract.Root.COLUMN_ICON,
                    iconRes != 0 ? iconRes : android.R.drawable.ic_menu_save);
        }
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_TITLE))
            row.add(DocumentsContract.Root.COLUMN_TITLE, rootTitle);
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_SUMMARY))
            row.add(DocumentsContract.Root.COLUMN_SUMMARY, rootSummary);
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_DOCUMENT_ID))
            row.add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, ROOT_DOC_ID);
        if (cols == null || cols.contains(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES))
            row.add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
                    baseDir().getUsableSpace());
        return cursor;
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
        includeFile(cursor, fileForDocId(documentId), projection);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder)
            throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
        File parent = fileForDocId(parentDocumentId);
        if (!parent.isDirectory()) {
            throw new FileNotFoundException("Not a directory: " + parentDocumentId);
        }
        File[] files = parent.listFiles();
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File file : files) {
                includeFile(cursor, file, projection);
            }
        }
        // DocumentsUI observes this URI and reloads the listing
        // when notifyChange fires for it; without it, create/delete
        // (and external game-side changes) stay invisible until a
        // manual refresh.
        cursor.setNotificationUri(getContext().getContentResolver(),
                DocumentsContract.buildChildDocumentsUri(authority(), parentDocumentId));
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        boolean wantsWrite = mode.contains("w") || mode.contains("a");
        // Write-on-missing-file flows (create-then-open) must not
        // fail the exists check in fileForDocId before the mode is
        // evaluated; MODE_CREATE below creates the file.
        File file = wantsWrite ? resolveDocId(documentId) : fileForDocId(documentId);
        if (wantsWrite) {
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
        }
        int accessMode;
        if ("r".equals(mode)) {
            accessMode = ParcelFileDescriptor.MODE_READ_ONLY;
        } else if ("w".equals(mode) || "wt".equals(mode)) {
            accessMode = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        } else if ("rw".equals(mode)) {
            accessMode = ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_CREATE;
        } else if ("rwt".equals(mode)) {
            accessMode = ParcelFileDescriptor.MODE_READ_WRITE
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        } else if ("wa".equals(mode) || "a".equals(mode)) {
            accessMode = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_APPEND;
        } else {
            throw new IllegalArgumentException("Invalid mode: " + mode);
        }
        return ParcelFileDescriptor.open(file, accessMode);
    }

    private String authority() {
        return getContext().getPackageName() + ".documents";
    }

    private void notifyChanged(String parentDocId) {
        try {
            String authority = getContext().getPackageName() + ".documents";
            getContext().getContentResolver().notifyChange(
                    DocumentsContract.buildChildDocumentsUri(authority, parentDocId), null);
        } catch (Exception ignored) {
        }
    }

    @Override
    public String createDocument(String parentDocumentId, String mimeType, String displayName) {
        File parent;
        try {
            parent = fileForDocId(parentDocumentId);
        } catch (FileNotFoundException e) {
            throw new IllegalStateException(e.getMessage());
        }
        if (!parent.isDirectory()) {
            throw new IllegalStateException("Parent is not a directory");
        }
        String safeName = displayName.replaceAll("[/\\\\]", "_").trim();
        if (safeName.isEmpty() || ".".equals(safeName) || "..".equals(safeName)) {
            throw new IllegalArgumentException("Invalid display name");
        }
        boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType);
        File file = new File(parent, safeName);
        int counter = 1;
        while (file.exists()) {
            file = new File(parent, safeName + " (" + counter++ + ")");
        }
        try {
            boolean created = isDir ? file.mkdir() : file.createNewFile();
            if (!created) {
                throw new IllegalStateException("Failed to create document: " + displayName);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage());
        }
        notifyChanged(parentDocumentId);
        return docIdFor(file);
    }


    private boolean deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        boolean deleted = file.delete();
        if (deleted) {
            // Revoke any SAF grants for this documentId, so a file
            // later recreated at the same path is not reachable
            // through grants issued for the deleted file.
            try {
                revokeDocumentPermission(docIdFor(file));
            } catch (Exception ignored) {
            }
        }
        return deleted;
    }


    @Override
    public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
        File file = fileForDocId(documentId);
        File parent = file.getParentFile();
        String safeName = displayName.replaceAll("[/\\]", "_").trim();
        if (safeName.isEmpty() || ".".equals(safeName) || "..".equals(safeName)) {
            throw new IllegalArgumentException("Invalid display name");
        }
        File dest = new File(parent, safeName);
        int counter = 1;
        while (dest.exists()) {
            dest = new File(parent, safeName + " (" + counter++ + ")");
        }
        if (!file.renameTo(dest)) {
            throw new FileNotFoundException("Failed to rename document: " + documentId);
        }
        notifyChanged(docIdFor(parent));
        return docIdFor(dest);
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        if (ROOT_DOC_ID.equals(documentId)) {
            throw new FileNotFoundException("Cannot delete the root document");
        }
        File file = fileForDocId(documentId);
        if (!deleteRecursive(file)) {
            throw new FileNotFoundException("Failed to delete document: " + documentId);
        }
        String parentDocId = file.getParentFile() != null
                ? docIdFor(file.getParentFile()) : ROOT_DOC_ID;
        notifyChanged(parentDocId);
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        try {
            File parent = fileForDocId(parentDocumentId);
            File child = fileForDocId(documentId);
            String parentPath = parent.getCanonicalPath();
            String childPath = child.getCanonicalPath();
            return childPath.equals(parentPath) || childPath.startsWith(parentPath + File.separator);
        } catch (Exception e) {
            return false;
        }
    }
}
