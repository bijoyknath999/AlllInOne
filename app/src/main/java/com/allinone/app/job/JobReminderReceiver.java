package com.allinone.app.job;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

import com.allinone.app.JobTrackerActivity;
import com.allinone.app.R;

import java.util.ArrayList;
import java.util.List;

/** Shows job reminders and the daily digest, and re-arms everything after a reboot. */
public class JobReminderReceiver extends BroadcastReceiver {

    public static final String CHANNEL = "job_tracker";
    private static final int NOTIF_BASE = 950_000;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            JobReminderScheduler.rescheduleAll(ctx);
            return;
        }
        createChannel(ctx);
        if (JobReminderScheduler.ACTION_APPLY.equals(action)) {
            showApplyReminder(ctx);
            JobReminderScheduler.scheduleApply(ctx);
        } else if (JobReminderScheduler.ACTION_DIGEST.equals(action)) {
            showDigest(ctx);
            JobReminderScheduler.scheduleDigest(ctx);
        } else if (JobReminderScheduler.ACTION_REMINDER.equals(action)) {
            long id = intent.getLongExtra(JobReminderScheduler.EXTRA_ID, -1);
            JobDb db = new JobDb(ctx);
            JobReminder r = db.getReminder(id);
            if (r == null || !r.enabled) return;
            if (isStaleApplyReminder(db, r)) {
                // A daily reminder that runs to the deadline exists to get the application
                // sent. Once it has been, keep quiet and switch it off for good.
                r.enabled = false;
                db.saveReminder(r);
                return;
            }
            showReminder(ctx, db, r);
            if (r.repeat == JobReminder.REPEAT_ONCE) {
                // A one-off reminder that has fired is done; leaving it "on" would show a
                // switch that claims an alarm is pending when none is.
                r.enabled = false;
                db.saveReminder(r);
            } else {
                JobReminderScheduler.schedule(ctx, r);
            }
        }
    }

    private static boolean isStaleApplyReminder(JobDb db, JobReminder r) {
        if (r.repeat != JobReminder.REPEAT_DAILY || r.jobId <= 0 || r.untilDay.isEmpty()) {
            return false;
        }
        JobApplication j = db.getJob(r.jobId);
        return j != null && !j.needsApplying() && r.untilDay.equals(j.deadlineDay);
    }

    private void showReminder(Context ctx, JobDb db, JobReminder r) {
        JobApplication j = r.jobId > 0 ? db.getJob(r.jobId) : null;
        String title = r.label.isEmpty() ? "Job reminder" : r.label;
        StringBuilder body = new StringBuilder();
        if (j != null) {
            if (r.label.isEmpty()) title = j.title;
            else body.append(j.title);
            if (!j.organization.isEmpty()) body.append(body.length() > 0 ? " · " : "")
                    .append(j.organization);
            JobApplication.NextEvent ev = j.nextEvent();
            if (ev != null) {
                body.append("\n").append(ev.label).append(" ")
                        .append(JobApplication.countdown(ev.daysLeft))
                        .append(" (").append(JobApplication.formatDay(ev.day)).append(")");
            }
            // IDs help on exam day; the password never goes into a notification, which can
            // be read off a locked screen.
            if (!j.rollNo.isEmpty()) body.append("\nRoll: ").append(j.rollNo);
            if (!j.userId.isEmpty()) body.append("\nUser ID: ").append(j.userId);
        }
        notify(ctx, NOTIF_BASE + (int) r.id, title, body.toString(), j == null ? 0 : j.id);
    }

    /**
     * One notification summing up everything due soon, instead of one per job.
     * Stays silent on days when nothing is close — a daily ping with nothing in it teaches
     * people to swipe the channel away.
     */
    private void showDigest(Context ctx) {
        List<String> lines = new ArrayList<>();
        for (JobApplication j : new JobDb(ctx).listJobs()) {
            JobApplication.NextEvent ev = j.nextEvent();
            if (ev == null) continue;
            // The apply reminder already lists every deadline; saying it twice is noise.
            boolean urgentDeadline = ev.label.equals(JobApplication.EV_DEADLINE) && ev.daysLeft <= 3
                    && !JobReminderScheduler.applyEnabled(ctx);
            boolean examSoon = !ev.label.equals(JobApplication.EV_DEADLINE) && ev.daysLeft <= 7;
            if (urgentDeadline || examSoon) {
                lines.add("• " + j.title + " — " + ev.label.toLowerCase() + " "
                        + JobApplication.countdown(ev.daysLeft));
            }
        }
        if (lines.isEmpty()) return;
        String title = lines.size() == 1 ? "1 job needs attention"
                : lines.size() + " jobs need attention";
        notify(ctx, JobReminderScheduler.REQ_DIGEST, title, android.text.TextUtils.join("\n", lines), 0);
    }

    /**
     * Lists every job still waiting to be applied for. Jobs whose deadline has passed are
     * left out — reminding daily about something that can no longer be done is only nagging;
     * the tracker's "Not applied yet" section still shows them so they can be closed off.
     */
    private void showApplyReminder(Context ctx) {
        List<String> lines = new ArrayList<>();
        int urgent = 0;
        for (JobApplication j : JobApplication.pendingApplications(new JobDb(ctx).listJobs())) {
            if (j.deadlineMissed()) continue;
            if (!j.deadlineDay.isEmpty() && JobApplication.daysUntil(j.deadlineDay) <= 1) urgent++;
            lines.add("• " + j.title + " — " + j.deadlineText().toLowerCase());
        }
        if (lines.isEmpty()) return;
        String title = urgent > 0
                ? "⚠ Apply soon — " + JobUi.plural(urgent, "deadline") + " today/tomorrow"
                : "Not applied yet: " + JobUi.plural(lines.size(), "job");
        notify(ctx, JobReminderScheduler.REQ_APPLY, title,
                android.text.TextUtils.join("\n", lines), 0);
    }

    private void notify(Context ctx, int notifId, String title, String body, long jobId) {
        Intent tap = new Intent(ctx, jobId > 0 ? JobDetailActivity.class : JobTrackerActivity.class);
        if (jobId > 0) tap.putExtra(JobDetailActivity.EXTRA_JOB_ID, jobId);
        if (notifId == JobReminderScheduler.REQ_APPLY) {
            tap.putExtra(JobTrackerActivity.EXTRA_SHOW_TO_APPLY, true);
        }
        tap.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, notifId, tap,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_job)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setColor(ctx.getColor(R.color.job_accent))
                .setPriority(NotificationCompat.PRIORITY_HIGH);
        NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(notifId, b.build());
    }

    public static void createChannel(Context ctx) {
        NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL, "Job Applications", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Exam, deadline and custom job reminders");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }
}
