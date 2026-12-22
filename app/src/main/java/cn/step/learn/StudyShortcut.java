package cn.step.learn;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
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
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Only edits shortcuts already pinned by this app. The launcher owns their positions. */
public final class StudyShortcut {
    private static final String PREFIX = "study.";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor worker = Executors.newSingleThreadExecutor(
            r -> new Thread(r,"StepLearn-shortcuts"));
    private StudyShortcut() {}

    private static Set<String> readPinned(Context c) {
        try {
            ShortcutManager manager = c.getSystemService(ShortcutManager.class);
            if (manager == null || !c.getSystemService(android.os.UserManager.class).isUserUnlocked()) return null;
            Set<String> result = new HashSet<>();
            for (ShortcutInfo entry : manager.getPinnedShortcuts()) {
                String id = entry.getId();
                if (entry.isEnabled() && id.startsWith(PREFIX) && id.length() > PREFIX.length())
                    result.add(id.substring(PREFIX.length()));
            }
            return result;
        } catch (RuntimeException unavailable) { return null; }
    }

    static boolean pinned(Context c,String pkg) {
        Set<String> shortcuts = readPinned(c);
        return shortcuts != null && shortcuts.contains(pkg);
    }

    /** Unknown launcher state is different from a confirmed empty list. */
    static void loadPinned(Activity activity, Consumer<Set<String>> callback) {
        Context c = activity.getApplicationContext();
        worker.execute(() -> {
            Set<String> pinned = readPinned(c);
            main.post(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) callback.accept(pinned);
            });
        });
    }

    static void sync(Context context) {
        Context c = context.getApplicationContext();
        worker.execute(() -> {
            try {
                ShortcutManager manager = c.getSystemService(ShortcutManager.class);
                if (manager == null || !c.getSystemService(android.os.UserManager.class).isUserUnlocked()) return;
                Set<String> targets = Store.targets(c);
                ArrayList<ShortcutInfo> updates = new ArrayList<>();
                for (ShortcutInfo entry : manager.getPinnedShortcuts()) {
                    if (!entry.getId().startsWith(PREFIX) || !entry.isEnabled() || entry.isImmutable()) continue;
                    String pkg = entry.getId().substring(PREFIX.length());
                    if (pkg.isEmpty()) continue;
                    // Pausing lessons must never create a lookalike of the original icon.
                    boolean study = targets.contains(pkg);
                    String title = label(c,pkg,study);
                    if (TextUtils.equals(title,entry.getShortLabel())) continue;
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
        return (study ? "先学·" : "直达·") + Store.label(c,pkg);
    }

    private static Intent openIntent(Context c,String pkg) {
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
                .setIcon(Icon.createWithBitmap(appIcon(c.getPackageManager().getApplicationIcon(pkg),
                        Math.max(48,Math.min(size,256)),study)))
                .setIntent(openIntent(c,pkg))
                .build();
    }

    // The system sends no result when a request is dismissed. Let the window
    // own the callback, not the process, and replace it on a subsequent attempt.
    private static volatile WeakReference<Confirmation> waiting = new WeakReference<>(null);
    private static final class Confirmation implements View.OnAttachStateChangeListener {
        final long id = SystemClock.elapsedRealtimeNanos();
        final Activity owner;
        final Runnable confirmed;

        Confirmation(Activity owner,Runnable confirmed) {
            this.owner = owner;
            this.confirmed = confirmed;
            owner.getWindow().getDecorView().addOnAttachStateChangeListener(this);
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { release(); }

        void release() {
            owner.getWindow().getDecorView().removeOnAttachStateChangeListener(this);
            if (waiting.get() == this) waiting.clear();
        }

        void finish(String error) {
            release();
            if (owner.isFinishing() || owner.isDestroyed()) return;
            if (error != null) Toast.makeText(owner,error,Toast.LENGTH_LONG).show();
            else if (confirmed != null) confirmed.run();
        }
    }

    public static final class Pinned extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent intent) {
            // The activity may have been recreated. In that case onResume
            // queries the system again, without depending on a live callback.
            sync(c);
            Confirmation pending = waiting.get();
            if (pending != null && pending.id == intent.getLongExtra("request",-1))
                pending.finish(null);
        }
    }

    static void pin(Activity activity,String pkg,Runnable confirmed) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Confirmation old = waiting.get();
        if (old != null) old.release();
        Confirmation next = new Confirmation(activity,confirmed);
        waiting = new WeakReference<>(next);
        long requestId = next.id;
        Context c = activity.getApplicationContext();
        worker.execute(() -> request(c,pkg,requestId));
    }

    private static void request(Context c,String pkg,long id) {
        try {
            if (pkg == null || !Store.targets(c).contains(pkg) || !Store.allowed(c,pkg)) {
                failed(id,"请在「桌面图标」中重新选择要添加的应用。");
                return;
            }
            PackageManager pm = c.getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            ResolveInfo target = launch == null ? null : pm.resolveActivity(launch,0);
            if (target == null || target.activityInfo == null || !target.activityInfo.exported
                    || !pkg.equals(target.activityInfo.packageName)) {
                failed(id,"这个应用暂时无法打开，请检查是否已安装并启用。");
                return;
            }
            ShortcutManager manager = c.getSystemService(ShortcutManager.class);
            if (manager == null || !manager.isRequestPinShortcutSupported()) {
                failed(id,"当前桌面不支持添加快捷方式，仍可使用「自由练习」。");
                return;
            }
            if (pinned(c,pkg)) {
                failed(id,"桌面已有「"+label(c,pkg,true)+"」，请找左上角带绿色书本的图标。");
                return;
            }
            ShortcutInfo shortcut = shortcut(c,manager,pkg,true);
            Confirmation pending = waiting.get();
            if (pending == null || pending.id != id) return;
            Intent result = new Intent(c,Pinned.class).putExtra("request",id);
            PendingIntent callback = PendingIntent.getBroadcast(c,0,result,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_ONE_SHOT);
            // A true return means the launcher accepted the request, not that
            // the user approved it. Only Pinned.onReceive reports success.
            if (!manager.requestPinShortcut(shortcut,callback.getIntentSender())) {
                callback.cancel();
                failed(id,"桌面未接受添加请求，请检查桌面设置后重试。");
            }
        } catch (PackageManager.NameNotFoundException missing) {
            failed(id,"未找到这个应用，请重新选择。");
        } catch (SecurityException denied) {
            failed(id,"无法添加快捷方式，请检查系统的桌面快捷方式权限。");
        } catch (RuntimeException unavailable) {
            failed(id,"暂时无法添加快捷方式，请返回「先学一下」后重试。");
        }
    }

    private static void failed(long id,String message) {
        main.post(() -> {
            Confirmation pending = waiting.get();
            if (pending != null && pending.id == id) pending.finish(message);
        });
    }

    static Drawable preview(Context c,String pkg) {
        try {
            int size = Math.max(48,Math.min(256,Math.round(c.getResources().getDisplayMetrics().density*64)));
            return new BitmapDrawable(c.getResources(),
                    appIcon(c.getPackageManager().getApplicationIcon(pkg),size,true));
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) { return null; }
    }

    private static Bitmap appIcon(Drawable app, int size,boolean study) {
        Bitmap bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(size / 100f,size / 100f);
        app.setBounds(7,7,97,97);
        app.draw(canvas);

        // Leave the lower right free for the launcher's own shortcut badge.
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(25,25,24,paint);
        paint.setColor(study ? Ui.GREEN : Ui.MUTED);
        canvas.drawCircle(25,25,21,paint);
        paint.setColor(Color.WHITE);
        if (!study) {
            paint.setStrokeWidth(4);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(16,34,34,16,paint);
            canvas.drawLine(17,16,34,16,paint);
            canvas.drawLine(34,16,34,33,paint);
            return bitmap;
        }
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
        return bitmap;
    }
}
