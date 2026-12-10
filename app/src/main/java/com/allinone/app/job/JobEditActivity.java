package com.allinone.app.job;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.allinone.app.R;
import com.allinone.app.databinding.ActivityJobSimpleBinding;
import com.allinone.app.expense.UiKit;
import com.allinone.app.study.FlowLayout;

import java.util.Locale;

/** Create or edit one job application. */
public class JobEditActivity extends AppCompatActivity {

    public static final String EXTRA_JOB_ID = "job_id";

    private ActivityJobSimpleBinding b;
    private JobDb db;
    private JobApplication job;
    /** Set once the user taps a status, so auto-advancing never overrides their choice. */
    private boolean statusTouched;

    private EditText etTitle, etOrg, etRoll, etUserId, etPassword, etTracking, etLink, etNote;
    private FlowLayout statusBox;
    private TextView tvPublished, tvDeadline, tvApplied, tvExpected, tvExam, tvExamTime;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        EdgeToEdge.enable(this);
        b = ActivityJobSimpleBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());
        UiKit.applyInsets(b.getRoot());
        db = new JobDb(this);

        long id = getIntent().getLongExtra(EXTRA_JOB_ID, 0);
        job = id > 0 ? db.getJob(id) : null;
        boolean isNew = job == null;
        if (isNew) job = new JobApplication();

        b.tvTitle.setText(isNew ? "New application" : "Edit application");
        b.btnBack.setOnClickListener(v -> finish());
        buildForm();
    }

    private void buildForm() {
        LinearLayout c = b.llContent;

        section(c, "Job");
        etTitle = JobUi.input(this, "Job title / post name *", job.title, false);
        etOrg = JobUi.input(this, "Organisation / ministry / company", job.organization, false);
        c.addView(etTitle);
        c.addView(etOrg);

        section(c, "Status");
        statusBox = new FlowLayout(this);
        c.addView(statusBox);
        renderStatus();

        section(c, "Dates");
        tvPublished = dateField(c, "Circular published", () -> job.publishedDay,
                d -> job.publishedDay = d);
        tvDeadline = dateField(c, "Application deadline", () -> job.deadlineDay,
                d -> job.deadlineDay = d);
        tvApplied = dateField(c, "Applied on", () -> job.appliedDay, d -> {
            job.appliedDay = d;
            // Entering an applied date is the same act as applying; save the extra tap.
            if (!d.isEmpty() && !statusTouched && job.status == JobApplication.ST_TO_APPLY) {
                job.status = JobApplication.ST_APPLIED;
                renderStatus();
            }
        });
        tvExpected = dateField(c, "Expected exam date", () -> job.expectedExamDay,
                d -> job.expectedExamDay = d);
        tvExam = dateField(c, "Exam date (confirmed)", () -> job.examDay, d -> {
            job.examDay = d;
            if (!d.isEmpty() && !statusTouched && d.compareTo(JobApplication.today()) >= 0
                    && (job.status == JobApplication.ST_APPLIED
                        || job.status == JobApplication.ST_TO_APPLY)) {
                job.status = JobApplication.ST_EXAM_SOON;
                renderStatus();
            }
        });
        tvExamTime = JobUi.field(this, c, "Exam time");
        tvExamTime.setOnClickListener(v -> JobUi.pickTime(this, job.examTimeMin, m -> {
            job.examTimeMin = m;
            refreshDates();
        }));
        tvExamTime.setOnLongClickListener(v -> { job.examTimeMin = -1; refreshDates(); return true; });
        refreshDates();

        section(c, "Login & tracking");
        etUserId = idInput("User ID (portal login)", job.userId);
        c.addView(etUserId);
        c.addView(passwordRow());
        etTracking = idInput("Tracking / application number", job.trackingNo);
        c.addView(etTracking);
        etRoll = idInput("Roll number (from admit card)", job.rollNo);
        c.addView(etRoll);
        TextView secNote = new TextView(this);
        secNote.setText("The password is hidden on screen and never shown in notifications.");
        secNote.setTextColor(getColor(R.color.text_hint));
        secNote.setTextSize(11f);
        secNote.setPadding(UiKit.dp(this, 2), 0, 0, 0);
        c.addView(secNote);

        section(c, "Details");
        etLink = JobUi.input(this, "Circular or apply link (https://…)", job.link, false);
        etLink.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etNote = JobUi.input(this, "Notes — fee paid, exam centre, syllabus…", job.note, true);
        etNote.setMinLines(3);
        c.addView(etLink);
        c.addView(etNote);

        TextView save = new TextView(this);
        save.setText("Save");
        save.setTextColor(getColor(R.color.text_primary));
        save.setTextSize(15f);
        save.setGravity(android.view.Gravity.CENTER);
        save.setBackgroundResource(R.drawable.bg_button_primary);
        save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                getColor(R.color.job_accent)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 52));
        lp.topMargin = UiKit.dp(this, 16);
        save.setLayoutParams(lp);
        save.setOnClickListener(v -> save());
        c.addView(save);

        TextView hint = new TextView(this);
        hint.setText("Tip: long-press a date to clear it. Attach the circular and your "
                + "documents from the job's page after saving.");
        hint.setTextColor(getColor(R.color.text_hint));
        hint.setTextSize(12f);
        hint.setPadding(0, UiKit.dp(this, 12), 0, 0);
        c.addView(hint);
    }

    /** Single-line field for IDs: no auto-capitalisation or autocorrect mangling them. */
    private EditText idInput(String hint, String value) {
        EditText et = JobUi.input(this, hint, value, false);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        et.setSingleLine(true);
        return et;
    }

    /** Password field with a Show / Hide toggle beside it. */
    private View passwordRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = UiKit.dp(this, 10);
        row.setLayoutParams(rlp);

        etPassword = JobUi.input(this, "Password", job.password, false);
        final int hidden = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        final int shown = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        // No setSingleLine() here: it swaps in its own transformation method and would show
        // the password in clear text. Password input types are single-line already.
        etPassword.setInputType(hidden);
        etPassword.setTypeface(android.graphics.Typeface.DEFAULT);
        // Keep the password out of the keyboard's learned words and autofill suggestions.
        etPassword.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        etPassword.setLayoutParams(elp);
        row.addView(etPassword);

        final TextView toggle = new TextView(this);
        toggle.setText("Show");
        toggle.setTextColor(getColor(R.color.job_accent));
        toggle.setTextSize(13f);
        int p = UiKit.dp(this, 12);
        toggle.setPadding(p, p, UiKit.dp(this, 4), p);
        toggle.setOnClickListener(v -> {
            boolean isHidden = etPassword.getInputType() == hidden;
            int sel = etPassword.getSelectionEnd();
            etPassword.setInputType(isHidden ? shown : hidden);
            // setInputType resets the typeface to monospace for visible passwords; match the
            // other fields and keep the cursor where it was.
            etPassword.setTypeface(android.graphics.Typeface.DEFAULT);
            etPassword.setSelection(Math.max(0, sel));
            toggle.setText(isHidden ? "Hide" : "Show");
        });
        row.addView(toggle);
        return row;
    }

    private void renderStatus() {
        statusBox.removeAllViews();
        for (int s = 0; s < JobApplication.STATUS_LABELS.length; s++) {
            final int st = s;
            TextView chip = JobUi.chip(this, JobApplication.labelOf(s), job.status == s,
                    JobApplication.colorOf(s));
            chip.setOnClickListener(v -> {
                job.status = st;
                statusTouched = true;
                renderStatus();
            });
            statusBox.addView(chip);
        }
    }

    private interface Getter { String get(); }

    private TextView dateField(LinearLayout parent, String label, Getter get, JobUi.OnDay set) {
        TextView tv = JobUi.field(this, parent, label);
        tv.setOnClickListener(v -> JobUi.pickDay(this, get.get(), d -> {
            set.picked(d);
            refreshDates();
        }));
        tv.setOnLongClickListener(v -> {
            set.picked("");
            refreshDates();
            return true;
        });
        return tv;
    }

    private void refreshDates() {
        setDate(tvPublished, job.publishedDay);
        setDate(tvDeadline, job.deadlineDay);
        setDate(tvApplied, job.appliedDay);
        setDate(tvExpected, job.expectedExamDay);
        setDate(tvExam, job.examDay);
        tvExamTime.setText(job.examTimeMin < 0 ? "Not set" : JobApplication.formatTime(job.examTimeMin));
        tvExamTime.setAlpha(job.examTimeMin < 0 ? 0.55f : 1f);
    }

    private void setDate(TextView tv, String day) {
        if (day.isEmpty()) {
            tv.setText("Not set");
            tv.setAlpha(0.55f);
        } else {
            long left = JobApplication.daysUntil(day);
            tv.setText(JobApplication.formatDay(day) + "   (" + JobApplication.countdown(left) + ")");
            tv.setAlpha(1f);
        }
    }

    private void section(LinearLayout parent, String text) {
        TextView h = UiKit.heading(this, text);
        h.setPadding(h.getPaddingLeft(), UiKit.dp(this, 16), 0, UiKit.dp(this, 8));
        parent.addView(h);
    }

    private void save() {
        String title = etTitle.getText().toString().trim();
        if (title.isEmpty()) {
            etTitle.setError("Required");
            etTitle.requestFocus();
            return;
        }
        if (!job.deadlineDay.isEmpty() && !job.publishedDay.isEmpty()
                && job.deadlineDay.compareTo(job.publishedDay) < 0) {
            Toast.makeText(this, "Deadline is before the circular date", Toast.LENGTH_SHORT).show();
            return;
        }
        job.title = title;
        job.organization = etOrg.getText().toString().trim();
        job.rollNo = etRoll.getText().toString().trim();
        job.userId = etUserId.getText().toString().trim();
        // Not trimmed: a password may legitimately start or end with a space.
        job.password = etPassword.getText().toString();
        job.trackingNo = etTracking.getText().toString().trim();
        String link = etLink.getText().toString().trim();
        if (!link.isEmpty() && !link.toLowerCase(Locale.ROOT).matches("^[a-z]+://.*")) {
            link = "https://" + link;
        }
        job.link = link;
        job.note = etNote.getText().toString().trim();

        boolean isNew = job.id == 0;
        db.saveJob(job);
        // Reminders render the job's dates into their notification text at fire time, so
        // nothing needs re-arming here — except that a closed job should stop pinging.
        if (job.isClosed()) {
            for (JobReminder r : db.listReminders(job.id)) {
                if (r.enabled && r.repeat == JobReminder.REPEAT_DAILY) {
                    r.enabled = false;
                    db.saveReminder(r);
                    JobReminderScheduler.cancel(this, r.id);
                }
            }
        }
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        if (isNew) {
            startActivity(new Intent(this, JobDetailActivity.class)
                    .putExtra(JobDetailActivity.EXTRA_JOB_ID, job.id));
        }
        finish();
    }
}
