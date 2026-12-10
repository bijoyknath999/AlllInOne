package com.allinone.app.job;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * A reminder, optionally tied to a job.
 *
 * <p>Two shapes cover everything the module needs: a one-off alarm ("admit card download
 * opens", "exam tomorrow") and a daily alarm with an optional last day ("revise every
 * morning until the exam"). The daily one keeps its hour and minute in {@link #atMs}'s
 * time of day, and starts no earlier than that timestamp's date.
 */
public class JobReminder {

    public static final int REPEAT_ONCE  = 0;
    public static final int REPEAT_DAILY = 1;

    public long id;
    /** 0 when the reminder is not tied to any job. */
    public long jobId;
    public String label = "";
    public int repeat = REPEAT_ONCE;
    public long atMs;
    /** Last day a daily reminder fires on ({@code yyyy-MM-dd}); empty means forever. */
    public String untilDay = "";
    public boolean enabled = true;

    /** The next time this should fire, or 0 when it never will again. */
    public long nextFireMs(long now) {
        if (!enabled) return 0;
        if (repeat == REPEAT_ONCE) return atMs > now ? atMs : 0;

        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(atMs);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(Math.max(now, atMs));
        c.set(Calendar.HOUR_OF_DAY, at.get(Calendar.HOUR_OF_DAY));
        c.set(Calendar.MINUTE, at.get(Calendar.MINUTE));
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_MONTH, 1);

        if (!untilDay.isEmpty()
                && JobApplication.dayKey(c.getTimeInMillis()).compareTo(untilDay) > 0) {
            return 0;
        }
        return c.getTimeInMillis();
    }

    public String describe() {
        String time = new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date(atMs));
        if (repeat == REPEAT_DAILY) {
            String s = "Daily at " + time;
            if (!untilDay.isEmpty()) s += " until " + JobApplication.formatDay(untilDay);
            return s;
        }
        return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(atMs))
                + " at " + time;
    }
}
