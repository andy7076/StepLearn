package cn.step.learn;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/** Opt-in, local app gate. No node queries, screenshots, input monitoring or activity history. */
public final class GateService extends AccessibilityService {
    private static volatile GateService live;
    private static final Set<Runnable> listeners = new HashSet<>();
    private GateSession session;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (session != null) session.leave();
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
            if (service.session != null) service.session.reload();
            GuardStatusService.sync(service);
            changed();
        }
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        if (live != this) registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        if (session != null) session.close();
        Store.noteConnection(this);
        live = this;
        // Stop the fallback detector and remove its overlay before restoring any passes.
        GuardStatusService.sync(this);
        session = new GateSession(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                () -> {
                    if (!performGlobalAction(GLOBAL_ACTION_HOME))
                        throw new IllegalStateException("Home action rejected");
                }, () -> {}, null);
        changed();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (live != this || session == null
                || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        if (Build.VERSION.SDK_INT >= 33 && event.getDisplayId() > Display.DEFAULT_DISPLAY) return;
        String pkg = event.getPackageName().toString();
        // Some launchers only send a pane change or a non-fullscreen window.
        if (session.returningHome(pkg)) { session.leave(); return; }
        // Pane transitions can originate in background views, including the lesson UI.
        if (event.getContentChangeTypes() != 0) return;
        // The lesson's own background is not a switch away from the video.
        if (getPackageName().equals(pkg)
                && VideoLessonActivity.class.getName().equals(event.getClassName())) return;
        // A newly drawn overlay, keyboard or floating widget can also emit a window
        // event. Only an actual switch away from the selected app ends the session.
        if (!event.isFullScreen()) {
            String type = String.valueOf(event.getClassName());
            if ("android.widget.FrameLayout".equals(type) || "android.window.SplashScreenView".equals(type)) {
                session.preview(pkg);
                return;
            }
            if (getPackageName().equals(pkg) || "com.android.systemui".equals(pkg)
                    || "android.view.View".equals(type) || type.startsWith("android.widget.")
                    || type.startsWith("android.inputmethodservice.")) return;
        }
        session.foreground(pkg);
    }

    private void disconnect() {
        if (live != this) return;
        live = null;
        if (session != null) session.close();
        session = null;
        unregisterReceiver(screenOff);
        GuardStatusService.sync(this);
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
