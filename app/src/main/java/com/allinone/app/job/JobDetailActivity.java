package com.allinone.app.job;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.allinone.app.R;
import com.allinone.app.databinding.ActivityJobSimpleBinding;
import com.allinone.app.expense.UiKit;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Everything about one application: dates, circular, documents and reminders. */
public class JobDetailActivity extends AppCompatActivity {

    public static final String EXTRA_JOB_ID = "job_id";

    private ActivityJobSimpleBinding b;
    private JobDb db;
    private long jobId;
    private JobApplication job;

    /** Which list the next picked files go into. */
    private int pendingKind = JobDoc.KIND_DOCUMENT;
    /** Where the camera is writing, until it reports back. */
    private File pendingPhoto;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String[]> pickFiles =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(),
                    this::importUris);

    private final ActivityResultLauncher<Uri> takePhoto =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
                File f = pendingPhoto;
                pendingPhoto = null;
                if (f == null) return;
                if (!ok || !f.exists() || f.length() == 0) { f.delete(); return; }
                JobDoc d = new JobDoc();
                d.jobId = jobId;
                d.kind = pendingKind;
                d.name = f.getName();
                d.fileName = f.getName();
                d.mime = "image/jpeg";
                d.size = f.length();
                db.addDoc(d);
                render();
            });

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        EdgeToEdge.enable(this);
        b = ActivityJobSimpleBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        UiKit.applyInsets(b.getRoot());
        db = new JobDb(this);
        jobId = getIntent().getLongExtra(EXTRA_JOB_ID, 0);
        if (s != null) {
            // The camera app can push this screen out of memory while it is open.
            pendingKind = s.getInt("pending_kind", JobDoc.KIND_DOCUMENT);
            String path = s.getString("pending_photo");
            if (path != null) pendingPhoto = new File(path);
        }

        b.btnBack.setOnClickListener(v -> finish());
        b.btnAction.setImageResource(R.drawable.ic_edit);
        b.btnAction.setVisibility(View.VISIBLE);
        b.btnAction.setOnClickListener(v -> startActivity(new Intent(this, JobEditActivity.class)
                .putExtra(JobEditActivity.EXTRA_JOB_ID, jobId)));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("pending_kind", pendingKind);
        if (pendingPhoto != null) out.putString("pending_photo", pendingPhoto.getAbsolutePath());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        jobId = intent.getLongExtra(EXTRA_JOB_ID, jobId);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }

    // ── Render ───────────────────────────────────────────────────────────────

    private void render() {
        job = db.getJob(jobId);
        if (job == null) { finish(); return; }
        b.tvTitle.setText(job.title);
        LinearLayout c = b.llContent;
        c.removeAllViews();

        c.addView(headerCard());

        heading(c, "Timeline");
        c.addView(timeline());

        heading(c, "Login & tracking");
        boolean anyId = false;
        if (!job.userId.isEmpty()) { c.addView(idRow("User ID", job.userId)); anyId = true; }
        if (!job.password.isEmpty()) { c.addView(passwordRow()); anyId = true; }
        if (!job.trackingNo.isEmpty()) {
            c.addView(idRow("Tracking number", job.trackingNo));
            anyId = true;
        }
        if (!job.rollNo.isEmpty()) { c.addView(idRow("Roll number", job.rollNo)); anyId = true; }
        if (!anyId) {
            View add = UiKit.row(this, 0, "Add user ID, password & tracking number",
                    "Saved with the job so you can log in for the admit card later",
                    "›", getColor(R.color.job_accent),
                    v -> startActivity(new Intent(this, JobEditActivity.class)
                            .putExtra(JobEditActivity.EXTRA_JOB_ID, jobId)));
            c.addView(add);
        }

        if (!job.link.isEmpty() || !job.note.isEmpty()) {
            heading(c, "Details");
            if (!job.link.isEmpty()) {
                c.addView(UiKit.row(this, 0, "Link", job.link, "Open",
                        getColor(R.color.job_accent), v -> openLink(job.link)));
            }
            if (!job.note.isEmpty()) {
                c.addView(UiKit.row(this, 0, "Notes", job.note, null, 0, null));
            }
        }

        List<JobDoc> docs = db.listDocs(jobId);
        heading(c, "Job circular");
        boolean hasCircular = false;
        for (JobDoc d : docs) {
            if (d.kind != JobDoc.KIND_CIRCULAR) continue;
            hasCircular = true;
            if (d.isImage()) c.addView(thumbnail(d));
            c.addView(docRow(d));
        }
        c.addView(actionRow(
                hasCircular ? "+ Add page" : "+ Attach circular (PDF / image)",
                v -> pick(JobDoc.KIND_CIRCULAR, new String[]{"application/pdf", "image/*"}),
                "📷 Photo", v -> photo(JobDoc.KIND_CIRCULAR)));

        heading(c, "Application documents");
        int n = 0;
        for (JobDoc d : docs) {
            if (d.kind != JobDoc.KIND_DOCUMENT) continue;
            c.addView(docRow(d));
            n++;
        }
        if (n == 0) c.addView(hint("CV, photo, signature, certificates, payment slip, admit card…"));
        c.addView(actionRow("+ Add files (PDF, DOCX, images…)",
                v -> pick(JobDoc.KIND_DOCUMENT, new String[]{"*/*"}),
                "📷 Photo", v -> photo(JobDoc.KIND_DOCUMENT)));

        heading(c, "Reminders");
        List<JobReminder> rems = db.listReminders(jobId);
        for (JobReminder r : rems) {
            c.addView(JobUi.reminderRow(this, db, r, null, null,
                    v -> JobUi.editReminder(this, db, job, r, this::render)));
        }
        if (rems.isEmpty()) {
            c.addView(hint(job.needsApplying()
                    ? "No reminders yet. Quick setups include “daily until deadline”."
                    : "No reminders yet. Quick setups include “daily until exam”."));
        }
        c.addView(actionRow("+ Add reminder",
                v -> JobUi.editReminder(this, db, job, null, this::render), null, null));

        TextView del = new TextView(this);
        del.setText("Delete this application");
        del.setTextColor(getColor(R.color.expense_red));
        del.setTextSize(14f);
        del.setGravity(Gravity.CENTER);
        del.setPadding(0, UiKit.dp(this, 28), 0, UiKit.dp(this, 8));
        del.setOnClickListener(v -> confirmDelete());
        c.addView(del);
    }

    private View headerCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_job_card);
        int p = UiKit.dp(this, 18);
        card.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText(job.title);
        title.setTextColor(getColor(R.color.text_primary));
        title.setTextSize(19f);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        card.addView(title);

        if (!job.organization.isEmpty()) {
            TextView org = new TextView(this);
            org.setText(job.organization);
            org.setTextColor(getColor(R.color.text_secondary));
            org.setTextSize(13f);
            org.setPadding(0, UiKit.dp(this, 2), 0, 0);
            card.addView(org);
        }

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiKit.dp(this, 14), 0, 0);
        TextView pill = JobUi.pill(this, job.statusLabel() + "  ▾", job.statusColor());
        pill.setTextSize(13f);
        pill.setOnClickListener(v -> changeStatus());
        row.addView(pill);

        JobApplication.NextEvent ev = job.nextEvent();
        if (ev != null) {
            TextView cd = new TextView(this);
            cd.setText(ev.label + " " + JobApplication.countdown(ev.daysLeft));
            cd.setTextColor(ev.daysLeft <= 3 ? getColor(R.color.expense_red) : getColor(R.color.job_exam));
            cd.setTextSize(14f);
            cd.setTypeface(cd.getTypeface(), Typeface.BOLD);
            cd.setGravity(Gravity.END);
            cd.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(cd);
        }
        card.addView(row);

        if (job.needsApplying()) {
            TextView applied = new TextView(this);
            applied.setText("✓  Mark as applied");
            applied.setTextColor(getColor(R.color.text_primary));
            applied.setTextSize(14f);
            applied.setTypeface(applied.getTypeface(), Typeface.BOLD);
            applied.setGravity(Gravity.CENTER);
            applied.setBackgroundResource(R.drawable.bg_button_primary);
            applied.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    getColor(R.color.income_green)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 46));
            lp.topMargin = UiKit.dp(this, 14);
            applied.setLayoutParams(lp);
            applied.setOnClickListener(v -> markApplied());
            card.addView(applied);

            // The countdown above already says "Deadline in N days"; only add a line when it
            // cannot — the deadline has passed, or none was entered.
            if (ev == null) {
            TextView dl = new TextView(this);
            dl.setText(job.deadlineMissed() ? job.deadlineText() + " — did you apply?"
                    : job.deadlineText());
            dl.setTextColor(job.deadlineMissed() ? getColor(R.color.expense_red)
                    : getColor(R.color.text_secondary));
            dl.setTextSize(12f);
            dl.setGravity(Gravity.CENTER);
            dl.setPadding(0, UiKit.dp(this, 6), 0, 0);
            card.addView(dl);
            }
        }
        return card;
    }

    /** Applied today — or keeps an applied date already entered by hand. */
    private void markApplied() {
        job.status = JobApplication.ST_APPLIED;
        if (job.appliedDay.isEmpty()) job.appliedDay = JobApplication.today();
        db.saveJob(job);
        toast("Marked as applied on " + JobApplication.formatDay(job.appliedDay));
        render();
    }

    private View timeline() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_job_card);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 8), p, UiKit.dp(this, 8));
        String today = JobApplication.today();
        String examTime = job.examTimeMin >= 0 ? " · " + JobApplication.formatTime(job.examTimeMin) : "";
        timelineLine(box, "Circular published", job.publishedDay, "", today);
        timelineLine(box, "Application deadline", job.deadlineDay, "", today);
        timelineLine(box, "Applied on", job.appliedDay, "", today);
        timelineLine(box, "Expected exam", job.expectedExamDay, "", today);
        timelineLine(box, "Exam date", job.examDay, examTime, today);
        box.setOnClickListener(v -> startActivity(new Intent(this, JobEditActivity.class)
                .putExtra(JobEditActivity.EXTRA_JOB_ID, jobId)));
        return box;
    }

    private void timelineLine(LinearLayout box, String label, String day, String extra, String today) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));

        View dot = new View(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        boolean past = !day.isEmpty() && day.compareTo(today) < 0;
        g.setColor(day.isEmpty() ? getColor(R.color.divider)
                : past ? getColor(R.color.text_hint) : getColor(R.color.job_accent));
        dot.setBackground(g);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(UiKit.dp(this, 10), UiKit.dp(this, 10));
        dl.setMarginEnd(UiKit.dp(this, 12));
        dot.setLayoutParams(dl);
        r.addView(dot);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(getColor(R.color.text_secondary));
        l.setTextSize(13f);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(l);

        TextView v = new TextView(this);
        if (day.isEmpty()) {
            v.setText("—");
            v.setTextColor(getColor(R.color.text_hint));
        } else {
            long left = JobApplication.daysUntil(day);
            v.setText(JobApplication.formatDay(day) + extra
                    + (left >= 0 && left <= 60 ? "\n" + JobApplication.countdown(left) : ""));
            v.setTextColor(past ? getColor(R.color.text_hint) : getColor(R.color.text_primary));
        }
        v.setTextSize(13f);
        v.setGravity(Gravity.END);
        r.addView(v);
        box.addView(r);
    }

    private View docRow(final JobDoc d) {
        String icon = d.isPdf() ? "PDF" : d.isImage() ? "IMG" : ext(d.name);
        View row = UiKit.row(this, 0, d.name,
                icon + " · " + JobDoc.formatSize(d.size) + " · added "
                        + new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(d.addedAt)),
                "⋯", getColor(R.color.text_secondary), v -> JobFiles.open(this, d));
        // The "⋯" on the right is the visible affordance for the long-press menu.
        View right = ((LinearLayout) row).getChildAt(((LinearLayout) row).getChildCount() - 1);
        right.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        right.setOnClickListener(v -> docMenu(d));
        row.setOnLongClickListener(v -> { docMenu(d); return true; });
        return row;
    }

    private View thumbnail(JobDoc d) {
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(this, 8);
        iv.setLayoutParams(lp);
        iv.setMaxHeight(UiKit.dp(this, 320));
        iv.setOnClickListener(v -> JobFiles.open(this, d));
        final File f = JobFiles.fileOf(this, d);
        final int target = getResources().getDisplayMetrics().widthPixels;
        io.execute(() -> {
            Bitmap bm = decodeSampled(f, target);
            if (bm != null) main.post(() -> iv.setImageBitmap(bm));
        });
        return iv;
    }

    private static Bitmap decodeSampled(File f, int targetWidth) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= targetWidth) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    // ── Actions ──────────────────────────────────────────────────────────────

    private void changeStatus() {
        new AlertDialog.Builder(this)
                .setTitle("Status")
                .setSingleChoiceItems(JobApplication.STATUS_LABELS, job.status, (d, which) -> {
                    db.setStatus(jobId, which);
                    d.dismiss();
                    render();
                })
                .show();
    }

    private void pick(int kind, String[] mimes) {
        pendingKind = kind;
        pickFiles.launch(mimes);
    }

    private void photo(int kind) {
        pendingKind = kind;
        String name = (kind == JobDoc.KIND_CIRCULAR ? "circular_" : "doc_")
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
        pendingPhoto = JobFiles.uniqueFile(JobFiles.jobDir(this, jobId), name);
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", pendingPhoto);
        try {
            takePhoto.launch(uri);
        } catch (Exception e) {
            pendingPhoto = null;
            toast("No camera app available");
        }
    }

    private void importUris(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        final int kind = pendingKind;
        final Context app = getApplicationContext();
        toast("Adding " + JobUi.plural(uris.size(), "file") + "…");
        io.execute(() -> {
            int ok = 0;
            String err = null;
            for (Uri u : uris) {
                try {
                    JobFiles.importUri(app, db, jobId, u, kind);
                    ok++;
                } catch (Exception e) {
                    err = e.getMessage();
                }
            }
            final int added = ok;
            final String error = err;
            main.post(() -> {
                if (isDestroyed()) return;
                render();
                toast(error == null ? "Added " + JobUi.plural(added, "file")
                        : "Added " + added + ", failed: " + error);
            });
        });
    }

    private void docMenu(final JobDoc d) {
        String move = d.kind == JobDoc.KIND_CIRCULAR ? "Move to documents" : "Mark as circular";
        new AlertDialog.Builder(this)
                .setTitle(d.name)
                .setItems(new String[]{"Open", "Share", "Rename", move, "Delete"}, (dlg, w) -> {
                    switch (w) {
                        case 0: JobFiles.open(this, d); break;
                        case 1: JobFiles.share(this, d); break;
                        case 2: rename(d); break;
                        case 3:
                            db.setDocKind(d.id, d.kind == JobDoc.KIND_CIRCULAR
                                    ? JobDoc.KIND_DOCUMENT : JobDoc.KIND_CIRCULAR);
                            render();
                            break;
                        default:
                            new AlertDialog.Builder(this)
                                    .setMessage("Delete “" + d.name + "”?")
                                    .setPositiveButton("Delete", (x, y) -> {
                                        JobFiles.deleteDoc(this, db, d);
                                        render();
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                    }
                })
                .show();
    }

    private void rename(final JobDoc d) {
        final EditText et = JobUi.input(this, "Name", d.name, false);
        LinearLayout box = new LinearLayout(this);
        int p = UiKit.dp(this, 20);
        box.setPadding(p, UiKit.dp(this, 8), p, 0);
        box.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(box)
                .setPositiveButton("Save", (x, y) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty()) { db.renameDoc(d.id, n); render(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Delete application?")
                .setMessage("“" + job.title + "” with its files and reminders will be removed "
                        + "from this phone. Export a backup first if you might need them.")
                .setPositiveButton("Delete", (d, w) -> {
                    JobReminderScheduler.cancelAllFor(this, db.listReminders(jobId));
                    db.deleteJob(jobId);
                    JobFiles.deleteJobFiles(this, jobId);
                    toast("Deleted");
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private View idRow(String label, String value) {
        return UiKit.row(this, 0, label, value, "Copy", getColor(R.color.job_accent),
                v -> copy(label, value, false));
    }

    /**
     * Password row: masked until tapped, and re-masked every time the page is rebuilt, so it
     * is never left on screen by accident. "Copy" works without revealing it.
     */
    private View passwordRow() {
        final String mask = "••••••••";
        LinearLayout row = (LinearLayout) UiKit.row(this, 0, "Password", mask, "Copy",
                getColor(R.color.job_accent), null);
        LinearLayout texts = (LinearLayout) row.getChildAt(0);
        final TextView value = (TextView) texts.getChildAt(1);
        final TextView hint = new TextView(this);
        hint.setText("Tap to show");
        hint.setTextColor(getColor(R.color.text_hint));
        hint.setTextSize(11f);
        texts.addView(hint);

        row.setClickable(true);
        row.setOnClickListener(v -> {
            boolean showing = !mask.contentEquals(value.getText());
            value.setText(showing ? mask : job.password);
            hint.setText(showing ? "Tap to show" : "Tap to hide");
        });
        View copyBtn = row.getChildAt(row.getChildCount() - 1);
        copyBtn.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        copyBtn.setOnClickListener(v -> copy("Password", job.password, true));
        return row;
    }

    /**
     * @param sensitive flags the clip so Android 13+ hides it in the clipboard preview
     *                  instead of flashing the password on screen.
     */
    private void copy(String label, String text, boolean sensitive) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText(label, text);
        if (sensitive) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
        toast(label + " copied");
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("Cannot open link");
        }
    }

    // ── Small views ──────────────────────────────────────────────────────────

    private void heading(LinearLayout c, String text) {
        TextView h = UiKit.heading(this, text);
        h.setPadding(h.getPaddingLeft(), UiKit.dp(this, 18), 0, UiKit.dp(this, 8));
        c.addView(h);
    }

    private TextView hint(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.text_hint));
        tv.setTextSize(12f);
        tv.setPadding(UiKit.dp(this, 2), 0, 0, UiKit.dp(this, 8));
        return tv;
    }

    /** A primary text button, optionally with a smaller second one beside it. */
    private View actionRow(String text, View.OnClickListener click,
                           String text2, View.OnClickListener click2) {
        LinearLayout row = new LinearLayout(this);
        row.addView(actionButton(text, click, 1f));
        if (text2 != null) {
            View sec = actionButton(text2, click2, 0f);
            ((LinearLayout.LayoutParams) sec.getLayoutParams()).setMarginStart(UiKit.dp(this, 8));
            row.addView(sec);
        }
        return row;
    }

    private View actionButton(String text, View.OnClickListener click, float weight) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.job_accent));
        tv.setTextSize(13f);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_button_secondary);
        int h = UiKit.dp(this, 14);
        tv.setPadding(h, 0, h, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                weight > 0 ? 0 : LinearLayout.LayoutParams.WRAP_CONTENT, UiKit.dp(this, 44), weight);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(click);
        return tv;
    }

    private static String ext(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1
                ? name.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE";
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
