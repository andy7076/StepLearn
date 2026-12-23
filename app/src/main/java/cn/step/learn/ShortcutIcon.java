package cn.step.learn;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.util.DisplayMetrics;

/** Artwork only. The launcher applies its own mask and shortcut badge. */
final class ShortcutIcon {
    private ShortcutIcon() {}

    static Icon create(PackageManager pm,String pkg,int visibleSize)
            throws PackageManager.NameNotFoundException {
        return render(source(pm,pkg),visibleSize);
    }

    private static Drawable source(PackageManager pm,String pkg)
            throws PackageManager.NameNotFoundException {
        // A launcher activity (including an alias) may override the application icon.
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch != null && launch.getComponent() != null) {
            try {
                ActivityInfo info = pm.getActivityInfo(launch.getComponent(),0);
                int id = info.getIconResource();
                if (id != 0) {
                    Resources res = pm.getResourcesForApplication(info.applicationInfo);
                    Drawable icon = res.getDrawableForDensity(id,DisplayMetrics.DENSITY_XXXHIGH,null);
                    if (icon != null) return icon;
                }
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) {
                // Fall back to the package icon if the preferred resource is unavailable.
            }
        }
        return pm.getApplicationIcon(pkg);
    }

    static Icon render(Drawable source,int visibleSize) {
        int side = Math.max(1,visibleSize);
        if (source instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable adaptive = (AdaptiveIconDrawable) source;
            // ShortcutManager reports the visible area only. Draw the unmasked layers
            // with their bleed at native resolution so the launcher crops them once.
            side = (int) (side * (1 + 2 * AdaptiveIconDrawable.getExtraInsetFraction()));
            Bitmap pixels = Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(pixels);
            drawLayer(adaptive.getBackground(),canvas,side,side);
            drawLayer(adaptive.getForeground(),canvas,side,side);
            return Icon.createWithAdaptiveBitmap(pixels);
        }

        Bitmap pixels = Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
        int w = source.getIntrinsicWidth(), h = source.getIntrinsicHeight();
        if (w <= 0 || h <= 0) w = h = side;
        float scale = (float) side / Math.max(w,h);
        drawLayer(source,new Canvas(pixels),Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
        return Icon.createWithBitmap(pixels);
    }

    private static void drawLayer(Drawable layer,Canvas canvas,int w,int h) {
        if (layer == null) return;
        int x = (canvas.getWidth()-w)/2, y = (canvas.getHeight()-h)/2;
        layer.setBounds(x,y,x+w,y+h);
        layer.setFilterBitmap(true);
        layer.draw(canvas);
    }
}
