package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.UUID;

/** Single-use import shelf in the same process as the resource queue. No persistent catalog. */
public final class JmDocuments extends DocumentsProvider {
    private static final String LABEL = "伴读待导入", PDF = "application/pdf";
    private static final long TTL = 120_000L;
    private static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES, Root.COLUMN_ICON};
    private static final String[] DOC_COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED};

    // Both IDs rotate so that even a retained grant cannot reach a later selection.
    private static final class Selection {
        final String folder = UUID.randomUUID().toString(), document = UUID.randomUUID().toString();
        final long deadline = SystemClock.elapsedRealtime() + TTL;
        final File file;
        final StructStat info;

        Selection(File file, StructStat info) {
            this.file = file;
            this.info = info;
        }
        boolean matches(StructStat actual) {
            return OsConstants.S_ISREG(actual.st_mode) && actual.st_dev == info.st_dev
                    && actual.st_ino == info.st_ino && actual.st_size == info.st_size
                    && actual.st_mtime == info.st_mtime;
        }
    }

    private static Selection selected; // guarded by JmDocuments.class

    static void stage(Context c, String id) throws IOException {
        if (!JmQueue.valid(id)) throw new IOException("待导入编号无效");
        boolean ready = false;
        for (JmQueue.Row row : JmQueue.rows(c)) {
            if (row.route.owner && row.remote && id.equals(row.id) && JmQueue.READY.equals(row.state)) {
                ready = true;
                break;
            }
        }
        if (!ready) throw new IOException("请等待 PDF 处理完成");
        File file = JmQueue.pdf(c, id);
        File expected = new File(c.getFilesDir().getCanonicalFile(), "resources/pdf/" + file.getName());
        if (!file.getCanonicalFile().equals(expected)) throw new IOException("待导入文件路径异常");
        final Selection next;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            StructStat info = Os.fstat(input.getFD());
            if (!OsConstants.S_ISREG(info.st_mode) || info.st_size < 64 || info.st_size > 200L * 1024 * 1024
                    || input.readInt() != 0x25504446 || input.read() != '-') {
                throw new IOException("待导入的 PDF 不完整");
            }
            next = new Selection(file, info);
        } catch (ErrnoException | FileNotFoundException e) {
            throw new IOException("无法读取待导入的 PDF");
        }
        Context app = c.getApplicationContext();
        Selection old;
        synchronized (JmDocuments.class) {
            old = selected;
            selected = next;
        }
        // Handlers pause during deep sleep. Every query/open also checks elapsedRealtime.
        new Handler(Looper.getMainLooper()).postDelayed(() -> remove(app, next), TTL);
        changed(app, old);
    }

    static void clear(Context c) { remove(c, null); }

    private static void remove(Context c, Selection expected) {
        Selection old;
        synchronized (JmDocuments.class) {
            old = selected;
            if (old == null || (expected != null && expected != old)) return;
            selected = null;
        }
        changed(c, old);
    }

    private static String authority(Context c) { return c.getPackageName() + ".resourcepicker"; }

    private static void changed(Context c, Selection old) {
        long caller = Binder.clearCallingIdentity();
        try {
            String name = authority(c);
            if (old != null) {
                Uri previous = DocumentsContract.buildDocumentUri(name, old.document);
                try {
                    c.revokeUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException ignored) {
                    // Provider methods independently reject the now-invalid selection.
                }
                c.getContentResolver().notifyChange(
                        DocumentsContract.buildChildDocumentsUri(name, old.folder), null);
            }
            c.getContentResolver().notifyChange(DocumentsContract.buildRootsUri(name), null);
        } finally {
            Binder.restoreCallingIdentity(caller);
        }
    }

    private Selection current() {
        Selection s;
        synchronized (JmDocuments.class) { s = selected; }
        if (s == null) return null;
        if (SystemClock.elapsedRealtime() < s.deadline) {
            try {
                if (s.matches(Os.lstat(s.file.getPath()))) return s;
            } catch (ErrnoException ignored) { /* gone */ }
        }
        remove(getContext(), s);
        return null;
    }

    private static FileNotFoundException unavailable() {
        return new FileNotFoundException("待导入文件已失效，请回到资源中心重新选择");
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor out = new MatrixCursor(projection == null ? ROOT_COLUMNS : projection, 1);
        Selection s = current();
        if (s != null) {
            MatrixCursor.RowBuilder row = out.newRow();
            for (String column : out.getColumnNames()) {
                row.add(switch (column) {
                    case Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID -> s.folder;
                    case Root.COLUMN_TITLE -> LABEL;
                    case Root.COLUMN_ICON -> R.drawable.ic_noteask;
                    case Root.COLUMN_FLAGS -> Root.FLAG_LOCAL_ONLY;
                    case Root.COLUMN_MIME_TYPES -> PDF;
                    default -> null;
                });
            }
        }
        return out;
    }

    private MatrixCursor document(String[] projection, Selection s, boolean folder) {
        MatrixCursor out = new MatrixCursor(projection == null ? DOC_COLUMNS : projection, 1);
        MatrixCursor.RowBuilder row = out.newRow();
        for (String column : out.getColumnNames()) {
            row.add(switch (column) {
                case Document.COLUMN_DOCUMENT_ID -> folder ? s.folder : s.document;
                case Document.COLUMN_DISPLAY_NAME -> folder ? LABEL : s.file.getName();
                case Document.COLUMN_MIME_TYPE -> folder ? Document.MIME_TYPE_DIR : PDF;
                case Document.COLUMN_FLAGS -> folder ? Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE : 0;
                case Document.COLUMN_SIZE -> folder ? null : s.info.st_size;
                case Document.COLUMN_LAST_MODIFIED -> folder ? null : s.info.st_mtime * 1000L;
                default -> null;
            });
        }
        return out;
    }

    @Override public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        Selection s = current();
        if (s == null || !(s.folder.equals(documentId) || s.document.equals(documentId))) throw unavailable();
        return document(projection, s, s.folder.equals(documentId));
    }

    @Override public Cursor queryChildDocuments(String parentId, String[] projection, String sortOrder)
            throws FileNotFoundException {
        Selection s = current();
        if (s == null || !s.folder.equals(parentId)) throw unavailable();
        MatrixCursor out = document(projection, s, false);
        Context c = getContext();
        out.setNotificationUri(c.getContentResolver(), DocumentsContract.buildChildDocumentsUri(authority(c), s.folder));
        return out;
    }

    @Override public Cursor queryRecentDocuments(String rootId, String[] projection) {
        return new MatrixCursor(projection == null ? DOC_COLUMNS : projection, 0);
    }

    @Override public Cursor querySearchDocuments(String rootId, String query, String[] projection) {
        return new MatrixCursor(projection == null ? DOC_COLUMNS : projection, 0);
    }

    @Override public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (signal != null) signal.throwIfCanceled();
        Selection s = current();
        if (s == null || !s.document.equals(documentId) || !"r".equals(mode)) throw unavailable();
        try (ParcelFileDescriptor handle = ParcelFileDescriptor.open(s.file, ParcelFileDescriptor.MODE_READ_ONLY)) {
            if (!s.matches(Os.fstat(handle.getFileDescriptor()))) throw unavailable();
            if (signal != null) signal.throwIfCanceled();
            synchronized (JmDocuments.class) {
                if (s != selected || SystemClock.elapsedRealtime() >= s.deadline) throw unavailable();
                return handle.dup();
            }
        } catch (IOException | ErrnoException failed) {
            throw unavailable();
        }
    }
}
