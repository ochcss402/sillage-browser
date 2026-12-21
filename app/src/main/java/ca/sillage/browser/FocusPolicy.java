package ca.sillage.browser;

/** Device-local accounting. Pure functions are testable without an Android SDK. */
public final class FocusPolicy {
    public static final long MINUTE = 60_000L;
    public static final long BREAK = 2 * MINUTE;
    private FocusPolicy() {}
    public static long remaining(long budget, long used) {
        return Math.max(0L, budget - Math.max(0L, used));
    }
    public static long permittedDuration(long session, long budget, long used) {
        return Math.max(0L, Math.min(session, remaining(budget, used)));
    }
    public static long addUsage(long used, long elapsedForeground, long budget) {
        return Math.min(budget, Math.max(0L, used) + Math.max(0L, elapsedForeground));
    }
    public static long reserveBreak(long now, long allottedSession) {
        return now + Math.max(0L, allottedSession) + BREAK;
    }
    public static long finishBreak(long now) { return now + BREAK; }
    public static boolean canStart(long now, long cooldownUntil, long budget, long used) {
        return now >= cooldownUntil && remaining(budget, used) > 0L;
    }
    public static String clock(long millis) {
        long s = Math.max(0L, (millis + 999L) / 1000L);
        return String.format(java.util.Locale.ROOT, "%d:%02d", s / 60L, s % 60L);
    }
}
