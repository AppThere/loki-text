package dev.testdrive;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * A drive that misbehaves on request, for testing on an emulator. Its files/mode says how (see ../../../../README.md):
 * ok, offline, readonly, stallwrite, stallread, cutwrite or cutonce.
 */
public class Drive extends DocumentsProvider {
    private File docs() { File d = new File(getContext().getFilesDir(), "docs"); d.mkdirs(); return d; }
    private String mode() {
        try { return new String(Files.readAllBytes(new File(getContext().getFilesDir(), "mode").toPath())).trim(); }
        catch (IOException e) { return "ok"; }
    }
    private void setMode(String m) {
        try { Files.write(new File(getContext().getFilesDir(), "mode").toPath(), m.getBytes()); }
        catch (IOException e) { Log.w("TestDrive", "couldn't set the mode", e); }
    }

    /** How many bytes of a cut upload reach the file. */
    private static final int CUT_AFTER = 100;
    private Thread cutting;

    /**
     * An upload that stops partway: the file is emptied, takes the first bytes and no more. The writer is not told,
     * as a provider that sends on in its own time can't tell it: only reading the file back shows what happened.
     */
    private ParcelFileDescriptor cut(File file) throws FileNotFoundException {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            OutputStream to = new FileOutputStream(file);
            cutting = new Thread(() -> {
                try (InputStream from = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]); OutputStream out = to) {
                    byte[] buffer = new byte[4096];
                    int kept = 0;
                    // All of it is read, so that the writer finishes; only the start is kept.
                    for (int n = from.read(buffer); n >= 0; n = from.read(buffer)) {
                        int take = Math.min(n, CUT_AFTER - kept);
                        if (take > 0) { out.write(buffer, 0, take); out.flush(); kept += take; }
                    }
                } catch (IOException e) {
                    Log.w("TestDrive", "cut upload", e);
                }
            });
            cutting.start();
            return pipe[1];
        } catch (IOException e) {
            throw new FileNotFoundException(e.toString());
        }
    }

    /** A cut upload still arriving must not land on top of what is opened next. */
    private void finishCut() {
        Thread t = cutting;
        if (t == null) return;
        try { t.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor queryRoots(String[] p) {
        MatrixCursor c = new MatrixCursor(new String[] {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES});
        c.addRow(new Object[] {"r", "root", "Test Drive", Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD, android.R.drawable.ic_menu_save, "*/*"});
        return c;
    }
    private static MatrixCursor cursor() {
        return new MatrixCursor(new String[] {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED});
    }
    private void row(MatrixCursor c, String id) {
        if (id.equals("root")) { c.addRow(new Object[] {"root", "Test Drive", Document.MIME_TYPE_DIR, Document.FLAG_DIR_SUPPORTS_CREATE, 0, 0}); return; }
        File f = new File(docs(), id);
        String mime = id.endsWith(".docx") ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document" : id.endsWith(".pdf") ? "application/pdf" : "application/octet-stream";
        c.addRow(new Object[] {id, id, mime, Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE, f.length(), f.lastModified()});
    }
    @Override public Cursor queryDocument(String id, String[] p) throws FileNotFoundException {
        if (!id.equals("root") && !new File(docs(), id).isFile()) throw new FileNotFoundException(id);
        MatrixCursor c = cursor(); row(c, id); return c;
    }
    @Override public Cursor queryChildDocuments(String parent, String[] p, String order) {
        MatrixCursor c = cursor(); for (String n : docs().list()) row(c, n); return c;
    }
    @Override public boolean isChildDocument(String parent, String id) { return true; }
    @Override public String createDocument(String parent, String mime, String name) throws FileNotFoundException {
        try { new File(docs(), name).createNewFile(); } catch (IOException e) { throw new FileNotFoundException(e.toString()); }
        return name;
    }
    @Override public void deleteDocument(String id) { new File(docs(), id).delete(); }
    @Override public ParcelFileDescriptor openDocument(String id, String access, CancellationSignal s) throws FileNotFoundException {
        boolean write = access.contains("w");
        Log.i("TestDrive", "open " + id + " " + access + " mode=" + mode());
        while (mode().equals(write ? "stallwrite" : "stallread")) {
            try { Thread.sleep(200); } catch (InterruptedException e) { break; }
        }
        if (mode().equals("offline") || (write && mode().equals("readonly"))) throw new FileNotFoundException("Test Drive: " + mode());
        finishCut();
        if (write && (mode().equals("cutwrite") || mode().equals("cutonce"))) {
            if (mode().equals("cutonce")) setMode("ok");
            Log.i("TestDrive", "cutting " + id);
            return cut(new File(docs(), id));
        }
        Log.i("TestDrive", "granted " + id + " " + access);
        return ParcelFileDescriptor.open(new File(docs(), id), ParcelFileDescriptor.parseMode(access));
    }
}
