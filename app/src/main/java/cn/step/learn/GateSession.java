package cn.step.learn;

import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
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
    private int generation;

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

    void foreground(String pkg) {
        if (pkg == null || targets.isEmpty() || !power.isInteractive() || keyguard.isKeyguardLocked()) {
            leave();
            return;
        }
        // Repeated events (or polls) and in-app navigation never restart a lesson.
        if (pkg.equals(active)) return;
        leave();
        if (!targets.contains(pkg) || !Store.allowed(context, pkg)) return;
        active = pkg;
        if (until.getOrDefault(pkg, 0L) > SystemClock.elapsedRealtime()) return;
        until.remove(pkg);
        show(pkg);
    }

    private void show(String pkg) {
        int token = ++generation;
        // The underlying app keeps focus so Home and system navigation stay available.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                windowType, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
        try {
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
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                 | SecurityException ex) {
            Log.w("GateSession", "Overlay unavailable", ex);
            leave();
            failed.run();
        }
    }

    private void pass(int token) {
        if (generation != token || gate == null) return;
        if (minutes > 0) {
            long expiry = SystemClock.elapsedRealtime() + minutes * 60_000L;
            until.put(active, expiry);
            Store.rememberPass(context, active, expiry);
        }
        hide();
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
        // Android may silently reject a fallback service's Home intent. Only
        // the foreground detector can confirm that the user actually left.
        if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                && generation == token && gate != null) {
            gate.postDelayed(() -> {
                if (generation == token && gate != null) leave();
            }, 500);
        }
    }

    void leave() {
        active = null;
        hide();
    }

    private void hide() {
        if (gate == null) return;
        GateView old = gate;
        gate = null;
        generation++;
        if (backdrop != null) backdrop.remove();
        backdrop = null;
        old.dispose();
        if (old.getParent() != null) windows.removeViewImmediate(old);
    }
}
