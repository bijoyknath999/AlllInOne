package com.allinone.app.job;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * One job the user is tracking, from the day its circular came out to the final result.
 *
 * <p>Dates are stored as {@code yyyy-MM-dd} strings, empty when unknown. Most of them start
 * empty — the exam date of a circular is rarely known on the day you apply — so "unknown"
 * has to be a first-class value rather than a zero timestamp that renders as 1970.
 */
public class JobApplication {

    // Status values are stored by index, so new ones must only ever be appended.
    public static final int ST_TO_APPLY   = 0;
    public static final int ST_APPLIED    = 1;
    public static final int ST_EXAM_SOON  = 2;
    public static final int ST_EXAM_DONE  = 3;
    public static final int ST_VIVA       = 4;
    public static final int ST_SELECTED   = 5;
    public static final int ST_REJECTED   = 6;

    public static final String[] STATUS_LABELS = {
            "To apply", "Applied", "Exam coming", "Exam done", "Viva / Interview",
            "Selected", "Not selected"
    };

    public static final int[] STATUS_COLORS = {
            0xFF9E9EB8, 0xFF3D8BFF, 0xFFFFB300, 0xFF00BFA6, 0xFFAB47BC,
            0xFF4CAF50, 0xFFE57373
    };

    public long id;
    public String title = "";
    public String organization = "";
    /** Exam roll number — what the admit card and results are looked up by. */
    public String rollNo = "";
    /** Login ID on the recruitment portal. */
    public String userId = "";
    /** Portal password, stored as plain text. */
    public String password = "";
    /** Application / payment tracking number from the confirmation page or SMS. */
    public String trackingNo = "";
    public String link = "";
    public String note = "";

    public String publishedDay = "";
    public String deadlineDay = "";
    public String appliedDay = "";
    public String expectedExamDay = "";
    public String examDay = "";
    /** Minutes after midnight, or -1 when the exam time is not known. */
    public int examTimeMin = -1;

    public int status = ST_TO_APPLY;
    public long createdAt;

    public String statusLabel() { return labelOf(status); }
    public int statusColor() { return colorOf(status); }

    public static String labelOf(int s) {
        return s >= 0 && s < STATUS_LABELS.length ? STATUS_LABELS[s] : "Unknown";
    }

    public static int colorOf(int s) {
        return s >= 0 && s < STATUS_COLORS.length ? STATUS_COLORS[s] : 0xFF9E9EB8;
    }

    /** Still waiting on the exam — the window in which exam reminders make sense. */
    public boolean examPending() {
        return status == ST_TO_APPLY || status == ST_APPLIED || status == ST_EXAM_SOON;
    }

    /** Still in "To apply" — the user means to apply but has not yet. */
    public boolean needsApplying() {
        return status == ST_TO_APPLY;
    }

    /** The deadline is behind us and the application was never marked as sent. */
    public boolean deadlineMissed() {
        return needsApplying() && !deadlineDay.isEmpty()
                && deadlineDay.compareTo(today()) < 0;
    }

    /**
     * Jobs still to apply for, most urgent first: nearest deadline, then those with no
     * deadline, then those whose deadline has already passed.
     */
    public static java.util.List<JobApplication> pendingApplications(
            java.util.List<JobApplication> all) {
        java.util.List<JobApplication> out = new java.util.ArrayList<>();
        for (JobApplication j : all) if (j.needsApplying()) out.add(j);
        java.util.Collections.sort(out, (a, b) -> Integer.compare(rank(a), rank(b)) != 0
                ? Integer.compare(rank(a), rank(b))
                : a.deadlineDay.compareTo(b.deadlineDay));
        return out;
    }

    private static int rank(JobApplication j) {
        if (j.deadlineMissed()) return 2;
        return j.deadlineDay.isEmpty() ? 1 : 0;
    }

    /** "Deadline in 3 days", "Deadline today", "No deadline set", "Deadline passed 2 days ago". */
    public String deadlineText() {
        if (deadlineDay.isEmpty()) return "No deadline set";
        long d = daysUntil(deadlineDay);
        if (d < 0) return "Deadline passed " + countdown(d);
        return "Deadline " + countdown(d);
    }

    public boolean isClosed() {
        return status == ST_SELECTED || status == ST_REJECTED;
    }

    /** The exam date if fixed, otherwise the expected one. Empty when neither is known. */
    public String bestExamDay() {
        return !examDay.isEmpty() ? examDay : expectedExamDay;
    }

    // ── What's next ──────────────────────────────────────────────────────────

    /** The next thing that needs the user's attention, for list sorting and badges. */
    public static class NextEvent {
        public final String label;
        public final String day;
        public final long daysLeft;
        NextEvent(String label, String day, long daysLeft) {
            this.label = label; this.day = day; this.daysLeft = daysLeft;
        }
    }

    /** Label of the "apply by" event; compared against, so keep it in one place. */
    public static final String EV_DEADLINE = "Deadline";

    public NextEvent nextEvent() {
        String today = today();
        if (status == ST_TO_APPLY && !deadlineDay.isEmpty() && deadlineDay.compareTo(today) >= 0) {
            return new NextEvent(EV_DEADLINE, deadlineDay, daysUntil(deadlineDay));
        }
        if (examPending()) {
            if (!examDay.isEmpty() && examDay.compareTo(today) >= 0) {
                return new NextEvent("Exam", examDay, daysUntil(examDay));
            }
            if (examDay.isEmpty() && !expectedExamDay.isEmpty()
                    && expectedExamDay.compareTo(today) >= 0) {
                return new NextEvent("Expected exam", expectedExamDay, daysUntil(expectedExamDay));
            }
        }
        return null;
    }

    /** "today", "tomorrow", "in 5 days", "3 days ago". */
    public static String countdown(long days) {
        if (days == 0) return "today";
        if (days == 1) return "tomorrow";
        if (days > 1) return "in " + days + " days";
        if (days == -1) return "yesterday";
        return (-days) + " days ago";
    }

    // ── Date helpers ─────────────────────────────────────────────────────────

    private static SimpleDateFormat keyFmt() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    }

    public static String today() {
        return keyFmt().format(new Date());
    }

    public static String dayKey(int y, int m, int d) {
        return String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d);
    }

    public static String dayKey(long ms) {
        return keyFmt().format(new Date(ms));
    }

    /** Midnight at the start of {@code day}, local time; 0 if unparseable. */
    public static long dayStartMs(String day) {
        if (day == null || day.isEmpty()) return 0;
        try {
            Date d = keyFmt().parse(day);
            return d == null ? 0 : d.getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    public static long daysUntil(String day) {
        Calendar a = Calendar.getInstance();
        a.set(Calendar.HOUR_OF_DAY, 0); a.set(Calendar.MINUTE, 0);
        a.set(Calendar.SECOND, 0); a.set(Calendar.MILLISECOND, 0);
        long target = dayStartMs(day);
        // Rounding rather than truncating absorbs the 23/25-hour days around DST changes.
        return Math.round((target - a.getTimeInMillis()) / (double) TimeUnit.DAYS.toMillis(1));
    }

    /** "12 Mar 2026", or "—" when the day is unknown. */
    public static String formatDay(String day) {
        long ms = dayStartMs(day);
        if (ms == 0) return "—";
        return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(ms));
    }

    public static String formatTime(int minutes) {
        if (minutes < 0) return "";
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, minutes / 60);
        c.set(Calendar.MINUTE, minutes % 60);
        return new SimpleDateFormat("h:mm a", Locale.getDefault()).format(c.getTime());
    }
}
