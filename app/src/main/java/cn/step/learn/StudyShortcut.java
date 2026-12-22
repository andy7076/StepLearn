package cn.step.learn;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Only edits shortcuts already pinned by this app. The launcher owns their positions. */
final class StudyShortcut {
    private static final String PREFIX = "study.";
    private static final Executor worker = Executors.newSingleThreadExecutor(
            r -> new Thread(r,"StepLearn-shortcuts"));
    private StudyShortcut() {}

    static boolean pinned(Context c,String pkg) {
        try {
            ShortcutManager manager = c.getSystemService(ShortcutManager.class);
            for (ShortcutInfo entry : manager.getPinnedShortcuts())
                if ((PREFIX+pkg).equals(entry.getId()) && entry.isEnabled()) return true;
        } catch (RuntimeException unavailable) { /* Cannot confirm the shortcut. */ }
        return false;
    }

    static void sync(Context context) {
        Context c = context.getApplicationContext();
        worker.execute(() -> {
            try {
                ShortcutManager manager = c.getSystemService(ShortcutManager.class);
                if (manager == null || !c.getSystemService(android.os.UserManager.class).isUserUnlocked()) return;
                boolean enabled = Store.enabled(c);
                Set<String> targets = Store.targets(c);
                ArrayList<ShortcutInfo> updates = new ArrayList<>();
                for (ShortcutInfo entry : manager.getPinnedShortcuts()) {
                    if (!entry.getId().startsWith(PREFIX) || !entry.isEnabled() || entry.isImmutable()) continue;
                    String pkg = entry.getId().substring(PREFIX.length());
                    if (pkg.isEmpty()) continue;
                    boolean study = enabled && targets.contains(pkg);
                    String title = label(c,pkg,study);
                    if (title.contentEquals(entry.getShortLabel())) continue;
                    try {
                        updates.add(shortcut(c,manager,pkg,study));
                    } catch (PackageManager.NameNotFoundException missing) {
                        // The target was uninstalled. Leave removal to the launcher.
                    }
                }
                if (!updates.isEmpty()) manager.updateShortcuts(updates);
            } catch (RuntimeException unavailable) {
                // A locked, throttled or unavailable launcher can be retried on resume.
            }
        });
    }

    private static String label(Context c,String pkg,boolean study) {
        return (study ? "先学·" : "") + Store.label(c,pkg);
    }

    static Intent openIntent(Context c,String pkg) {
        return new Intent(c,StudyLaunchActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .setData(new Uri.Builder().scheme("steplearn").authority("open").appendPath(pkg).build())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    private static ShortcutInfo shortcut(Context c,ShortcutManager manager,String pkg,boolean study)
            throws PackageManager.NameNotFoundException {
        int size = Math.min(manager.getIconMaxWidth(),manager.getIconMaxHeight());
        return new ShortcutInfo.Builder(c,PREFIX + pkg)
                .setShortLabel(label(c,pkg,study))
                .setIcon(appIcon(c.getPackageManager().getApplicationIcon(pkg),
                        Math.max(48,Math.min(size,256)),study))
                .setIntent(openIntent(c,pkg))
                .build();
    }

    static void pin(Activity activity, String pkg) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        // Icon loading and requestPinShortcut both involve other processes.
        worker.execute(() -> request(activity, pkg));
    }

    private static void request(Activity activity, String pkg) {
        try {
            if (pkg == null || !Store.targets(activity).contains(pkg) || !Store.allowed(activity,pkg)) {
                message(activity,"请先在「选择应用」中添加要打开的应用。");
                return;
            }
            PackageManager pm = activity.getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            ResolveInfo target = launch == null ? null : pm.resolveActivity(launch,0);
            if (target == null || target.activityInfo == null || !target.activityInfo.exported
                    || !pkg.equals(target.activityInfo.packageName)) {
                message(activity,"这个应用暂时无法打开，请检查是否已安装并启用。");
                return;
            }
            ShortcutManager manager = activity.getSystemService(ShortcutManager.class);
            if (manager == null || !manager.isRequestPinShortcutSupported()) {
                message(activity,"当前桌面不支持添加应用快捷方式。");
                return;
            }
            ShortcutInfo shortcut = shortcut(activity,manager,pkg,Store.enabled(activity));
            // A true return only means the launcher accepted the confirmation request.
            if (!manager.requestPinShortcut(shortcut,null)) {
                message(activity,"桌面未接受添加请求，请检查桌面设置。");
            }
        } catch (PackageManager.NameNotFoundException missing) {
            message(activity,"未找到这个应用，请重新选择。");
        } catch (SecurityException denied) {
            message(activity,"无法添加快捷方式，请检查系统的桌面快捷方式权限。");
        } catch (RuntimeException unavailable) {
            message(activity,"暂时无法添加快捷方式，请返回「先学一下」后重试。");
        }
    }

    private static void message(Activity activity, String text) {
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed())
                Toast.makeText(activity,text,Toast.LENGTH_LONG).show();
        });
    }

    private static Icon appIcon(Drawable app, int size,boolean study) {
        Bitmap bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(size / 100f,size / 100f);
        if (!study) {
            app.setBounds(0,0,100,100);
            app.draw(canvas);
            return Icon.createWithBitmap(bitmap);
        }
        app.setBounds(7,7,97,97);
        app.draw(canvas);

        // Leave the lower right free for the launcher's own shortcut badge.
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(25,25,24,paint);
        paint.setColor(Ui.GREEN);
        canvas.drawCircle(25,25,21,paint);
        paint.setColor(Color.WHITE);
        Path pages = new Path();
        pages.moveTo(11,15);
        pages.quadTo(18,14,25,18);
        pages.quadTo(32,14,39,15);
        pages.lineTo(39,33);
        pages.quadTo(32,32,25,36);
        pages.quadTo(18,32,11,33);
        pages.close();
        canvas.drawPath(pages,paint);
        paint.setColor(Ui.GREEN);
        paint.setStrokeWidth(2.5f);
        canvas.drawLine(25,17,25,37,paint);
        return Icon.createWithBitmap(bitmap);
    }
}
