package cn.step.learn;

/** System consent and a connected service are different states. */
enum GuardState {
    OFF("未开启","去开启"), WAITING("正在确认","检查中"), INTERRUPTED("守护已中断","恢复守护"),
    DETACHED("守护已断开","已授权 · 未连接"), BACKUP("备用守护中","已授权 · 未连接"), UNKNOWN("连接未确认","查看状态"), PAUSED("已暂停","恢复守护"), EMPTY("待选应用","已开启"),
    CHECKING("检测中","已授权 · 未连接"), LIMITED("待排查","已授权 · 未连接"),
    ACTIVE("守护中","已开启");

    final String label, action;
    GuardState(String label, String action) { this.label = label; this.action = action; }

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

        GuardState display(GuardState raw,long now,boolean backup) {
            if (raw!=WAITING) { since=-1; return raw; }
            if (since<0) since=now;
            if (backup) return BACKUP;
            return remaining(now)>0 ? WAITING : DETACHED;
        }
        long remaining(long now) { return Math.max(0, since + WAIT_MS - now); }
    }

    static boolean useBackup(boolean connected,Boolean authorized,boolean enabled,
                             boolean selected,boolean optIn,boolean ready) {
        return !connected && Boolean.TRUE.equals(authorized) && enabled && selected && optIn && ready;
    }
    static boolean hideTask(boolean protect,boolean enabled,boolean selected,
                            boolean connected,Boolean authorized) {
        return protect && enabled && selected && (connected || Boolean.TRUE.equals(authorized));
    }

    static boolean validPass(int recordedBoot, int currentBoot, int minutes, long now, long expires) {
        return currentBoot >= 0 && currentBoot == recordedBoot && minutes > 0
                && expires > now && expires - now <= minutes * 60_000L;
    }
}
