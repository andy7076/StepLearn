package cn.step.learn;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.ViewTreeObserver;

import static android.view.WindowManager.LayoutParams.*;

/** Fill space left by the status bar or camera cutout outside the lesson window. */
final class GateBackdrop implements ViewTreeObserver.OnPreDrawListener {
    static final int BAR = 0xff577f73;
    private final View lesson;
    private final int lessonType;
    private final int[] location = new int[2];
    private View strip;
    private WindowManager manager;
    private int size, edge;
    private int lastWidth, lastHeight, lastRotation = -1, lastX, lastY;

    GateBackdrop(View lesson, int lessonType) {
        this.lesson = lesson;
        this.lessonType = lessonType;
        lesson.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public boolean onPreDraw() {
        Display display = lesson.getDisplay();
        if (display == null) return true;
        int rotation = display.getRotation();
        lesson.getLocationOnScreen(location);
        int width = lesson.getWidth(), height = lesson.getHeight();
        if (lastWidth == width && lastHeight == height && lastRotation == rotation
                && lastX == location[0] && lastY == location[1]) return true;
        lastWidth = width;
        lastHeight = height;
        lastRotation = rotation;
        lastX = location[0];
        lastY = location[1];
        try {
            position(display,width);
        } catch (WindowManager.InvalidDisplayException | IllegalArgumentException
                | IllegalStateException | SecurityException unavailable) {
            // Losing a display during rotation must not interrupt a lesson.
            Log.w("GateBackdrop","Display changed while positioning background",unavailable);
        }
        return true;
    }

    private void position(Display display, int width) {
        // On rotation the cutout can move to either side. Only cover a physical
        // cutout there, never the three-button navigation bar.
        int gap = Math.max(0,lastY), gravity = Gravity.TOP;
        if (gap == 0 && Build.VERSION.SDK_INT >= 28) {
            DisplayCutout cutout;
            int screenWidth;
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowMetrics metrics = lesson.getContext()
                        .getSystemService(WindowManager.class).getCurrentWindowMetrics();
                cutout = metrics.getWindowInsets().getDisplayCutout();
                screenWidth = metrics.getBounds().width();
            } else {
                WindowInsets insets = lesson.getRootWindowInsets();
                cutout = Build.VERSION.SDK_INT >= 29 ? display.getCutout()
                        : insets == null ? null : insets.getDisplayCutout();
                android.graphics.Point real = new android.graphics.Point();
                display.getRealSize(real);
                screenWidth = real.x;
            }
            if (cutout != null) {
                int left = Math.min(lastX,cutout.getSafeInsetLeft());
                int right = Math.min(screenWidth - lastX - width,cutout.getSafeInsetRight());
                gap = Math.max(0,Math.max(left,right));
                gravity = left > right ? Gravity.LEFT : Gravity.RIGHT;
            }
        }
        if (size != gap || edge != gravity) sync(gap,gravity,display);
    }

    private void sync(int gap, int gravity, Display display) {
        clear();
        edge = gravity;
        size = gap;
        if (gap == 0) return;
        Context context = lesson.getContext();
        // An application overlay sits below the system icons. Use this route if
        // already available. Never request a permission or start the usage probe here.
        if (lessonType == TYPE_ACCESSIBILITY_OVERLAY && Backup.overlay(context)) {
            try {
                Context visual = context;
                if (Build.VERSION.SDK_INT >= 30) {
                    visual = context.createDisplayContext(display)
                            .createWindowContext(TYPE_APPLICATION_OVERLAY,null);
                }
                if (add(visual,TYPE_APPLICATION_OVERLAY)) return;
            } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
                Log.w("GateBackdrop","Application overlay context unavailable",unavailable);
            }
        }
        add(context,lessonType);
    }

    private boolean add(Context context, int type) {
        WindowManager wm = context.getSystemService(WindowManager.class);
        // Accessibility windows sit above the status bar and must pass gestures through.
        // An ordinary overlay is *below* the status bar. Like the rest of the lesson,
        // it must be opaque and must not pass touches to the app underneath.
        int flags = FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN;
        if (type == TYPE_ACCESSIBILITY_OVERLAY) flags |= FLAG_NOT_TOUCHABLE;
        boolean top = edge == Gravity.TOP;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                top ? MATCH_PARENT : size,top ? size : MATCH_PARENT,type,flags,PixelFormat.OPAQUE);
        params.gravity = edge;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
            params.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        View background = new View(context);
        background.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Icon appearance still belongs to the foreground app. A mid-tone
        // background keeps both light and dark system icons legible.
        background.setBackgroundColor(top && type == TYPE_APPLICATION_OVERLAY ? BAR : Ui.BG);
        try {
            wm.addView(background,params);
            strip = background;
            manager = wm;
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                | SecurityException | IllegalArgumentException error) {
            Log.w("GateBackdrop","Cannot attach status bar background",error);
            return false;
        }
    }

    void remove() {
        ViewTreeObserver observer = lesson.getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnPreDrawListener(this);
        clear();
    }

    private void clear() {
        if (strip != null && strip.getParent() != null) {
            try { manager.removeViewImmediate(strip); }
            catch (IllegalArgumentException detached) { /* Display has already removed it. */ }
        }
        strip = null;
        manager = null;
    }
}
