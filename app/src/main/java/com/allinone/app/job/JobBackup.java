package com.allinone.app.job;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Whole-module backup as a single ZIP: a {@code jobs.json} manifest plus every attached file
 * under {@code files/<jobId>/}.
 *
 * <p>One self-contained file is the point. A job record without its circular and submitted
 * documents is the half you could have re-typed; the files are what is hard to get back.
 */
public final class JobBackup {

    private JobBackup() {}

    private static final String MANIFEST = "jobs.json";
    private static final int FORMAT = 1;

    public static class Result {
        public int jobs, docs, reminders, skipped;
    }

    // ── Export ───────────────────────────────────────────────────────────────

    /** @return number of jobs written. */
    public static int export(Context ctx, Uri dest) throws IOException, JSONException {
        JobDb db = new JobDb(ctx);
        List<JobApplication> jobs = db.listJobs();

        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("exported_at", System.currentTimeMillis());
        JSONArray ja = new JSONArray();
        for (JobApplication j : jobs) {
            JSONObject o = jobJson(j);
            JSONArray docs = new JSONArray();
            for (JobDoc d : db.listDocs(j.id)) docs.put(docJson(d));
            o.put("docs", docs);
            JSONArray rems = new JSONArray();
            for (JobReminder r : db.listReminders(j.id)) rems.put(remJson(r));
            o.put("reminders", rems);
            ja.put(o);
        }
        root.put("jobs", ja);
        JSONArray general = new JSONArray();
        for (JobReminder r : db.listReminders(0)) general.put(remJson(r));
        root.put("general_reminders", general);

        OutputStream os = ctx.getContentResolver().openOutputStream(dest);
        if (os == null) throw new IOException("Cannot write to the chosen location");
        try (ZipOutputStream zip = new ZipOutputStream(os)) {
            zip.putNextEntry(new ZipEntry(MANIFEST));
            zip.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();

            for (JobDoc d : db.listAllDocs()) {
                File f = JobFiles.fileOf(ctx, d);
                if (!f.exists()) continue;
                zip.putNextEntry(new ZipEntry(entryPath(d.jobId, d.fileName)));
                try (InputStream in = new FileInputStream(f)) {
                    JobFiles.copy(in, zip);
                }
                zip.closeEntry();
            }
        }
        return jobs.size();
    }

    private static String entryPath(long jobId, String fileName) {
        return "files/" + jobId + "/" + fileName;
    }

    // ── Import ───────────────────────────────────────────────────────────────

    /**
     * Merges a backup into the current data.
     *
     * <p>Every imported row gets a fresh id, so a backup from another phone can never
     * overwrite an unrelated job that happens to share an id here. A job that matches one
     * already present (same title, organisation, circular date and applied date) is skipped,
     * which makes restoring the same backup twice harmless.
     */
    public static Result importFrom(Context ctx, Uri src) throws IOException, JSONException {
        // ZipFile needs random access to find the manifest wherever it sits in the archive,
        // and a content:// stream offers none — so work from a private temp copy.
        File tmp = new File(ctx.getCacheDir(), "job_import.zip");
        try (InputStream in = ctx.getContentResolver().openInputStream(src);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new IOException("Cannot read the chosen file");
            JobFiles.copy(in, out);
        }

        Result res = new Result();
        JobDb db = new JobDb(ctx);
        try (ZipFile zip = new ZipFile(tmp)) {
            ZipEntry m = zip.getEntry(MANIFEST);
            if (m == null) throw new IOException("Not a job tracker backup (jobs.json missing)");
            String json;
            try (InputStream in = zip.getInputStream(m)) {
                json = new String(readAll(in), StandardCharsets.UTF_8);
            }
            JSONObject root = new JSONObject(json);

            Set<String> existing = new HashSet<>();
            for (JobApplication j : db.listJobs()) existing.add(identity(j));

            JSONArray ja = root.optJSONArray("jobs");
            for (int i = 0; ja != null && i < ja.length(); i++) {
                JSONObject o = ja.getJSONObject(i);
                JobApplication j = jobFrom(o);
                long oldId = o.optLong("id");
                if (existing.contains(identity(j))) { res.skipped++; continue; }

                j.id = 0;
                db.saveJob(j);
                existing.add(identity(j));
                res.jobs++;

                JSONArray docs = o.optJSONArray("docs");
                for (int k = 0; docs != null && k < docs.length(); k++) {
                    JSONObject dj = docs.getJSONObject(k);
                    ZipEntry e = zip.getEntry(entryPath(oldId, dj.optString("file_name")));
                    if (e == null) continue;
                    // The destination name is rebuilt from a sanitised name inside the new
                    // job's own folder; the entry path is only used to look the bytes up, so
                    // a crafted "../" entry cannot write outside app storage.
                    File dest = JobFiles.uniqueFile(JobFiles.jobDir(ctx, j.id),
                            JobFiles.safeName(dj.optString("file_name", "document")));
                    try (InputStream in = zip.getInputStream(e);
                         OutputStream out = new FileOutputStream(dest)) {
                        JobFiles.copy(in, out);
                    }
                    JobDoc d = new JobDoc();
                    d.jobId = j.id;
                    d.kind = dj.optInt("kind", JobDoc.KIND_DOCUMENT);
                    d.name = dj.optString("name", dest.getName());
                    d.fileName = dest.getName();
                    d.mime = dj.optString("mime");
                    d.size = dest.length();
                    d.addedAt = dj.optLong("added_at");
                    db.addDoc(d);
                    res.docs++;
                }

                JSONArray rems = o.optJSONArray("reminders");
                for (int k = 0; rems != null && k < rems.length(); k++) {
                    JobReminder r = remFrom(rems.getJSONObject(k));
                    r.jobId = j.id;
                    db.saveReminder(r);
                    res.reminders++;
                }
            }

            Set<String> known = new HashSet<>();
            for (JobReminder r : db.listReminders(0)) known.add(remIdentity(r));
            JSONArray general = root.optJSONArray("general_reminders");
            for (int k = 0; general != null && k < general.length(); k++) {
                JobReminder r = remFrom(general.getJSONObject(k));
                r.jobId = 0;
                if (!known.add(remIdentity(r))) continue;
                db.saveReminder(r);
                res.reminders++;
            }
        } finally {
            tmp.delete();
        }

        JobReminderScheduler.rescheduleAll(ctx);
        return res;
    }

