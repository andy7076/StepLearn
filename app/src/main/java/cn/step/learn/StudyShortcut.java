package cn.step.learn;

import android.app.Activity;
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

/** A user-requested launcher shortcut always enters the study activity first. */
final class StudyShortcut {
    private StudyShortcut() {}

    static void pin(Activity activity, String pkg) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        // Icon loading and requestPinShortcut both involve other processes.
        new Thread(() -> request(activity, pkg), "StepLearn-shortcut").start();
    }

    private static void request(Activity activity, String pkg) {
        try {
            if (pkg == null || !Store.targets(activity).contains(pkg) || !Store.allowed(activity,pkg)) {
                message(activity,"请先在「选择应用」中添加要守护的应用。");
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
            Intent study = new Intent(activity,StudyLaunchActivity.class)
                    .setAction(Intent.ACTION_VIEW)
                    .setData(new Uri.Builder().scheme("steplearn").authority("open").appendPath(pkg).build())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int size = Math.min(manager.getIconMaxWidth(),manager.getIconMaxHeight());
            ShortcutInfo shortcut = new ShortcutInfo.Builder(activity,"study." + pkg)
                    .setShortLabel("先学·" + Store.label(activity,pkg))
                    .setIcon(bookIcon(pm.getApplicationIcon(pkg),Math.max(48,Math.min(size,256))))
                    .setIntent(study)
                    .build();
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

    private static Icon bookIcon(Drawable app, int size) {
        Bitmap bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(size / 100f,size / 100f);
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
