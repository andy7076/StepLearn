package cn.step.learn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;

/** Worker-confined reducer. Unselected packages are immediately collapsed into "away". */
final class UsageTransition {
    private static final int LOCAL_SCREEN = -2;
    static final class Result {
        final String target;
        final boolean reentered;
        final boolean launched;
        final long lastResume;
        Result(String target, boolean reentered, boolean launched, long lastResume) {
            this.launched = launched;
            this.lastResume = lastResume;
            this.target = target;
            this.reentered = reentered;
        }
    }

    private static final class Signal {
        final long time;
        final boolean resumed;
        final String target;
        final int activity;
        final boolean videoLesson, launch;
        Signal(long time, boolean resumed, String target, int activity, boolean videoLesson, boolean launch) {
            this.launch = launch;
            this.time = time;
            this.resumed = resumed;
            this.target = target;
            this.activity = activity;
            this.videoLesson = videoLesson;
        }
    }

    private final Set<String> targets;
    private final ArrayList<Signal> batch = new ArrayList<>();
    private long last = -1, pausedAt = -1, lastResume = -1;
    private int consumedAtLast, activity;
    private String active;

    UsageTransition(Set<String> targets) { this.targets = targets; }

    // Our settings page ends a visit but cannot prove that other apps are observable.
    void local(long time, boolean resumed, String component) {
        if (component != null && (component.equals("cn.step.learn.VideoLessonActivity")
                || component.equals(".VideoLessonActivity") || component.equals("VideoLessonActivity"))) {
            videoLesson(time,resumed);
        } else if (resumed && time >= last) {
            batch.add(new Signal(time,true,null,LOCAL_SCREEN,false,false));
        }
    }

    void event(long time, boolean resumed, String pkg, String component) {
        if (time < last || pkg == null) return;
        String target = targets.contains(pkg) ? pkg : null;
        if (!resumed && target == null) return;
        // Only need to distinguish a late pause of the previous screen within a selected app.
        int screen = target == null || component == null ? 0 : component.hashCode();
        // A dedicated splash Activity is evidence of a launch. MainActivity
        // alone is ambiguous: returning from a floating window can resume it.
        boolean launch = target != null && resumed && component != null &&
                (component.endsWith("SplashActivity") || component.endsWith("SplashScreenActivity")
                || component.endsWith("WelcomeActivity"));
        batch.add(new Signal(time, resumed, target, screen,false,launch));
    }

    void videoLesson(long time, boolean resumed) {
        if (time >= last) batch.add(new Signal(time,resumed,null,-1,true,false));
    }

    Result finish(long now) {
        String before = active;
        boolean left = false, launched = false;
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
            // Our own full-screen lesson temporarily stands in for the active
            // video. It cannot create a visit or restore a departed one.
            if (s.videoLesson) {
                if (active != null && s.resumed) {
                    pausedAt = -1;
                    activity = s.activity;
                } else if (active != null && activity == s.activity) {
                    pausedAt = s.time;
                }
                continue;
            }
            if (s.resumed) {
                if (s.target != null || s.activity != LOCAL_SCREEN) lastResume = s.time;
                if (s.target == null || !s.target.equals(active)) launched = s.launch;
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
        return new Result(active, left && before.equals(active), launched && active != null, lastResume);
    }
}
