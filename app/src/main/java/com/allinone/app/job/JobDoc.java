package com.allinone.app.job;

/**
 * A file attached to a job — the circular itself, or any document submitted with the
 * application (CV, certificates, photo, admit card, payment slip…).
 *
 * <p>The bytes live in app-private storage under {@code files/jobs/<jobId>/<fileName>}, not
 * at the URI the user picked them from: a link into Downloads or a cloud app stops working
 * the moment that file is moved or the permission lapses, and a backup cannot zip what it
 * does not hold.
 */
public class JobDoc {

    public static final int KIND_CIRCULAR = 0;
    public static final int KIND_DOCUMENT = 1;

    public long id;
    public long jobId;
    public int kind = KIND_DOCUMENT;
    /** The name the user sees, normally the original file name. */
    public String name = "";
    /** The name on disk inside the job's folder; unique within that folder. */
    public String fileName = "";
    public String mime = "";
    public long size;
    public long addedAt;

    public boolean isImage() { return mime != null && mime.startsWith("image/"); }
    public boolean isPdf()   { return "application/pdf".equals(mime); }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
