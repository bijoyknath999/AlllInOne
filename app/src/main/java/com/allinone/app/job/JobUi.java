package com.allinone.app.job;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.allinone.app.R;
import com.allinone.app.expense.UiKit;

import java.util.Calendar;
import java.util.Locale;

/** Widgets and dialogs shared by the job tracker screens. */
public final class JobUi {

    private JobUi() {}

    public interface OnDay { void picked(String day); }
    public interface OnMinute { void picked(int minuteOfDay); }

    public static void pickDay(Context ctx, String current, OnDay cb) {
        Calendar c = Calendar.getInstance();
        long ms = JobApplication.dayStartMs(current);
        if (ms > 0) c.setTimeInMillis(ms);
        new DatePickerDialog(ctx, (v, y, m, d) -> cb.picked(JobApplication.dayKey(y, m, d)),
                c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    public static void pickTime(Context ctx, int currentMin, OnMinute cb) {
        int m = currentMin < 0 ? 10 * 60 : currentMin;
        new TimePickerDialog(ctx, (v, h, mi) -> cb.picked(h * 60 + mi), m / 60, m % 60, false)
                .show();
    }

    /** Small rounded status pill. */
    public static TextView pill(Context ctx, String text, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(11f);
        tv.setTypeface(tv.getTypeface(), Typeface.BOLD);
        int h = UiKit.dp(ctx, 8), v = UiKit.dp(ctx, 3);
        tv.setPadding(h, v, h, v);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((color & 0x00FFFFFF) | 0x26000000);
        bg.setCornerRadius(UiKit.dp(ctx, 10));
        tv.setBackground(bg);
        return tv;
    }

    /** Selectable chip used for filters and the status picker. */
    public static TextView chip(Context ctx, String text, boolean selected, int accent) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setGravity(Gravity.CENTER);
        int h = UiKit.dp(ctx, 14), v = UiKit.dp(ctx, 7);
        tv.setPadding(h, v, h, v);
        tv.setClickable(true);
        tv.setFocusable(true);
        styleChip(ctx, tv, selected, accent);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(UiKit.dp(ctx, 8));
        lp.bottomMargin = UiKit.dp(ctx, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    public static void styleChip(Context ctx, TextView tv, boolean selected, int accent) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(UiKit.dp(ctx, 14));
        if (selected) {
            bg.setColor((accent & 0x00FFFFFF) | 0x33000000);
            bg.setStroke(UiKit.dp(ctx, 1), accent);
            tv.setTextColor(0xFFFFFFFF);
        } else {
            bg.setColor(ctx.getColor(R.color.chip_bg));
            bg.setStroke(UiKit.dp(ctx, 1), 0xFF2A2A4A);
            tv.setTextColor(ctx.getColor(R.color.text_secondary));
        }
        tv.setBackground(bg);
    }

    public static EditText input(Context ctx, String hint, String value, boolean multiLine) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value);
        et.setTextColor(ctx.getColor(R.color.text_primary));
        et.setHintTextColor(ctx.getColor(R.color.text_hint));
        et.setBackgroundResource(R.drawable.bg_input_field);
        et.setTextSize(14f);
        int p = UiKit.dp(ctx, 12);
        et.setPadding(p, p, p, p);
        et.setInputType(multiLine
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(ctx, 10);
        et.setLayoutParams(lp);
        return et;
    }

    /** "LABEL" caption above a tappable value. Returns the value view. */
    public static TextView field(Context ctx, LinearLayout parent, String label) {
        TextView lab = new TextView(ctx);
        lab.setText(label.toUpperCase(Locale.getDefault()));
        lab.setTextColor(ctx.getColor(R.color.text_hint));
        lab.setTextSize(10f);
        lab.setLetterSpacing(0.1f);
        lab.setPadding(0, UiKit.dp(ctx, 8), 0, 0);
        parent.addView(lab);

        TextView val = new TextView(ctx);
        val.setTextColor(ctx.getColor(R.color.job_accent));
        val.setTextSize(16f);
        val.setPadding(0, UiKit.dp(ctx, 4), 0, UiKit.dp(ctx, 6));
        val.setClickable(true);
        val.setFocusable(true);
        parent.addView(val);
        return val;
    }

    // ── Reminder editor ──────────────────────────────────────────────────────

    /**
     * Add or edit a reminder.
     *
     * @param job      the job it belongs to, or null for a general reminder. When a job is
     *                 given and the reminder is new, one-tap presets built from that job's
     *                 dates are offered first, since those cover nearly every real case.
     * @param existing the reminder to edit, or null to create one
     */
    public static void editReminder(final Activity act, final JobDb db, final JobApplication job,
                                    final JobReminder existing, final Runnable onSaved) {
        final JobReminder r = new JobReminder();
        if (existing != null) {
            r.id = existing.id;
            r.jobId = existing.jobId;
            r.label = existing.label;
            r.repeat = existing.repeat;
            r.atMs = existing.atMs;
            r.untilDay = existing.untilDay;
        } else {
            r.jobId = job == null ? 0 : job.id;
            Calendar c = Calendar.getInstance();
            c.add(Calendar.HOUR_OF_DAY, 1);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            r.atMs = c.getTimeInMillis();
        }

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(act, 20);
        box.setPadding(p, UiKit.dp(act, 8), p, 0);

        final EditText etLabel = input(act, "What to remind (e.g. Download admit card)",
                r.label, false);

        final TextView[] repeatChips = new TextView[2];
        final TextView tvDate, tvTime, tvUntil;

        // Presets row (new job reminders only)
        LinearLayout presetRow = null;
        if (existing == null && job != null) {
            TextView cap = new TextView(act);
            cap.setText("QUICK SETUP");
            cap.setTextColor(act.getColor(R.color.text_hint));
            cap.setTextSize(10f);
            cap.setLetterSpacing(0.1f);
            box.addView(cap);
            HorizontalScrollView hs = new HorizontalScrollView(act);
            hs.setHorizontalScrollBarEnabled(false);
            presetRow = new LinearLayout(act);
            presetRow.setPadding(0, UiKit.dp(act, 6), 0, UiKit.dp(act, 4));
            hs.addView(presetRow);
            box.addView(hs);
        }

        box.addView(etLabel);

        LinearLayout repeatRow = new LinearLayout(act);
        box.addView(repeatRow);
        tvDate = field(act, box, "Date");
        tvTime = field(act, box, "Time");
        tvUntil = field(act, box, "Repeat until (optional)");
        final View untilLabel = box.getChildAt(box.getChildCount() - 2);

        final int accent = act.getColor(R.color.job_accent);
        final Runnable refresh = () -> {
            styleChip(act, repeatChips[0], r.repeat == JobReminder.REPEAT_ONCE, accent);
            styleChip(act, repeatChips[1], r.repeat == JobReminder.REPEAT_DAILY, accent);
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(r.atMs);
            String day = JobApplication.dayKey(r.atMs);
            tvDate.setText((r.repeat == JobReminder.REPEAT_DAILY ? "Starting " : "")
                    + JobApplication.formatDay(day));
            tvTime.setText(JobApplication.formatTime(
                    c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)));
            boolean daily = r.repeat == JobReminder.REPEAT_DAILY;
            tvUntil.setVisibility(daily ? View.VISIBLE : View.GONE);
            untilLabel.setVisibility(daily ? View.VISIBLE : View.GONE);
            tvUntil.setText(r.untilDay.isEmpty() ? "Forever (tap to set)"
                    : JobApplication.formatDay(r.untilDay) + "   ✕ clear");
        };

        repeatChips[0] = chip(act, "Once", true, accent);
        repeatChips[1] = chip(act, "Every day", false, accent);
        repeatChips[0].setOnClickListener(v -> { r.repeat = JobReminder.REPEAT_ONCE; refresh.run(); });
        repeatChips[1].setOnClickListener(v -> { r.repeat = JobReminder.REPEAT_DAILY; refresh.run(); });
        repeatRow.addView(repeatChips[0]);
        repeatRow.addView(repeatChips[1]);

        tvDate.setOnClickListener(v -> pickDay(act, JobApplication.dayKey(r.atMs), day -> {
            r.atMs = withDay(r.atMs, day);
            refresh.run();
        }));
        tvTime.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(r.atMs);
            pickTime(act, c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), min -> {
                c.set(Calendar.HOUR_OF_DAY, min / 60);
                c.set(Calendar.MINUTE, min % 60);
                r.atMs = c.getTimeInMillis();
                refresh.run();
            });
        });
        tvUntil.setOnClickListener(v -> {
            if (!r.untilDay.isEmpty()) { r.untilDay = ""; refresh.run(); return; }
            pickDay(act, JobApplication.dayKey(r.atMs), day -> { r.untilDay = day; refresh.run(); });
        });

        if (presetRow != null) addPresets(act, presetRow, job, r, etLabel, refresh);
        refresh.run();

        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle(existing == null ? "New reminder" : "Edit reminder")
                .setView(wrapScroll(act, box))
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null);
        if (existing != null) {
            b.setNeutralButton("Delete", (d, w) -> {
                JobReminderScheduler.cancel(act, existing.id);
                db.deleteReminder(existing.id);
                if (onSaved != null) onSaved.run();
            });
        }
        final AlertDialog dlg = b.create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            r.label = etLabel.getText().toString().trim();
            r.enabled = true;
            if (r.nextFireMs(System.currentTimeMillis()) == 0) {
                // Saving an alarm that can never fire would show a reminder that silently
                // does nothing — refuse it while the user can still fix the time.
                Toast.makeText(act, "That time has already passed", Toast.LENGTH_SHORT).show();
                return;
            }
            db.saveReminder(r);
            JobReminderScheduler.schedule(act, r);
            Toast.makeText(act, "Reminder set — " + r.describe(), Toast.LENGTH_SHORT).show();
            dlg.dismiss();
            if (onSaved != null) onSaved.run();
        }));
        dlg.show();
    }

    private static void addPresets(Activity act, LinearLayout row, JobApplication job,
                                   JobReminder r, EditText etLabel, Runnable refresh) {
        int accent = act.getColor(R.color.job_accent);
        String today = JobApplication.today();
        String exam = job.bestExamDay();
        int examMin = job.examTimeMin;

        if (!exam.isEmpty() && exam.compareTo(today) >= 0) {
            preset(act, row, "Daily until exam", accent, () -> {
                r.repeat = JobReminder.REPEAT_DAILY;
                r.atMs = at(today, 8 * 60);
                r.untilDay = exam;
                etLabel.setText("Prepare for " + job.title + " exam");
            }, refresh);
            String dayBefore = shiftDay(exam, -1);
            if (dayBefore.compareTo(today) >= 0) {
                preset(act, row, "Day before exam", accent, () -> {
                    r.repeat = JobReminder.REPEAT_ONCE;
                    r.atMs = at(dayBefore, 20 * 60);
                    r.untilDay = "";
                    etLabel.setText("Exam tomorrow — check admit card & centre");
                }, refresh);
            }
            preset(act, row, "Exam morning", accent, () -> {
                r.repeat = JobReminder.REPEAT_ONCE;
                int m = examMin >= 0 ? Math.max(0, examMin - 120) : 6 * 60;
                r.atMs = at(exam, m);
                r.untilDay = "";
                etLabel.setText("Exam today" + (examMin >= 0
                        ? " at " + JobApplication.formatTime(examMin) : ""));
            }, refresh);
        }
        if (job.needsApplying() && !job.deadlineDay.isEmpty()
                && job.deadlineDay.compareTo(today) >= 0) {
            preset(act, row, "Daily until deadline", accent, () -> {
                r.repeat = JobReminder.REPEAT_DAILY;
                r.atMs = at(today, 20 * 60);
                r.untilDay = job.deadlineDay;
                etLabel.setText("Apply for " + job.title);
            }, refresh);
        }
        if (!job.deadlineDay.isEmpty() && job.deadlineDay.compareTo(today) >= 0) {
            String d = shiftDay(job.deadlineDay, -1).compareTo(today) >= 0
                    ? shiftDay(job.deadlineDay, -1) : job.deadlineDay;
            preset(act, row, "Before deadline", accent, () -> {
                r.repeat = JobReminder.REPEAT_ONCE;
                r.atMs = at(d, 10 * 60);
                r.untilDay = "";
                etLabel.setText("Last chance to apply");
            }, refresh);
        }
        preset(act, row, "In 1 week", accent, () -> {
            r.repeat = JobReminder.REPEAT_ONCE;
            r.atMs = at(shiftDay(today, 7), 10 * 60);
            r.untilDay = "";
            etLabel.setText("Check result / admit card notice");
        }, refresh);
    }

    private static void preset(Activity act, LinearLayout row, String text, int accent,
                               Runnable apply, Runnable refresh) {
        TextView c = chip(act, text, false, accent);
        c.setOnClickListener(v -> { apply.run(); refresh.run(); });
        row.addView(c);
    }

    public static View wrapScroll(Context ctx, View content) {
        android.widget.ScrollView sv = new android.widget.ScrollView(ctx);
        sv.addView(content);
        return sv;
    }

    static long at(String day, int minuteOfDay) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(JobApplication.dayStartMs(day));
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(Calendar.MINUTE, minuteOfDay % 60);
        return c.getTimeInMillis();
    }

    static long withDay(long ms, String day) {
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ms);
        return at(day, t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE));
    }

    static String shiftDay(String day, int delta) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(JobApplication.dayStartMs(day));
        c.add(Calendar.DAY_OF_MONTH, delta);
        return JobApplication.dayKey(c.getTimeInMillis());
    }

    /** Single-line reminder row for lists, with an on/off switch. */
    public static View reminderRow(final Activity act, final JobDb db, final JobReminder r,
                                   String jobTitle, final Runnable onChanged,
                                   final View.OnClickListener onClick) {
        LinearLayout box = (LinearLayout) UiKit.row(act,
                r.enabled ? act.getColor(R.color.job_accent) : act.getColor(R.color.text_hint),
                r.label.isEmpty() ? (jobTitle == null ? "Reminder" : jobTitle) : r.label,
                r.describe() + (jobTitle != null && !r.label.isEmpty() ? "\n" + jobTitle : ""),
                null, 0, onClick);
        com.google.android.material.materialswitch.MaterialSwitch sw =
                new com.google.android.material.materialswitch.MaterialSwitch(act);
        sw.setChecked(r.enabled);
        sw.setOnCheckedChangeListener((v, on) -> {
            r.enabled = on;
            if (on && r.nextFireMs(System.currentTimeMillis()) == 0) {
                Toast.makeText(act, "This reminder's time has passed — edit it to re-use",
                        Toast.LENGTH_SHORT).show();
                v.setChecked(false);
                return;
            }
            db.saveReminder(r);
            if (on) JobReminderScheduler.schedule(act, r);
            else JobReminderScheduler.cancel(act, r.id);
            if (onChanged != null) onChanged.run();
        });
        box.addView(sw);
        return box;
    }

    /** Builds a label like "3 jobs" or "1 job". */
    public static String plural(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }
}
