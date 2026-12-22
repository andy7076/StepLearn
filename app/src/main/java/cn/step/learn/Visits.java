package cn.step.learn;

/** Decisions for an explicit shortcut tap. No application lifecycle tracking. */
final class Visits {
    static final int DEFAULT_MINUTES = 30;
    enum Route { REJECT, STUDY, OPEN }

    private Visits() {}

    static int minutes(int saved) {
        // Previous versions used -1 and 0 for non-timed policies.
        return saved==5 || saved==15 || saved==30 || saved==60 ? saved : DEFAULT_MINUTES;
    }

    static long deadline(long now, int minutes) {
        return now + minutes * 60_000L;
    }

    static boolean validPass(int recordedBoot, int currentBoot, int minutes, long now, long expires) {
        return currentBoot >= 0 && currentBoot == recordedBoot && minutes > 0
                && expires > now && expires - now <= minutes * 60_000L;
    }

    static Route route(boolean selected, boolean enabled, boolean pinned, boolean exempt) {
        // A disabled or removed entry may still be on the user's home screen.
        // Only a known pinned shortcut may launch it without a selected target.
        if (!selected || !enabled) return pinned ? Route.OPEN : Route.REJECT;
        return exempt ? Route.OPEN : Route.STUDY;
    }
}
