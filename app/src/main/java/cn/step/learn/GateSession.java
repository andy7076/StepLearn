package cn.step.learn;

import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Main-thread session shared by the two mutually exclusive foreground detectors. */
final class GateSession {
    private final Context context;
    private final int windowType;
    private final Runnable goHome, failed;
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

    GateSession(Context context, int windowType, Runnable goHome, Runnable failed) {
        this.context = context;
        this.windowType = windowType;
        this.goHome = goHome;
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
        if (pkg.equals(active)) return;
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
        // Handle Back only in this window. Do not forward it to the guarded app.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                windowType, WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.OPAQUE);
        try {
            // Let the video pause while we inflate the lesson and load the deck.
            // The backup service needs its overlay to be visible before launch.
            boolean pause = Store.pauseVideoEnabled(context) && Store.pauseVideo(context,pkg);
            if (pause && windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                video = new VideoLessonActivity.Hold(context,() -> quit(token));
            gate = new GateView(context, pkg, () -> pass(token), () -> quit(token));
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
            if (pause && video == null)
                video = new VideoLessonActivity.Hold(context,() -> quit(token));
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                 | SecurityException ex) {
            Log.w("GateSession", "Overlay unavailable", ex);
            leave();
            failed.run();
        }
    }

    private void pass(int token) {
        if (generation != token || gate == null) return;
        remember();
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
        if (generation != token || gate == null) return;
        // Do not give a pass to a user who chose to leave the application.
        try {
            goHome.run();
        } catch (ActivityNotFoundException | IllegalStateException | SecurityException ex) {
            Log.w("GateSession", "Could not return home", ex);
            return;
        }
        // Never uncover the app on a timer. Wait for the actual foreground change.
    }

    void leave() {
        starting = null;
        active = null;
        hide();
    }

    private void hide() {
        if (video != null) video.close();
        video = null;
        if (gate == null) return;
        GateView old = gate;
        gate = null;
        generation++;
        if (backdrop != null) backdrop.remove();
        backdrop = null;
        old.dispose(active == null);
        if (old.getParent() != null) windows.removeViewImmediate(old);
    }
}
