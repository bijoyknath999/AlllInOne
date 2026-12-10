package com.allinone.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.allinone.app.databinding.ActivityJobTrackerBinding;
import com.allinone.app.expense.UiKit;
import com.allinone.app.job.JobApplication;
import com.allinone.app.job.JobBackup;
import com.allinone.app.job.JobDb;
import com.allinone.app.job.JobDetailActivity;
import com.allinone.app.job.JobEditActivity;
import com.allinone.app.job.JobReminder;
import com.allinone.app.job.JobReminderScheduler;
import com.allinone.app.job.JobRemindersActivity;
import com.allinone.app.job.JobUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Job application tracker home: what is due next, every application with its status, and
 * the way into reminders and ZIP backup.
 */
public class JobTrackerActivity extends AppCompatActivity {

    /** Filter values beyond the status indexes. */
    private static final int F_ALL = -1;
    private static final int F_UPCOMING = -2;

    /** Opens the list filtered to "To apply" — used by the apply reminder notification. */
    public static final String EXTRA_SHOW_TO_APPLY = "show_to_apply";
    /** Rows shown in the "Not applied yet" card before it folds into a "show all" link. */
    private static final int TO_APPLY_ROWS = 5;

    private ActivityJobTrackerBinding b;
    private JobDb db;
    private int filter = F_ALL;
    private String query = "";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/zip"),
                    uri -> { if (uri != null) doExport(uri); });

    private final ActivityResultLauncher<String[]> importLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    uri -> { if (uri != null) confirmImport(uri); });

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        EdgeToEdge.enable(this);
        b = ActivityJobTrackerBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        UiKit.applyInsets(b.getRoot());
        db = new JobDb(this);

        b.btnBack.setOnClickListener(v -> finish());
        b.btnAdd.setOnClickListener(v -> startActivity(new Intent(this, JobEditActivity.class)));
        b.btnReminders.setOnClickListener(v ->
                startActivity(new Intent(this, JobRemindersActivity.class)));
        b.btnBackup.setOnClickListener(v -> showBackupSheet());
        b.etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b1, int c1) {}
            @Override public void onTextChanged(CharSequence c, int a, int b1, int c1) {}
            @Override public void afterTextChanged(Editable e) {
                query = e.toString().trim().toLowerCase(Locale.getDefault());
                renderList(db.listJobs());
            }
        });

        if (getIntent().getBooleanExtra(EXTRA_SHOW_TO_APPLY, false)) {
            filter = JobApplication.ST_TO_APPLY;
        }
        // Idempotent; makes sure the default-on apply reminder is armed on first use.
        JobReminderScheduler.scheduleApply(this);
        askNotificationPermission();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra(EXTRA_SHOW_TO_APPLY, false)) {
            filter = JobApplication.ST_TO_APPLY;
        }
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
        List<JobApplication> jobs = db.listJobs();
        renderOverview(jobs);
        renderToApply(jobs);
        renderFilters(jobs);
        renderList(jobs);
    }

    private void renderOverview(List<JobApplication> jobs) {
        String today = JobApplication.today();
        int active = 0, exams = 0, selected = 0;
        List<JobApplication> upcoming = new ArrayList<>();
        for (JobApplication j : jobs) {
            if (!j.isClosed()) active++;
            if (j.status == JobApplication.ST_SELECTED) selected++;
            if (j.examPending() && !j.bestExamDay().isEmpty()
                    && j.bestExamDay().compareTo(today) >= 0) exams++;
            if (j.nextEvent() != null) upcoming.add(j);
        }
        b.tvStatActive.setText(String.valueOf(active));
        b.tvStatExams.setText(String.valueOf(exams));
        b.tvStatSelected.setText(String.valueOf(selected));

        Collections.sort(upcoming, (x, y) ->
                Long.compare(x.nextEvent().daysLeft, y.nextEvent().daysLeft));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, upcoming.size()); i++) {
            JobApplication j = upcoming.get(i);
            JobApplication.NextEvent ev = j.nextEvent();
            if (sb.length() > 0) sb.append("\n");
            sb.append("• ").append(ev.label).append(" ")
              .append(JobApplication.countdown(ev.daysLeft)).append(" — ").append(j.title);
        }
        b.tvNextUp.setText(sb.length() == 0 ? "Nothing due. Add exam dates to see countdowns here."
                : sb);

        int activeRem = 0;
        for (JobReminder r : db.listAllReminders()) if (r.enabled) activeRem++;
        b.tvReminders.setText(activeRem == 0 ? getString(R.string.job_reminders)
                : getString(R.string.job_reminders) + " (" + activeRem + ")");
    }

    /**
     * The "Not applied yet" card: every job still in To apply, nearest deadline first, each
     * with a one-tap "Applied" so closing the loop costs less than ignoring it.
     */
    private void renderToApply(List<JobApplication> jobs) {
        List<JobApplication> pending = JobApplication.pendingApplications(jobs);
        LinearLayout box = b.llToApply;
        box.removeAllViews();
        if (pending.isEmpty()) {
            box.setVisibility(View.GONE);
            return;
        }
        box.setVisibility(View.VISIBLE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = new TextView(this);
        h.setText("NOT APPLIED YET  (" + pending.size() + ")");
        h.setTextColor(getColor(R.color.job_exam));
        h.setTextSize(11f);
        h.setLetterSpacing(0.1f);
        h.setTypeface(h.getTypeface(), Typeface.BOLD);
        h.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(h);
        TextView rem = new TextView(this);
        rem.setText(JobReminderScheduler.applyEnabled(this)
                ? "🔔 " + JobApplication.formatTime(JobReminderScheduler.applyMinute(this))
                : "🔕 reminder off");
        rem.setTextColor(getColor(R.color.text_hint));
        rem.setTextSize(12f);
        rem.setOnClickListener(v -> startActivity(new Intent(this, JobRemindersActivity.class)));
        head.addView(rem);
        box.addView(head);

        for (int i = 0; i < Math.min(TO_APPLY_ROWS, pending.size()); i++) {
            box.addView(toApplyRow(pending.get(i)));
        }
        if (pending.size() > TO_APPLY_ROWS) {
            TextView more = new TextView(this);
            more.setText("Show all " + pending.size() + " ›");
            more.setTextColor(getColor(R.color.job_accent));
            more.setTextSize(13f);
            more.setPadding(0, UiKit.dp(this, 10), 0, 0);
            more.setOnClickListener(v -> { filter = JobApplication.ST_TO_APPLY; render(); });
            box.addView(more);
        }
    }

    private View toApplyRow(final JobApplication j) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiKit.dp(this, 10), 0, 0);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> startActivity(new Intent(this, JobDetailActivity.class)
                .putExtra(JobDetailActivity.EXTRA_JOB_ID, j.id)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(this);
        t.setText(j.title);
        t.setTextColor(getColor(R.color.text_primary));
        t.setTextSize(14f);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t);

        TextView d = new TextView(this);
        long left = j.deadlineDay.isEmpty() ? Long.MAX_VALUE : JobApplication.daysUntil(j.deadlineDay);
        d.setText(j.deadlineMissed() ? j.deadlineText() + " — did you apply?" : j.deadlineText());
        d.setTextColor(left <= 1 ? getColor(R.color.expense_red)
                : left <= 3 ? getColor(R.color.job_exam) : getColor(R.color.text_secondary));
        d.setTextSize(12f);
        texts.addView(d);
        row.addView(texts);

        TextView done = new TextView(this);
        done.setText("Applied ✓");
        done.setTextColor(getColor(R.color.income_green));
        done.setTextSize(12f);
        done.setTypeface(done.getTypeface(), Typeface.BOLD);
        int ph = UiKit.dp(this, 12), pv = UiKit.dp(this, 7);
        done.setPadding(ph, pv, ph, pv);
        done.setBackground(JobUi.pill(this, "", getColor(R.color.income_green)).getBackground());
        done.setOnClickListener(v -> markApplied(j));
        row.addView(done);
        return row;
    }

    /** Applied today, with an Undo in case the tap was a slip. */
    private void markApplied(JobApplication j) {
        final int oldStatus = j.status;
        final String oldDay = j.appliedDay;
        j.status = JobApplication.ST_APPLIED;
        if (j.appliedDay.isEmpty()) j.appliedDay = JobApplication.today();
        db.saveJob(j);
        render();
        com.google.android.material.snackbar.Snackbar
                .make(b.getRoot(), "Marked “" + j.title + "” as applied",
                        com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction("Undo", v -> {
                    j.status = oldStatus;
                    j.appliedDay = oldDay;
                    db.saveJob(j);
                    render();
                })
                .show();
    }

    private void renderFilters(List<JobApplication> jobs) {
        b.llFilters.removeAllViews();
        int accent = getColor(R.color.job_accent);
        addFilter("All (" + jobs.size() + ")", F_ALL, accent);
        addFilter("Upcoming", F_UPCOMING, getColor(R.color.job_exam));
        for (int s = 0; s < JobApplication.STATUS_LABELS.length; s++) {
            int n = 0;
            for (JobApplication j : jobs) if (j.status == s) n++;
            // Hide empty statuses so the row stays short, but never hide the active filter.
            if (n == 0 && filter != s) continue;
            addFilter(JobApplication.labelOf(s) + " (" + n + ")", s, JobApplication.colorOf(s));
        }
    }

    private void addFilter(String text, int value, int accent) {
        TextView c = JobUi.chip(this, text, filter == value, accent);
        c.setOnClickListener(v -> {
            filter = value;
            render();
        });
        b.llFilters.addView(c);
    }

    private void renderList(List<JobApplication> all) {
        String today = JobApplication.today();
        List<JobApplication> shown = new ArrayList<>();
        for (JobApplication j : all) {
            if (filter == F_UPCOMING && j.nextEvent() == null) continue;
            if (filter >= 0 && j.status != filter) continue;
            if (!query.isEmpty()) {
                String hay = (j.title + " " + j.organization + " " + j.rollNo + " " + j.userId
                        + " " + j.trackingNo + " " + j.note)
                        .toLowerCase(Locale.getDefault());
                if (!hay.contains(query)) continue;
            }
            shown.add(j);
        }

        // Soonest deadline/exam first; then open applications; closed ones sink to the end.
        Collections.sort(shown, (x, y) -> {
            JobApplication.NextEvent ex = x.nextEvent(), ey = y.nextEvent();
            if (ex != null && ey != null) return Long.compare(ex.daysLeft, ey.daysLeft);
            if (ex != null) return -1;
            if (ey != null) return 1;
            if (x.isClosed() != y.isClosed()) return x.isClosed() ? 1 : -1;
            return Long.compare(y.createdAt, x.createdAt);
        });

        b.llList.removeAllViews();
        if (shown.isEmpty()) {
            b.llList.addView(UiKit.emptyHint(this, all.isEmpty()
                    ? getString(R.string.job_empty) : "No jobs match this filter."));
            return;
        }
        for (JobApplication j : shown) b.llList.addView(jobCard(j, today));
    }

    private View jobCard(final JobApplication j, String today) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_job_card);
        int p = UiKit.dp(this, 14);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(this, 10);
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> startActivity(new Intent(this, JobDetailActivity.class)
                .putExtra(JobDetailActivity.EXTRA_JOB_ID, j.id)));
        if (j.isClosed()) card.setAlpha(0.7f);

        // Title row: title + countdown
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(j.title.isEmpty() ? "(untitled)" : j.title);
        title.setTextColor(getColor(R.color.text_primary));
        title.setTextSize(15f);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(title);

        JobApplication.NextEvent ev = j.nextEvent();
        if (ev != null) {
            TextView cd = new TextView(this);
            cd.setText(ev.daysLeft == 0 ? "TODAY" : ev.daysLeft == 1 ? "1 day" : ev.daysLeft + " days");
            cd.setTextColor(ev.daysLeft <= 3 ? getColor(R.color.expense_red)
                    : ev.daysLeft <= 7 ? getColor(R.color.job_exam) : getColor(R.color.text_secondary));
            cd.setTextSize(13f);
            cd.setTypeface(cd.getTypeface(), Typeface.BOLD);
            top.addView(cd);
        }
        card.addView(top);

        if (!j.organization.isEmpty()) {
            TextView org = new TextView(this);
            org.setText(j.organization);
            org.setTextColor(getColor(R.color.text_secondary));
            org.setTextSize(12f);
            org.setPadding(0, UiKit.dp(this, 2), 0, 0);
            card.addView(org);
        }

        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.setPadding(0, UiKit.dp(this, 10), 0, 0);
        meta.addView(JobUi.pill(this, j.statusLabel(), j.statusColor()));
        TextView info = new TextView(this);
        StringBuilder sb = new StringBuilder();
        if (ev != null) sb.append(ev.label).append(" ").append(JobApplication.formatDay(ev.day));
        else if (!j.appliedDay.isEmpty()) sb.append("Applied ").append(JobApplication.formatDay(j.appliedDay));
        int docs = db.countDocs(j.id);
        if (docs > 0) sb.append(sb.length() > 0 ? "  ·  " : "").append("📎 ").append(docs);
        info.setText(sb);
        info.setTextColor(getColor(R.color.text_hint));
        info.setTextSize(12f);
        info.setPadding(UiKit.dp(this, 10), 0, 0, 0);
        meta.addView(info);
        card.addView(meta);
        return card;
    }

    // ── Backup ───────────────────────────────────────────────────────────────

    private void showBackupSheet() {
        new AlertDialog.Builder(this)
                .setTitle("Backup & restore")
                .setMessage("The ZIP holds every job, reminder and attached file (circulars, "
                        + "CVs, certificates). Keep it in Drive or send it to yourself.\n\n"
                        + "⚠ It also contains your saved portal passwords, so keep it "
                        + "private — don't share it in groups.")
                .setPositiveButton("Export ZIP", (d, w) -> exportLauncher.launch(
                        "job_applications_" + new SimpleDateFormat("yyyyMMdd_HHmm",
                                Locale.US).format(new Date()) + ".zip"))
                .setNeutralButton("Import ZIP", (d, w) -> importLauncher.launch(
                        new String[]{"application/zip", "application/x-zip-compressed",
                                "application/octet-stream"}))
                .setNegativeButton("Close", null)
                .show();
    }

    private void doExport(Uri uri) {
        AlertDialog progress = busy("Creating backup…");
        io.execute(() -> {
            String msg;
            try {
                int n = JobBackup.export(getApplicationContext(), uri);
                msg = "Backed up " + JobUi.plural(n, "job");
            } catch (Exception e) {
                msg = "Backup failed: " + e.getMessage();
            }
            final String m = msg;
            main.post(() -> { progress.dismiss(); toast(m); });
        });
    }

    private void confirmImport(Uri uri) {
        new AlertDialog.Builder(this)
                .setTitle("Import backup?")
                .setMessage("Jobs in the backup are added to what you already have. A job "
                        + "that is already here (same title, organisation and dates) is skipped.")
                .setPositiveButton("Import", (d, w) -> doImport(uri))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void doImport(Uri uri) {
        AlertDialog progress = busy("Restoring…");
        io.execute(() -> {
            String msg;
            try {
                JobBackup.Result r = JobBackup.importFrom(getApplicationContext(), uri);
                msg = "Imported " + JobUi.plural(r.jobs, "job") + ", "
                        + JobUi.plural(r.docs, "file") + ", "
                        + JobUi.plural(r.reminders, "reminder")
                        + (r.skipped > 0 ? " · " + r.skipped + " already here" : "");
            } catch (Exception e) {
                msg = "Import failed: " + e.getMessage();
            }
            final String m = msg;
            main.post(() -> { progress.dismiss(); render(); toast(m); });
        });
    }

    private AlertDialog busy(String text) {
        return new AlertDialog.Builder(this).setMessage(text).setCancelable(false).show();
    }

    // ── Permissions ──────────────────────────────────────────────────────────

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 43);
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
