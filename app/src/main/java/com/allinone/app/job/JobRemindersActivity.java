package com.allinone.app.job;

import android.app.AlarmManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.allinone.app.R;
import com.allinone.app.databinding.ActivityJobSimpleBinding;
import com.allinone.app.expense.UiKit;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.List;

/** Every job reminder in one place, plus the daily "what's coming up" digest. */
public class JobRemindersActivity extends AppCompatActivity {

    private ActivityJobSimpleBinding b;
    private JobDb db;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        EdgeToEdge.enable(this);
        b = ActivityJobSimpleBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        UiKit.applyInsets(b.getRoot());
        db = new JobDb(this);

        b.tvTitle.setText(R.string.job_reminders);
        b.btnBack.setOnClickListener(v -> finish());
        b.btnAction.setVisibility(View.VISIBLE);
        b.btnAction.setOnClickListener(v -> addReminder());
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        LinearLayout c = b.llContent;
        c.removeAllViews();

        exactAlarmWarning(c);
        c.addView(applyCard());
        c.addView(digestCard());

        List<JobApplication> jobs = db.listJobs();
        List<JobReminder> on = new ArrayList<>(), off = new ArrayList<>();
        for (JobReminder r : db.listAllReminders()) (r.enabled ? on : off).add(r);

        c.addView(heading("Active"));
        if (on.isEmpty()) c.addView(UiKit.emptyHint(this,
                "No active reminders.\nTap + to add one, or open a job for quick setups."));
        for (JobReminder r : on) c.addView(row(r, jobs));

        if (!off.isEmpty()) {
            c.addView(heading("Off / finished"));
            for (JobReminder r : off) c.addView(row(r, jobs));
        }
    }

    private View row(JobReminder r, List<JobApplication> jobs) {
        final JobApplication job = r.jobId > 0 ? findJob(jobs, r.jobId) : null;
        return JobUi.reminderRow(this, db, r, job == null ? "General" : job.title, this::render,
                v -> JobUi.editReminder(this, db, job, r, this::render));
    }

    private interface Setter { void set(boolean on, int minute); }
    private interface Getter { int get(); }

    private View applyCard() {
        return dailyCard("Apply reminder",
                "— lists every job still in “To apply” with its deadline, until you mark it applied.",
                JobReminderScheduler.applyEnabled(this),
                () -> JobReminderScheduler.applyMinute(this),
                (on, m) -> JobReminderScheduler.setApply(this, on, m));
    }

    private View digestCard() {
        return dailyCard("Daily digest",
                "— exams within 7 days and deadlines within 3 days, in one notification.",
                JobReminderScheduler.digestEnabled(this),
                () -> JobReminderScheduler.digestMinute(this),
                (on, m) -> JobReminderScheduler.setDigest(this, on, m));
    }

    /** A card with an on/off switch for one of the module's automatic daily notifications. */
    private View dailyCard(String title, String what, boolean enabled, Getter minute, Setter set) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.bg_job_card);
        int p = UiKit.dp(this, 16);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(this, 10);
        card.setLayoutParams(lp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(getColor(R.color.text_primary));
        t.setTextSize(15f);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        texts.addView(t);
        final TextView sub = new TextView(this);
        sub.setTextColor(getColor(R.color.text_secondary));
        sub.setTextSize(12f);
        sub.setPadding(0, UiKit.dp(this, 2), 0, 0);
        texts.addView(sub);
        card.addView(texts);

        final MaterialSwitch sw = new MaterialSwitch(this);
        sw.setChecked(enabled);
        card.addView(sw);

        Runnable refreshSub = () -> sub.setText("Every day at "
                + JobApplication.formatTime(minute.get()) + " " + what
                + "\nTap to change the time.");
        refreshSub.run();

        sw.setOnCheckedChangeListener((v, checked) -> set.set(checked, minute.get()));
        card.setOnClickListener(v -> JobUi.pickTime(this, minute.get(), m -> {
            set.set(true, m);
            sw.setChecked(true);
            refreshSub.run();
        }));
        return card;
    }

    private void addReminder() {
        final List<JobApplication> jobs = new ArrayList<>();
        for (JobApplication j : db.listJobs()) if (!j.isClosed()) jobs.add(j);
        if (jobs.isEmpty()) {
            JobUi.editReminder(this, db, null, null, this::render);
            return;
        }
        String[] names = new String[jobs.size() + 1];
        names[0] = "General (not tied to a job)";
        for (int i = 0; i < jobs.size(); i++) {
            JobApplication j = jobs.get(i);
            names[i + 1] = j.title + (j.organization.isEmpty() ? "" : " — " + j.organization);
        }
        new AlertDialog.Builder(this)
                .setTitle("Reminder for…")
                .setItems(names, (d, w) -> JobUi.editReminder(this, db,
                        w == 0 ? null : jobs.get(w - 1), null, this::render))
                .show();
    }

    /** Without exact-alarm access, Android may deliver reminders minutes late. */
    private void exactAlarmWarning(LinearLayout c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am.canScheduleExactAlarms()) return;
        View row = UiKit.row(this, getColor(R.color.job_exam), "Allow exact alarms",
                "Reminders may arrive late until you allow this. Tap to open settings.",
                null, 0, v -> startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName()))));
        c.addView(row);
    }

    private TextView heading(String text) {
        TextView h = UiKit.heading(this, text);
        h.setPadding(h.getPaddingLeft(), UiKit.dp(this, 18), 0, UiKit.dp(this, 8));
        return h;
    }

    private static JobApplication findJob(List<JobApplication> jobs, long id) {
        for (JobApplication j : jobs) if (j.id == id) return j;
        return null;
    }
}
