package cn.step.learn;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Opt-in, local app gate. No node queries, screenshots, input monitoring or activity history. */
public final class GateService extends AccessibilityService {
    private static volatile GateService live;
    private static final Set<Runnable> listeners = new HashSet<>();
    private final Map<String, Long> until = new HashMap<>();
    private Set<String> targets = Collections.emptySet();
    private int minutes;
    private WindowManager windows;
    private KeyguardManager keyguard;
    private PowerManager power;

    // Non-null only while a selected app is in front. A null gate then means admitted.
    private String active;
    private GateView gate;
    private int generation;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            leave();
        }
    };

    public static boolean connected() {
        return live != null;
    }

    // Registration, service callbacks and all view updates run on the main thread.
    static void listen(Runnable listener) { listeners.add(listener); }
    static void unlisten(Runnable listener) { listeners.remove(listener); }
    static void changed() {
        for (Runnable callback : new HashSet<>(listeners)) callback.run();
    }

    static Boolean authorized(Context c) {
        if (connected()) return true;
        ComponentName component = new ComponentName(c, GateService.class);
        try {
            String names = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (names != null) for (String name : names.split(":"))
                if (component.equals(ComponentName.unflattenFromString(name))) return true;
            return false;
        } catch (SecurityException unavailable) { return null; }
    }

    /** Called by the settings UI on the main thread. */
    public static void refresh() {
        GateService service = live;
        if (service != null) {
            service.reload();
            GuardStatusService.sync(service);
            changed();
        }
    }

    private void reload() {
        targets = Store.enabled(this) ? new HashSet<>(Store.targets(this)) : Collections.emptySet();
        int duration = Store.minutes(this);
        if (duration != minutes) {
            until.clear();
            minutes = duration;
        }
        until.keySet().retainAll(targets);
        if (active != null && !targets.contains(active)) leave();
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        windows = getSystemService(WindowManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        power = getSystemService(PowerManager.class);
        if (live != this) registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        reload();
        Store.restorePasses(this,until,targets,minutes);
        Store.noteConnection(this);
        live = this;
        GuardStatusService.sync(this);
        changed();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (live != this || targets.isEmpty()
                || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        // Pane transitions can originate in background views, including the lesson UI.
        if (event.getContentChangeTypes() != 0) return;
        if (Build.VERSION.SDK_INT >= 33 && event.getDisplayId() > Display.DEFAULT_DISPLAY) return;
        if (keyguard.isKeyguardLocked() || !power.isInteractive()) {
            leave();
            return;
        }

        String pkg = event.getPackageName().toString();
        // A newly drawn overlay, keyboard or floating widget can also emit a window
        // event. Only an actual switch away from the selected app ends the session.
        if (!event.isFullScreen()) {
            String type = String.valueOf(event.getClassName());
            if (getPackageName().equals(pkg) || type.startsWith("android.widget.")
                    || type.startsWith("android.inputmethodservice.")) return;
        }
        if (pkg.equals(active)) return; // Same-app navigation never starts a second lesson.
        leave();
        if (!targets.contains(pkg) || !Store.allowed(this, pkg)) return;
        active = pkg;
        if (until.getOrDefault(pkg, 0L) > SystemClock.elapsedRealtime()) return;
        until.remove(pkg);
        show(pkg);
    }

    private void show(String pkg) {
        int token = ++generation;
        // Keep input focus on the actual app. Otherwise Home/Recents may never acquire
        // focus, and we would miss the window event needed to remove the overlay.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
        try {
            gate = new GateView(this, pkg, () -> pass(token), () -> quit(token));
            gate.setClickable(true);
            windows.addView(gate, params);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                 | SecurityException ex) {
            // The system can revoke the service's window token during a transition.
            Log.w("GateService", "Overlay unavailable", ex);
            leave();
        }
    }

    private void pass(int token) {
        if (generation != token || gate == null) return;
        if (minutes > 0) {
            long expiry = SystemClock.elapsedRealtime() + minutes * 60_000L;
            until.put(active, expiry);
            Store.rememberPass(this,active,expiry);
        }
        hide();
    }

    private void quit(int token) {
        if (generation != token || gate == null) return;
        // Leave the lesson in place until Home receives focus. Never grant a pass on exit.
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            gate.postDelayed(() -> {
                if (generation == token && gate != null) leave();
            }, 500);
        }
    }

    private void leave() {
        active = null;
        hide();
    }

    private void hide() {
        if (gate == null) return;
        GateView old = gate;
        gate = null;
        generation++;
        old.dispose();
        if (old.getParent() != null) windows.removeViewImmediate(old);
    }

    private void disconnect() {
        if (live != this) return;
        live = null;
        GuardStatusService.sync(this);
        leave();
        until.clear();
        unregisterReceiver(screenOff);
        changed();
    }

    @Override public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    @Override public void onInterrupt() {
        // A request to stop spoken feedback is not a change of foreground app.
    }
}
