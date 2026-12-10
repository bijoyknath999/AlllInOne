package com.allinone.app.job;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;
import java.util.List;

/**
 * Arms the alarms behind job reminders and the optional daily digest.
 *
 * <p>Each alarm fires once; the receiver re-arms the next occurrence after it shows the
 * notification. That keeps exact timing on every API level (repeating alarms are inexact
 * since API 19) and lets a daily reminder stop by itself after its last day.
 */
public final class JobReminderScheduler {

    private JobReminderScheduler() {}

    /** Request-code space for this module, clear of the Reminder and Study modules. */
    private static final int REQ_BASE   = 950_000;
    static final int REQ_DIGEST          = 949_999;
    static final int REQ_APPLY           = 949_998;

    static final String ACTION_REMINDER = "com.allinone.app.job.REMINDER";
    static final String ACTION_DIGEST   = "com.allinone.app.job.DIGEST";
    static final String ACTION_APPLY    = "com.allinone.app.job.APPLY";
    static final String EXTRA_ID        = "reminder_id";

    private static final String PREFS = "job_tracker";
    private static final String K_DIGEST_ON  = "digest_on";
    private static final String K_DIGEST_MIN = "digest_min";
    private static final String K_APPLY_ON   = "apply_on";
    private static final String K_APPLY_MIN  = "apply_min";

    // ── Single reminders ─────────────────────────────────────────────────────

    public static void schedule(Context ctx, JobReminder r) {
        cancel(ctx, r.id);
        long next = r.nextFireMs(System.currentTimeMillis());
        if (next <= 0) return;
        Intent i = new Intent(ctx, JobReminderReceiver.class)
                .setAction(ACTION_REMINDER)
                .putExtra(EXTRA_ID, r.id);
        setAlarm(ctx, next, PendingIntent.getBroadcast(ctx, REQ_BASE + (int) r.id, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    public static void cancel(Context ctx, long reminderId) {
        Intent i = new Intent(ctx, JobReminderReceiver.class).setAction(ACTION_REMINDER);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, REQ_BASE + (int) reminderId, i,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) {
            alarms(ctx).cancel(pi);
            pi.cancel();
        }
    }

    public static void cancelAllFor(Context ctx, List<JobReminder> list) {
        for (JobReminder r : list) cancel(ctx, r.id);
    }

    /** Re-arms everything: after boot, after a restore, after the clock changes. */
    public static void rescheduleAll(Context ctx) {
        for (JobReminder r : new JobDb(ctx).listAllReminders()) schedule(ctx, r);
        scheduleDigest(ctx);
        scheduleApply(ctx);
    }

    // ── Daily digest & apply reminder ────────────────────────────────────────

    public static boolean digestEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_DIGEST_ON, false);
    }

    /** Minutes after midnight; 8:00 AM by default. */
    public static int digestMinute(Context ctx) {
        return prefs(ctx).getInt(K_DIGEST_MIN, 8 * 60);
    }

    public static void setDigest(Context ctx, boolean on, int minute) {
        prefs(ctx).edit().putBoolean(K_DIGEST_ON, on).putInt(K_DIGEST_MIN, minute).apply();
        scheduleDigest(ctx);
    }

    public static void scheduleDigest(Context ctx) {
        scheduleDaily(ctx, ACTION_DIGEST, REQ_DIGEST, digestEnabled(ctx), digestMinute(ctx));
    }

    /**
     * The "you still haven't applied" reminder. On by default: it only ever speaks when a
     * job is waiting in "To apply", so it costs nothing until the user has such a job, and
     * a forgotten application is exactly the mistake this module exists to prevent.
     */
    public static boolean applyEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_APPLY_ON, true);
    }

    /** Minutes after midnight; 8:00 PM by default — when most people apply online. */
    public static int applyMinute(Context ctx) {
        return prefs(ctx).getInt(K_APPLY_MIN, 20 * 60);
    }

    public static void setApply(Context ctx, boolean on, int minute) {
        prefs(ctx).edit().putBoolean(K_APPLY_ON, on).putInt(K_APPLY_MIN, minute).apply();
        scheduleApply(ctx);
    }

    public static void scheduleApply(Context ctx) {
        scheduleDaily(ctx, ACTION_APPLY, REQ_APPLY, applyEnabled(ctx), applyMinute(ctx));
    }

    private static void scheduleDaily(Context ctx, String action, int req, boolean on, int min) {
        Intent i = new Intent(ctx, JobReminderReceiver.class).setAction(action);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (!on) {
            alarms(ctx).cancel(pi);
            return;
        }
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, min / 60);
        c.set(Calendar.MINUTE, min % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_MONTH, 1);
        setAlarm(ctx, c.getTimeInMillis(), pi);
    }

    // ── Plumbing ─────────────────────────────────────────────────────────────

    private static void setAlarm(Context ctx, long at, PendingIntent pi) {
        AlarmManager am = alarms(ctx);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    private static AlarmManager alarms(Context ctx) {
        return (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
