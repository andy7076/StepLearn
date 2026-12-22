package cn.step.learn;

/** System consent and a connected service are different states. */
enum GuardState {
    OFF("未开启","去开启"), WAITING("等待连接","连接中"), INTERRUPTED("守护已中断","恢复守护"),
    DETACHED("服务未连接","检查连接"), UNKNOWN("连接未确认","查看状态"), PAUSED("已暂停","恢复守护"), EMPTY("待选应用","已开启"),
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

    static boolean validPass(int recordedBoot, int currentBoot, int minutes, long now, long expires) {
        return currentBoot >= 0 && currentBoot == recordedBoot && minutes > 0
                && expires > now && expires - now <= minutes * 60_000L;
    }
}
