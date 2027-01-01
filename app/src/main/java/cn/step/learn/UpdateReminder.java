package cn.step.learn;

/** Main-thread launch state. Keep a result until the home window can present it. */
final class UpdateReminder {
    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private boolean started, cancelled;
    private UpdateRelease pending;

    boolean begin() {
        if (started || cancelled) return false;
        started=true;
        return true;
    }

    void receive(UpdateRelease found, long installed, long lastCode, long lastShown, long now) {
        if (!started || cancelled || found.code<=installed) return;
        // A newer version can be shown immediately. A clock rollback must not silence it indefinitely.
        if (found.code<=lastCode && now>=lastShown && now-lastShown<DAY_MS) return;
        pending=found;
    }

    UpdateRelease take() {
        UpdateRelease result=pending;
        pending=null;
        return result;
    }

    void cancel() {
        cancelled=true;
        pending=null;
    }
}
