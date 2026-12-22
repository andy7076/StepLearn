package cn.step.learn;

import java.util.HashSet;
import java.util.Set;

/** Main thread, in-memory only. A completed visit belongs to a package, not a screen. */
final class Visits {
    static final Visits current = new Visits();
    static final int DEFAULT_MINUTES = 30;

    static int minutes(int saved) {
        // Previous versions used -1 for every switch and 0 for a single visit.
        return saved==5 || saved==15 || saved==30 || saved==60 ? saved : DEFAULT_MINUTES;
    }
    private final Set<String> passed = new HashSet<>();
    private String shortcut;
    private long shortcutExpiry;

    void keep(Set<String> selected) {
        passed.retainAll(selected);
        if (shortcut != null && !selected.contains(shortcut)) shortcut = null;
    }

    void clear() {
        passed.clear();
        shortcut = null;
    }

    void closed(String pkg) {
        passed.remove(pkg);
        if (pkg.equals(shortcut)) shortcut = null;
    }

    void pass(String pkg) { passed.add(pkg); }

    // A timer exempts a new launch. It never ends the current visit and it
    // doesn't slide forward when a user comes back from another application.
    boolean resume(String pkg,boolean newLaunch,long now,long expiry) {
        if (consume(pkg,now) || now < expiry) passed.add(pkg);
        else if (newLaunch) passed.remove(pkg);
        return passed.contains(pkg);
    }

    // A successful shortcut quiz opens one specific application. Its first
    // launch signal must not trigger a second quiz in the overlay.
    void handoff(String pkg, long now) {
        shortcut = pkg;
        shortcutExpiry = now + 8_000;
    }

    boolean consume(String pkg,long now) {
        if (!pkg.equals(shortcut)) return false;
        shortcut = null;
        return now < shortcutExpiry;
    }
}
