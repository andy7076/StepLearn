package cn.step.learn;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

/** Main-thread session shared by the two mutually exclusive foreground detectors. */
final class GateSession {
    private final Context context;
    private final int windowType;
    private final Runnable globalHome, failed;
    private final LongConsumer homeConfirmed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WindowManager windows;
    private final KeyguardManager keyguard;
    private final PowerManager power;
    private final Map<String, Long> until = new HashMap<>();
    private Set<String> targets;
    private int minutes;

    // An active package without a gate has already passed for this visit.
    private String active;
    private GateView gate;
    private GateBackdrop backdrop;
    private VideoLessonActivity.Hold video;
    private boolean overlay, returning;
    private long returnTime;
    private int generation;
    private final Visits visits = Visits.current;
    private String starting;
    private long startingAt;
    private final BroadcastReceiver stopped = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
            if (pkg == null || !targets.contains(pkg)) return;
            visits.closed(pkg);
            if (pkg.equals(active) && gate == null) leave();
        }
    };

    GateSession(Context context, int windowType, Runnable globalHome, Runnable failed, LongConsumer homeConfirmed) {
        this.context = context;
        this.windowType = windowType;
        this.globalHome = globalHome;
        this.homeConfirmed = homeConfirmed;
        this.failed = failed;
        windows = context.getSystemService(WindowManager.class);
        keyguard = context.getSystemService(KeyguardManager.class);
        power = context.getSystemService(PowerManager.class);
        reload();
        Store.restorePasses(context, until, targets, minutes);
        IntentFilter stop = new IntentFilter(Intent.ACTION_PACKAGE_RESTARTED);
        stop.addAction(Intent.ACTION_PACKAGE_REMOVED);
        stop.addDataScheme("package");
        context.registerReceiver(stopped,stop);
    }

    void reload() {
        targets = Store.enabled(context) ? Store.targets(context) : Collections.emptySet();
        int duration = Store.minutes(context);
        if (duration != minutes) {
            until.clear();
            minutes = duration;
        }
        until.keySet().retainAll(targets);
        if (active != null && !targets.contains(active)) leave();
    }

    void close() {
        context.unregisterReceiver(stopped);
        leave();
    }

    // The launch preview can precede an Activity event. A floating view on
    // its own is never sufficient to close or dismiss a lesson.
    void preview(String pkg) {
        if (minutes == Visits.SESSION && targets.contains(pkg) && !pkg.equals(active)) {
            starting = pkg;
            startingAt = SystemClock.elapsedRealtime();
        }
    }

    void foreground(String pkg) {
        if (pkg == null || targets.isEmpty() || !power.isInteractive() || keyguard.isKeyguardLocked()) {
            leave();
            return;
        }
        // Repeated events (or polls) and in-app navigation never restart a lesson.
        if (pkg.equals(active)) {
            if (gate == null) return;
            // The target can come back via Recents before the lesson's onStop.
            // It has not passed. Never treat that transition as an exemption.
            if (overlay || video == null || !video.paused()) return;
        }
        boolean launch = pkg.equals(starting) && SystemClock.elapsedRealtime()-startingAt < 2500;
        leave();
        if (!targets.contains(pkg) || !Store.allowed(context, pkg)) return;
        active = pkg;
        long now = SystemClock.elapsedRealtime();
        if (visits.consume(pkg,now)) {
            remember();
            return;
        }
        if (visits.resume(pkg,minutes,launch)) return;
        if (until.getOrDefault(pkg, 0L) > now) return;
        until.remove(pkg);
        show(pkg);
    }

    boolean showingLesson(Runnable drawn) {
        GateView current = gate;
        if (current == null) return false;
        // WindowManager.addView returns before the first layout. A pending
        // attachment is not an exemption. Confirm visible layout separately.
        current.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(android.view.View v,int l,int t,int r,int b,
                                                 int oldL,int oldT,int oldR,int oldB) {
                if (gate == current && v.isShown() && r > l && b > t) {
                    v.removeOnLayoutChangeListener(this);
                    drawn.run();
                }
            }
        });
        return true;
    }

    private void show(String pkg) {
        int token = ++generation;
        video = new VideoLessonActivity.Hold(() -> quit(token), () -> stopped(token), screen -> {
            if (token != generation || gate == null) { screen.finish(); return; }
            if (overlay) screen.behindOverlay();
            else screen.setContentView(gate);
        });
        boolean backup = windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        // The primary path draws one window. Start pausing before inflating the
        // deck, and only attach an overlay if Android denies or stalls the start.
        boolean requested = !backup && video.start(context);
        gate = new GateView(context, pkg, () -> pass(token), () -> quit(token));
        if (requested) {
            main.postDelayed(() -> {
                if (generation == token && gate != null && gate.getParent() == null) showOverlay();
            }, 100);
        } else {
            showOverlay();
            if (backup && video != null) video.start(context);
        }
    }

    private void showOverlay() {
        overlay = true;
        // Handle Back only in this window. Do not forward it to the guarded app.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                windowType, WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.OPAQUE);
        try {
            gate.setClickable(true);
            if (windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    && Build.VERSION.SDK_INT >= 30) {
                // This window sits below System UI. Paint behind the bars in
                // the lesson itself and let its insets protect the controls.
                params.setFitInsetsTypes(0);
                params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                gate.drawBehindBars();
            } else {
                backdrop = new GateBackdrop(gate,windowType);
            }
            windows.addView(gate, params);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                 | SecurityException ex) {
            Log.w("GateSession", "Overlay unavailable", ex);
            leave();
            failed.run();
        }
    }

    private void pass(int token) {
        if (generation != token || gate == null || returning) return;
        remember();
        // active stays set until a real app switch. Unlike a pinned shortcut,
        // Continue must not exempt another visit if a detector coalesces events.
        if (video != null) video.resumeTarget(active);
        hide();
    }

    private void remember() {
        if (minutes == Visits.SESSION) {
            visits.pass(active);
        } else if (minutes > 0) {
            long expiry = SystemClock.elapsedRealtime() + minutes * 60_000L;
            until.put(active, expiry);
            Store.rememberPass(context, active, expiry);
        }
    }

    private void quit(int token) {
        if (generation != token || gate == null || returning) return;
        returning = true;
        returnTime = System.currentTimeMillis();
        // A visible Activity can open Home even when the OEM blocks service
        // launches. Some devices silently ignore one of the two Home routes.
        if (video != null && video.home()) {
            main.postDelayed(() -> {
                if (returning && token == generation) otherHome();
            }, 550);
        } else {
            otherHome();
            if (globalHome != null) main.postDelayed(() -> {
                if (returning && token == generation) launchHome();
            },550);
        }
        // Never remove the gate on a timeout. Keep a visible way to retry.
        main.postDelayed(() -> {
            if (returning && token == generation && gate != null) {
                returning = false;
                gate.exitFailed();
            }
        }, 1600);
    }

    private void otherHome() {
        if (globalHome != null) {
            try { globalHome.run(); return; }
            catch (RuntimeException rejected) { Log.w("GateSession","Home action unavailable",rejected); }
        }
        launchHome();
    }

    private void launchHome() {
        try {
            context.startActivity(VideoLessonActivity.homeIntent());
        } catch (RuntimeException ex) {
            Log.w("GateSession", "Could not return home", ex);
        }
    }

    // ColorOS can omit or coalesce the launcher event. The foreground
    // lesson's own stop is an independent confirmation, never a pass.
    private void stopped(int token) {
        if (generation != token || gate == null) return;
        if (returning) {
            long since = returnTime;
            leave();
            if (homeConfirmed != null) homeConfirmed.accept(since);
        } else if (!overlay) leave();
    }

    boolean returningHome(String pkg) {
        if (!returning) return false;
        android.content.pm.ResolveInfo home = context.getPackageManager().resolveActivity(
                VideoLessonActivity.homeIntent(),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return home != null && home.activityInfo != null && pkg.equals(home.activityInfo.packageName);
    }

    void leave() {
        starting = null;
        active = null;
        hide();
    }

    private void hide() {
        returning = false;
        main.removeCallbacksAndMessages(null);
        if (video != null) video.close();
        video = null;
        if (gate == null) return;
        GateView old = gate;
        gate = null;
        generation++;
        if (backdrop != null) backdrop.remove();
        backdrop = null;
        old.dispose(active == null);
        if (overlay && old.getParent() != null) windows.removeViewImmediate(old);
        overlay = false;
    }
}
