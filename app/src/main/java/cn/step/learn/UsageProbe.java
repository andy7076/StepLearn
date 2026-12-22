package cn.step.learn;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/** Optional foreground-service fallback. Start, stop and callbacks run on the main thread. */
final class UsageProbe {
    private static final int POLL_MS = 450;
    private final Context context;
    private final Set<String> targets;
    private final BiConsumer<String, Boolean> foreground;
    private final Runnable failed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PowerManager power;
    private final KeyguardManager keyguard;
    private final UsageStatsManager usage;
    private final AppOpsManager ops;
    private boolean registered;
    private String shown;
    private Poller poller;
    private long offAt;
    private final Runnable onHealth;
    private GuardState health = GuardState.CHECKING;
    private long lastRestart;
    GuardState health() { return health; }

    private void report(GuardState next) {
        if (health == next) return;
        health = next;
        onHealth.run();
    }

    // Some devices finish unlocking well after USER_PRESENT. Reconcile on
    // each service check as well as on broadcasts, without polling when locked.
    void ensureRunning() {
        if (!registered || !unlocked()) return;
        long now = SystemClock.elapsedRealtime();
        if (poller != null && now - poller.heartbeat > 6000) {
            report(GuardState.LIMITED);
            if (lastRestart != 0 && now - lastRestart < 30000) return;
            lastRestart = now;
            poller.thread.quit();
            poller = null;
        }
        resume();
    }

    UsageProbe(Context ctx, Set<String> targets, BiConsumer<String, Boolean> foreground, Runnable failed, Runnable onHealth) {
        this.onHealth = onHealth;
        context = ctx.getApplicationContext();
        this.targets = new HashSet<>(targets);
        this.foreground = foreground;
        this.failed = failed;
        power = context.getSystemService(PowerManager.class);
        keyguard = context.getSystemService(KeyguardManager.class);
        usage = context.getSystemService(UsageStatsManager.class);
        ops = context.getSystemService(AppOpsManager.class);
    }

    private boolean unlocked() {
        return power != null && keyguard != null && power.isInteractive() && !keyguard.isKeyguardLocked();
    }

    private final Runnable wake = this::resume;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            main.removeCallbacks(wake);
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                suspend();
            } else {
                resume();
                // Some devices deliver USER_PRESENT just before the lock screen disappears.
                if (registered && poller == null) main.postDelayed(wake, 400);
            }
        }
    };

    void start() {
        if (registered || targets.isEmpty()) return;
        if (power == null || keyguard == null || usage == null || ops == null) {
            failed.run();
            return;
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                context.registerReceiver(screen, filter);
            }
            registered = true;
            resume();
        } catch (RuntimeException unavailable) {
            stop();
            failed.run();
        }
    }

    void stop() {
        if (registered) {
            registered = false;
            context.unregisterReceiver(screen);
        }
        main.removeCallbacks(wake);
        suspend();
    }

    private void suspend() {
        offAt = System.currentTimeMillis();
        if (poller != null) {
            poller.thread.quit();
            poller = null;
        }
        publish(null,false);
        if (registered) report(GuardState.CHECKING);
    }

    // A confirmed Home transition can precede, or replace, the launcher's
    // usage signal. Forget the previous target, including any in-flight poll,
    // but retain a rapid re-entry that occurred since the button was pressed.
    void returnedHome(long since) {
        if (!registered) return;
        if (poller != null) poller.thread.quit();
        poller = null;
        shown = null;
        offAt = since;
        resume();
    }

    private void resume() {
        if (!registered || poller != null || !unlocked()) return;
        poller = new Poller(offAt);
        poller.worker.post(poller);
    }

    private void publish(String pkg, boolean launch) {
        if (Objects.equals(pkg, shown)) return;
        shown = pkg;
        foreground.accept(pkg,launch);
    }

    // A new poller on each unlock makes stale results harmless, even if a Binder call was in flight.
    private final class Poller implements Runnable {
        final HandlerThread thread = new HandlerThread("StepLearnUsage", Process.THREAD_PRIORITY_BACKGROUND);
        final Handler worker;
        final long since;
        UsageTransition state = new UsageTransition(targets);
        long lastQuery;
        final long started = SystemClock.elapsedRealtime();
        long heartbeat = started;
        boolean observed;

        Poller(long since) {
            this.since = since;
            thread.start();
            worker = new Handler(thread.getLooper());
        }

        @Override public void run() {
            try {
                UsageTransition.Result result = query();
                main.post(() -> completed(result));
            } catch (RuntimeException unavailable) {
                main.post(() -> completed(null));
            }
        }

        private UsageTransition.Result query() {
            if (ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), context.getPackageName()) != AppOpsManager.MODE_ALLOWED
                    || !Settings.canDrawOverlays(context)) return null;
            long now = System.currentTimeMillis();
            if (now < lastQuery) {
                state = new UsageTransition(targets);
                lastQuery = 0;
            }
            // Overlap recent windows to include events delivered late. Do not inspect older history.
            long from = now - 8_000;
            if (since <= now) from = Math.max(from, since);
            lastQuery = now;
            // Some OEMs return an empty filtered stream despite granting access.
            // Use the same short, overlapping time window with the legacy API.
            UsageEvents events = null;
            if (Build.VERSION.SDK_INT >= 35) {
                try {
                    events = usage.queryEvents(new UsageEventsQuery.Builder(from, now + 1)
                            .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED)
                            .build());
                } catch (RuntimeException unsupported) { /* use the unfiltered overload */ }
            }
            if (events == null || !events.hasNextEvent()) events = usage.queryEvents(from,now+1);
            if (events == null) return null;
            UsageEvents.Event e = new UsageEvents.Event();
            while (events.getNextEvent(e)) {
                int type = e.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED || type == UsageEvents.Event.ACTIVITY_PAUSED) {
                    if (context.getPackageName().equals(e.getPackageName())
                            && VideoLessonActivity.class.getName().equals(e.getClassName())) {
                        state.videoLesson(e.getTimeStamp(),type == UsageEvents.Event.ACTIVITY_RESUMED);
                        continue;
                    }
                    state.event(e.getTimeStamp(), type == UsageEvents.Event.ACTIVITY_RESUMED,
                            e.getPackageName(), e.getClassName());
                }
            }
            return state.finish(now);
        }

        private void completed(UsageTransition.Result result) {
            if (poller != this) return;
            if (!unlocked()) {
                suspend();
            } else if (result == null) {
                stop();
                failed.run();
            } else {
                heartbeat = SystemClock.elapsedRealtime();
                if (result.lastResume >= 0) observed = true;
                report(observed ? GuardState.BACKUP :
                        heartbeat-started > 4500 ? GuardState.LIMITED : GuardState.CHECKING);
                if (result.reentered) publish(null,false);
                if (poller == this) publish(result.target,result.launched);
                if (poller == this) worker.postDelayed(this, POLL_MS);
            }
        }
    }
}
