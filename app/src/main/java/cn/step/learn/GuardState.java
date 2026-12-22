package cn.step.learn;

/** System consent and a connected service are different states. */
enum GuardState {
    OFF, WAITING, INTERRUPTED, DETACHED, BACKUP, UNKNOWN, PAUSED, EMPTY,
    CHECKING, MONITORING, LIMITED, ACTIVE;
    static GuardState resolve(boolean connected, Boolean authorized, boolean used,
                              boolean paused, boolean hasTargets) {
        if (paused) return PAUSED;
        if (connected) return hasTargets ? ACTIVE : EMPTY;
        if (authorized == null) return UNKNOWN;
        if (authorized) return WAITING;
        return used ? INTERRUPTED : OFF;
    }

    static final class Connection {
        private static final long WAIT_MS = 2000;
        private long since = -1;

        GuardState display(GuardState raw,long now,GuardState fallback) {
            if (fallback!=null && raw!=ACTIVE && raw!=PAUSED && raw!=EMPTY) {
                since=-1;
                return fallback;
            }
            if (raw!=WAITING) { since=-1; return raw; }
            if (since<0) since=now;
            return remaining(now)>0 ? WAITING : DETACHED;
        }
        long remaining(long now) { return Math.max(0, since + WAIT_MS - now); }
    }

    static boolean useBackup(boolean connected,Boolean authorized,boolean enabled,
                             boolean selected,boolean optIn,boolean ready,boolean independent) {
        return !connected && (independent || Boolean.TRUE.equals(authorized)) && enabled && selected && optIn && ready;
    }
    static boolean hideTask(boolean protect,boolean enabled,boolean selected,
                            boolean connected,Boolean authorized,boolean backupRunning) {
        return protect && enabled && selected && (connected || Boolean.TRUE.equals(authorized) || backupRunning);
    }

    static boolean validPass(int recordedBoot, int currentBoot, int minutes, long now, long expires) {
        return currentBoot >= 0 && currentBoot == recordedBoot && minutes > 0
                && expires > now && expires - now <= minutes * 60_000L;
    }
}
