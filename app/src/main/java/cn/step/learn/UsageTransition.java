package cn.step.learn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;

/** Worker-confined reducer. Unselected packages are immediately collapsed into "away". */
final class UsageTransition {
    static final class Result {
        final String target;
        final boolean reentered;
        Result(String target, boolean reentered) {
            this.target = target;
            this.reentered = reentered;
        }
    }

    private static final class Signal {
        final long time;
        final boolean resumed;
        final String target;
        final int activity;
        Signal(long time, boolean resumed, String target, int activity) {
            this.time = time;
            this.resumed = resumed;
            this.target = target;
            this.activity = activity;
        }
    }

    private final Set<String> targets;
    private final ArrayList<Signal> batch = new ArrayList<>();
    private long last = -1, pausedAt = -1;
    private int consumedAtLast, activity;
    private String active;

    UsageTransition(Set<String> targets) { this.targets = targets; }

    void event(long time, boolean resumed, String pkg, String component) {
        if (time < last || pkg == null) return;
        String target = targets.contains(pkg) ? pkg : null;
        if (!resumed && target == null) return;
        // Only need to distinguish a late pause of the previous screen within a selected app.
        int screen = target == null || component == null ? 0 : component.hashCode();
        batch.add(new Signal(time, resumed, target, screen));
    }

    Result finish(long now) {
        String before = active;
        boolean left = false;
        batch.sort(Comparator.comparingLong(s -> s.time));
        // Stable order within equal timestamps. A later query may append events at the same ms.
        int skip = consumedAtLast;
        for (Signal s : batch) {
            if (s.time == last && skip > 0) { skip--; continue; }
            if (s.time > last) {
                last = s.time;
                consumedAtLast = skip = 0;
            }
            consumedAtLast++;
            if (s.resumed) {
                if (before != null && !before.equals(s.target)) left = true;
                active = s.target;
                activity = s.activity;
                pausedAt = -1;
            } else if (s.target.equals(active)
                    && (activity == 0 || s.activity == 0 || s.activity == activity)) {
                pausedAt = s.time;
            }
        }
        batch.clear();
        // Only keep an existing session across a brief same-app pause. Never create a new
        // overlay for a screen that was already paused by the time of the first observation.
        if (pausedAt >= 0 && (left || !active.equals(before) || now - pausedAt >= 350)) {
            active = null;
            activity = 0;
            pausedAt = -1;
        }
        return new Result(active, left && before.equals(active));
    }
}
