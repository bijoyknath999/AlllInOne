package com.allinone.app.job;

import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Copies picked files into app storage and hands them back out to viewers and share sheets. */
public final class JobFiles {

    private JobFiles() {}

    public static File root(Context ctx) {
        return new File(ctx.getFilesDir(), "jobs");
    }

    public static File jobDir(Context ctx, long jobId) {
        File d = new File(root(ctx), String.valueOf(jobId));
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File fileOf(Context ctx, JobDoc d) {
        return new File(jobDir(ctx, d.jobId), d.fileName);
    }

    /**
     * Copies the content at {@code uri} into the job's folder and records it.
     *
     * <p>The copy is written first and the row second, so a failed copy never leaves a
     * document in the list that cannot be opened.
     */
    public static JobDoc importUri(Context ctx, JobDb db, long jobId, Uri uri, int kind)
            throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        String name = displayName(cr, uri);
        String mime = cr.getType(uri);
        if (mime == null || mime.isEmpty()) mime = mimeFromName(name);

        File dest = uniqueFile(jobDir(ctx, jobId), safeName(name));
        long size;
        try (InputStream in = cr.openInputStream(uri);
             OutputStream out = new FileOutputStream(dest)) {
            if (in == null) throw new IOException("Cannot read file");
            size = copy(in, out);
        } catch (IOException e) {
            dest.delete();
            throw e;
        }

        JobDoc d = new JobDoc();
        d.jobId = jobId;
        d.kind = kind;
        d.name = name;
        d.fileName = dest.getName();
        d.mime = mime;
        d.size = size;
        db.addDoc(d);
        return d;
    }

    public static void deleteDoc(Context ctx, JobDb db, JobDoc d) {
        fileOf(ctx, d).delete();
        db.deleteDoc(d.id);
    }

    public static void deleteJobFiles(Context ctx, long jobId) {
        deleteRecursive(new File(root(ctx), String.valueOf(jobId)));
    }

    public static Uri contentUri(Context ctx, JobDoc d) {
        return FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider",
                fileOf(ctx, d));
    }

    public static void open(Context ctx, JobDoc d) {
        if (!fileOf(ctx, d).exists()) {
            Toast.makeText(ctx, "File is missing", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(contentUri(ctx, d), d.mime.isEmpty() ? "*/*" : d.mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            ctx.startActivity(Intent.createChooser(i, "Open with"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, "No app can open this file", Toast.LENGTH_SHORT).show();
        }
    }

    public static void share(Context ctx, JobDoc d) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(d.mime.isEmpty() ? "*/*" : d.mime);
        i.putExtra(Intent.EXTRA_STREAM, contentUri(ctx, d));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ctx.startActivity(Intent.createChooser(i, "Share " + d.name));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            total += n;
        }
        return total;
    }

    static String displayName(ContentResolver cr, Uri uri) {
        String name = null;
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
            // Some providers refuse the query; the path segment is a usable fallback.
        }
        if (name == null || name.isEmpty()) name = uri.getLastPathSegment();
        return name == null || name.isEmpty() ? "document" : name;
    }

    static String mimeFromName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (m != null) return m;
        }
        return "application/octet-stream";
    }

    /** Strips path separators and characters that are illegal on common file systems. */
    static String safeName(String name) {
        String s = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1F]", "_").trim();
        if (s.isEmpty() || s.equals(".") || s.equals("..")) s = "document";
        return s.length() > 120 ? s.substring(s.length() - 120) : s;
    }

    /** {@code name}, or {@code name (2)}, {@code name (3)}… — whichever is free in {@code dir}. */
    static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
    }

    static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }
}
