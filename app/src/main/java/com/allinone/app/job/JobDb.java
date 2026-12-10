package com.allinone.app.job;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** SQLite store for job applications, their attached files and their reminders. */
public class JobDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "jobs.db";
    private static final int DB_VERSION = 2;

    static final String T_JOBS = "jobs";
    static final String T_DOCS = "job_docs";
    static final String T_REM  = "job_reminders";

    public JobDb(Context ctx) {
        super(ctx.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + T_JOBS + "(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT, organization TEXT, roll_no TEXT, link TEXT, note TEXT," +
                "published_day TEXT, deadline_day TEXT, applied_day TEXT," +
                "expected_exam_day TEXT, exam_day TEXT, exam_time_min INTEGER DEFAULT -1," +
                "status INTEGER DEFAULT 0, created_at INTEGER," +
                "user_id TEXT, password TEXT, tracking_no TEXT)");
        db.execSQL("CREATE TABLE " + T_DOCS + "(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "job_id INTEGER, kind INTEGER, name TEXT, file_name TEXT, mime TEXT," +
                "size INTEGER, added_at INTEGER)");
        db.execSQL("CREATE TABLE " + T_REM + "(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "job_id INTEGER DEFAULT 0, label TEXT, repeat INTEGER, at_ms INTEGER," +
                "until_day TEXT, enabled INTEGER DEFAULT 1)");
        db.execSQL("CREATE INDEX idx_docs_job ON " + T_DOCS + "(job_id)");
        db.execSQL("CREATE INDEX idx_rem_job ON " + T_REM + "(job_id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // v2: portal login and tracking number. Columns are added, never rebuilt, so
            // every job and its attachments survive the upgrade untouched.
            db.execSQL("ALTER TABLE " + T_JOBS + " ADD COLUMN user_id TEXT");
            db.execSQL("ALTER TABLE " + T_JOBS + " ADD COLUMN password TEXT");
            db.execSQL("ALTER TABLE " + T_JOBS + " ADD COLUMN tracking_no TEXT");
        }
    }

    // ── Jobs ─────────────────────────────────────────────────────────────────

    public long saveJob(JobApplication j) {
        ContentValues v = new ContentValues();
        v.put("title", j.title);
        v.put("organization", j.organization);
        v.put("roll_no", j.rollNo);
        v.put("user_id", j.userId);
        v.put("password", j.password);
        v.put("tracking_no", j.trackingNo);
        v.put("link", j.link);
        v.put("note", j.note);
        v.put("published_day", j.publishedDay);
        v.put("deadline_day", j.deadlineDay);
        v.put("applied_day", j.appliedDay);
        v.put("expected_exam_day", j.expectedExamDay);
        v.put("exam_day", j.examDay);
        v.put("exam_time_min", j.examTimeMin);
        v.put("status", j.status);
        SQLiteDatabase db = getWritableDatabase();
        if (j.id > 0) {
            db.update(T_JOBS, v, "id=?", new String[]{String.valueOf(j.id)});
        } else {
            if (j.createdAt == 0) j.createdAt = System.currentTimeMillis();
            v.put("created_at", j.createdAt);
            j.id = db.insert(T_JOBS, null, v);
        }
        return j.id;
    }

    public void setStatus(long jobId, int status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        getWritableDatabase().update(T_JOBS, v, "id=?", new String[]{String.valueOf(jobId)});
    }

    public JobApplication getJob(long id) {
        Cursor c = getReadableDatabase().query(T_JOBS, null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        JobApplication j = c.moveToFirst() ? jobFrom(c) : null;
        c.close();
        return j;
    }

    public List<JobApplication> listJobs() {
        List<JobApplication> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query(T_JOBS, null, null, null, null, null,
                "created_at DESC");
        while (c.moveToNext()) out.add(jobFrom(c));
        c.close();
        return out;
    }

    /** Removes the job's rows; the caller is responsible for its files and alarms. */
    public void deleteJob(long id) {
        String[] a = {String.valueOf(id)};
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(T_DOCS, "job_id=?", a);
            db.delete(T_REM, "job_id=?", a);
            db.delete(T_JOBS, "id=?", a);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static JobApplication jobFrom(Cursor c) {
        JobApplication j = new JobApplication();
        j.id = c.getLong(c.getColumnIndexOrThrow("id"));
        j.title = str(c, "title");
        j.organization = str(c, "organization");
        j.rollNo = str(c, "roll_no");
        j.userId = str(c, "user_id");
        j.password = str(c, "password");
        j.trackingNo = str(c, "tracking_no");
        j.link = str(c, "link");
        j.note = str(c, "note");
        j.publishedDay = str(c, "published_day");
        j.deadlineDay = str(c, "deadline_day");
        j.appliedDay = str(c, "applied_day");
        j.expectedExamDay = str(c, "expected_exam_day");
        j.examDay = str(c, "exam_day");
        j.examTimeMin = c.getInt(c.getColumnIndexOrThrow("exam_time_min"));
        j.status = c.getInt(c.getColumnIndexOrThrow("status"));
        j.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        return j;
    }

    // ── Documents ────────────────────────────────────────────────────────────

    public long addDoc(JobDoc d) {
        ContentValues v = new ContentValues();
        v.put("job_id", d.jobId);
        v.put("kind", d.kind);
        v.put("name", d.name);
        v.put("file_name", d.fileName);
        v.put("mime", d.mime);
        v.put("size", d.size);
        if (d.addedAt == 0) d.addedAt = System.currentTimeMillis();
        v.put("added_at", d.addedAt);
        d.id = getWritableDatabase().insert(T_DOCS, null, v);
        return d.id;
    }

    public void renameDoc(long id, String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        getWritableDatabase().update(T_DOCS, v, "id=?", new String[]{String.valueOf(id)});
    }

    public void setDocKind(long id, int kind) {
        ContentValues v = new ContentValues();
        v.put("kind", kind);
        getWritableDatabase().update(T_DOCS, v, "id=?", new String[]{String.valueOf(id)});
    }

    public void deleteDoc(long id) {
        getWritableDatabase().delete(T_DOCS, "id=?", new String[]{String.valueOf(id)});
    }

    public List<JobDoc> listDocs(long jobId) {
        return docs("job_id=?", new String[]{String.valueOf(jobId)});
    }

    public List<JobDoc> listAllDocs() {
        return docs(null, null);
    }

    public int countDocs(long jobId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM " + T_DOCS + " WHERE job_id=?",
                new String[]{String.valueOf(jobId)});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    private List<JobDoc> docs(String where, String[] args) {
        List<JobDoc> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query(T_DOCS, null, where, args, null, null,
                "kind ASC, added_at ASC");
        while (c.moveToNext()) {
            JobDoc d = new JobDoc();
            d.id = c.getLong(c.getColumnIndexOrThrow("id"));
            d.jobId = c.getLong(c.getColumnIndexOrThrow("job_id"));
            d.kind = c.getInt(c.getColumnIndexOrThrow("kind"));
            d.name = str(c, "name");
            d.fileName = str(c, "file_name");
            d.mime = str(c, "mime");
            d.size = c.getLong(c.getColumnIndexOrThrow("size"));
            d.addedAt = c.getLong(c.getColumnIndexOrThrow("added_at"));
            out.add(d);
        }
        c.close();
        return out;
    }

    // ── Reminders ────────────────────────────────────────────────────────────

    public long saveReminder(JobReminder r) {
        ContentValues v = new ContentValues();
        v.put("job_id", r.jobId);
        v.put("label", r.label);
        v.put("repeat", r.repeat);
        v.put("at_ms", r.atMs);
        v.put("until_day", r.untilDay);
        v.put("enabled", r.enabled ? 1 : 0);
        SQLiteDatabase db = getWritableDatabase();
        if (r.id > 0) {
            db.update(T_REM, v, "id=?", new String[]{String.valueOf(r.id)});
        } else {
            r.id = db.insert(T_REM, null, v);
        }
        return r.id;
    }

    public void deleteReminder(long id) {
        getWritableDatabase().delete(T_REM, "id=?", new String[]{String.valueOf(id)});
    }

    public JobReminder getReminder(long id) {
        List<JobReminder> l = reminders("id=?", new String[]{String.valueOf(id)});
        return l.isEmpty() ? null : l.get(0);
    }

    public List<JobReminder> listReminders(long jobId) {
        return reminders("job_id=?", new String[]{String.valueOf(jobId)});
    }

    public List<JobReminder> listAllReminders() {
        return reminders(null, null);
    }

    private List<JobReminder> reminders(String where, String[] args) {
        List<JobReminder> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query(T_REM, null, where, args, null, null,
                "at_ms ASC");
        while (c.moveToNext()) {
            JobReminder r = new JobReminder();
            r.id = c.getLong(c.getColumnIndexOrThrow("id"));
            r.jobId = c.getLong(c.getColumnIndexOrThrow("job_id"));
            r.label = str(c, "label");
            r.repeat = c.getInt(c.getColumnIndexOrThrow("repeat"));
            r.atMs = c.getLong(c.getColumnIndexOrThrow("at_ms"));
            r.untilDay = str(c, "until_day");
            r.enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1;
            out.add(r);
        }
        c.close();
        return out;
    }

    private static String str(Cursor c, String col) {
        String s = c.getString(c.getColumnIndexOrThrow(col));
        return s == null ? "" : s;
    }
}