    private static String identity(JobApplication j) {
        return (j.title.trim() + "|" + j.organization.trim() + "|" + j.publishedDay + "|"
                + j.appliedDay).toLowerCase();
    }

    private static String remIdentity(JobReminder r) {
        return r.label + "|" + r.repeat + "|" + r.atMs + "|" + r.untilDay;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        JobFiles.copy(in, bo);
        return bo.toByteArray();
    }

    // ── JSON mapping ─────────────────────────────────────────────────────────

    private static JSONObject jobJson(JobApplication j) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", j.id);
        o.put("title", j.title);
        o.put("organization", j.organization);
        o.put("roll_no", j.rollNo);
        o.put("user_id", j.userId);
        o.put("password", j.password);
        o.put("tracking_no", j.trackingNo);
        o.put("link", j.link);
        o.put("note", j.note);
        o.put("published_day", j.publishedDay);
        o.put("deadline_day", j.deadlineDay);
        o.put("applied_day", j.appliedDay);
        o.put("expected_exam_day", j.expectedExamDay);
        o.put("exam_day", j.examDay);
        o.put("exam_time_min", j.examTimeMin);
        o.put("status", j.status);
        o.put("created_at", j.createdAt);
        return o;
    }

    private static JobApplication jobFrom(JSONObject o) {
        JobApplication j = new JobApplication();
        j.title = o.optString("title");
        j.organization = o.optString("organization");
        j.rollNo = o.optString("roll_no");
        j.userId = o.optString("user_id");
        j.password = o.optString("password");
        j.trackingNo = o.optString("tracking_no");
        j.link = o.optString("link");
        j.note = o.optString("note");
        j.publishedDay = o.optString("published_day");
        j.deadlineDay = o.optString("deadline_day");
        j.appliedDay = o.optString("applied_day");
        j.expectedExamDay = o.optString("expected_exam_day");
        j.examDay = o.optString("exam_day");
        j.examTimeMin = o.optInt("exam_time_min", -1);
        j.status = o.optInt("status", JobApplication.ST_TO_APPLY);
        j.createdAt = o.optLong("created_at", System.currentTimeMillis());
        return j;
    }

    private static JSONObject docJson(JobDoc d) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("kind", d.kind);
        o.put("name", d.name);
        o.put("file_name", d.fileName);
        o.put("mime", d.mime);
        o.put("size", d.size);
        o.put("added_at", d.addedAt);
        return o;
    }

    private static JSONObject remJson(JobReminder r) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("label", r.label);
        o.put("repeat", r.repeat);
        o.put("at_ms", r.atMs);
        o.put("until_day", r.untilDay);
        o.put("enabled", r.enabled);
        return o;
    }

    private static JobReminder remFrom(JSONObject o) {
        JobReminder r = new JobReminder();
        r.label = o.optString("label");
        r.repeat = o.optInt("repeat", JobReminder.REPEAT_ONCE);
        r.atMs = o.optLong("at_ms");
        r.untilDay = o.optString("until_day");
        r.enabled = o.optBoolean("enabled", true);
        return r;
    }
}
