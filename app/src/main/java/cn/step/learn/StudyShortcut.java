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
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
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
    private static final String ICON_REVISION = "iconRevision";
    private static final int CURRENT_REVISION = 1;
    private static final int UPDATE_BATCH = 6;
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
                    try {
                        String title = label(c,pkg,targets.contains(pkg));
                        PersistableBundle meta = entry.getExtras();
                        if (meta == null || meta.getInt(ICON_REVISION) != CURRENT_REVISION) {
                            updates.add(shortcut(c,manager,pkg,title));
                        } else if (!TextUtils.equals(title,entry.getShortLabel())) {
                            // A label-only change keeps the existing artwork and launch intent.
                            updates.add(new ShortcutInfo.Builder(c,entry.getId()).setShortLabel(title).build());
                        }
                    } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
                        // Missing app or unreadable icon: continue refreshing the other pins.
                        continue;
                    }
                    // Bound bitmap memory. Throttled pins retain their old revision for the next sync.
                    if (updates.size() == UPDATE_BATCH) {
                        if (!manager.updateShortcuts(updates)) return;
                        updates.clear();
                    }
                }
                if (!updates.isEmpty()) manager.updateShortcuts(updates);
            } catch (RuntimeException unavailable) {
                // A locked, throttled or unavailable launcher can be retried on resume.
            }
        });
    }

    private static String label(Context c,String pkg,boolean study)
            throws PackageManager.NameNotFoundException {
        PackageManager pm = c.getPackageManager();
        String name = pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();
        return study ? name : "直达·" + name;
    }

    private static Intent openIntent(Context c,String pkg) {
        return new Intent(c,StudyLaunchActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .setData(new Uri.Builder().scheme("steplearn").authority("open").appendPath(pkg).build())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    private static ShortcutInfo shortcut(Context c,ShortcutManager manager,String pkg,String title)
            throws PackageManager.NameNotFoundException {
        int size = Math.min(manager.getIconMaxWidth(),manager.getIconMaxHeight());
        PersistableBundle meta = new PersistableBundle();
        meta.putInt(ICON_REVISION,CURRENT_REVISION);
        return new ShortcutInfo.Builder(c,PREFIX + pkg)
                .setShortLabel(title)
                .setIcon(ShortcutIcon.create(c.getPackageManager(),pkg,size))
                .setExtras(meta)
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
                failed(id,"桌面已有「"+label(c,pkg,true)+"」的学习图标。");
                return;
            }
            ShortcutInfo shortcut = shortcut(c,manager,pkg,label(c,pkg,true));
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
}
