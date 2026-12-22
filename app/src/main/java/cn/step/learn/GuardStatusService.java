package cn.step.learn;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import java.util.Set;
import android.util.Log;

/** Visible status and pause control for the primary and opt-in fallback detectors. */
public final class GuardStatusService extends Service {
    static final String CHANNEL = "study_guard";
    private static final int ID = 17;
    private static GuardStatusService live;
    private static boolean requested;

    private GateSession session;
    private UsageProbe probe;
    private Set<String> watched;
    private boolean observing;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final android.database.ContentObserver observer=new android.database.ContentObserver(main) {
        @Override public void onChange(boolean changed) {
            if (live==GuardStatusService.this) sync(live);
        }
    };
    static boolean usingBackup() { return live!=null && live.probe!=null; }
    static boolean running() { return live != null; }
    private enum Result { NONE, PENDING, VISIBLE, EXEMPT, UNCONFIRMED }
    private Result result=Result.NONE;
    private final Runnable visibilityTimeout=()->{
        if (result==Result.PENDING) record(Result.UNCONFIRMED);
    };
    private void record(Result next) {
        main.removeCallbacks(visibilityTimeout);
        result=next;
        if (next==Result.PENDING) main.postDelayed(visibilityTimeout, 1800);
        onProbeHealth();
    }
    static GuardState backupState() {
        if (!usingBackup()) return GuardState.DETACHED;
        GuardState health=live.probe.health();
        if (health!=GuardState.MONITORING) return health;
        if (live.result==Result.UNCONFIRMED) return GuardState.LIMITED;
        return live.result==Result.VISIBLE ? GuardState.BACKUP : health;
    }
    static String backupDetail() {
        if (!usingBackup()) return "没有在检测应用。";
        if (live.probe.health()==GuardState.LIMITED) return "读取应用切换失败，正在自动重试。请检查使用情况访问权限。";
        if (live.probe.health()==GuardState.CHECKING) return "正在等待其他应用的切换信号。请打开名单中的应用测试。";
        switch (live.result) {
            case VISIBLE: return "上次打开选中的应用时，已弹出学习页。";
            case EXEMPT: return "上次打开的应用处于免测期。点「断开后继续弹题」可结束免测。";
            case PENDING: return "已识别所选应用，正在确认学习页能否显示。";
            case UNCONFIRMED: return "已识别所选应用，但未确认学习页显示。请检查悬浮窗权限。";
            default: return "已检测到应用切换，请打开名单中的应用验证拦截。";
        }
    }

    static void retryBackup(Context c) {
        if (!Backup.needed(c)) return;
        if (live!=null) live.stopBackup();
        Store.resetPasses(c);
        sync(c);
    }

    private void onProbeHealth() {
        if (live!=this || probe==null) return;
        GateService.changed();
        publish(false);
    }

    private static boolean needed(Context c) {
        return Store.enabled(c) && Store.showStatus(c) && !Store.targets(c).isEmpty()
                && (GateService.connected() || Backup.needed(c));
    }

    static void sync(Context c) {
        Intent service = new Intent(c,GuardStatusService.class);
        if (!needed(c)) {
            if (live != null) live.stopBackup();
            if (live != null || requested) c.stopService(service);
            // A cancelled foreground-service request may never reach onCreate/onDestroy.
            requested=false;
        } else if (live != null) {
            live.configure();
        } else if (!requested) {
            try {
                requested = true;
                c.startForegroundService(service);
            } catch (IllegalStateException | SecurityException e) {
                requested = false;
                // Background starts are restricted on some devices. Retry only upon
                // a connection event or when the user returns to the visible app.
                Log.w("GuardStatus","Foreground start unavailable",e);
            }
        }
    }

    private void configure() {
        boolean was = probe!=null;
        if (GateService.connected()) {
            stopBackup();
        } else if (Backup.needed(this)) {
            Set<String> targets=Store.targets(this);
            if (probe!=null && targets.equals(watched)) {
                session.reload();
                probe.ensureRunning();
            } else {
                stopBackup();
                try {
                    watched=targets;
                    int type=WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    Context visual=this;
                    if (Build.VERSION.SDK_INT>=30) {
                        android.view.Display display=getSystemService(android.hardware.display.DisplayManager.class)
                                .getDisplay(android.view.Display.DEFAULT_DISPLAY);
                        if (display==null) throw new IllegalStateException("Display unavailable");
                        visual=createDisplayContext(display).createWindowContext(type,null);
                    }
                    session=new GateSession(visual,type,null,this::unavailable,
                            since -> { if (probe != null) probe.returnedHome(since); });
                    probe=new UsageProbe(this,targets,(pkg,launch)->{
                        if (session==null) return;
                        if (pkg!=null && !Backup.needed(this)) { sync(this); return; }
                        if (launch) session.preview(pkg);
                        session.foreground(pkg);
                        if (session!=null && pkg!=null) {
                            if (session.showingLesson(() -> record(Result.VISIBLE))) record(Result.PENDING);
                            else record(session.exempt(pkg) ? Result.EXEMPT : Result.UNCONFIRMED);
                        }
                    },this::unavailable,this::onProbeHealth);
                    try {
                        getContentResolver().registerContentObserver(
                                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),false,observer);
                        observing=true;
                    } catch (SecurityException denied) { /* Reconcile in validate and onServiceConnected. */ }
                    probe.start();
                    if (probe==null) return;
                    main.postDelayed(validate,3000);
                } catch (RuntimeException error) { unavailable(); return; }
            }
        } else { stopBackup(); stopSelf(); return; }
        if (!publish(false)) { unavailable(); return; }
        if (was!=(probe!=null)) GateService.changed();
    }

    private final Runnable validate=new Runnable() {
        @Override public void run() {
            if (probe==null || live!=GuardStatusService.this) return;
            if (!Backup.needed(live)) sync(live);
            else { probe.ensureRunning(); main.postDelayed(this,3000); }
        }
    };

    private void stopBackup() {
        main.removeCallbacks(validate);
        main.removeCallbacks(visibilityTimeout);
        if (observing) getContentResolver().unregisterContentObserver(observer);
        observing=false;
        if (probe!=null) probe.stop();
        probe=null;
        if (session!=null) session.close();
        session=null;
        watched=null;
        result=Result.NONE;
    }

    private void unavailable() {
        stopBackup();
        stopSelf();
        GateService.changed();
    }

    private boolean publish(boolean first) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this,1,
                new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent pause = PendingIntent.getBroadcast(this,2,new Intent(this,Pause.class),flags);
        int count = Store.targets(this).size();
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,"自动弹题",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setDescription("查看或暂停打开应用时自动弹题");
        manager.createNotificationChannel(channel);
        String title = GateService.connected() ? "打开前先学习 · " + count + " 个应用" :
                backupState()==GuardState.BACKUP ? "断开后继续弹题 · " + count + " 个应用" :
                backupState()==GuardState.LIMITED ? "自动弹题需要检查" : "正在检测 · " + count + " 个应用";
        Notification.Builder builder = new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.guard)
                .setContentTitle(title)
                .setContentText("点此选择应用或调整学习规则。")
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setShowWhen(false).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"暂停自动弹题",pause).build());
        if (Build.VERSION.SDK_INT>=31)
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        try {
            if (first) startForeground(ID,builder.build());
            else manager.notify(ID,builder.build());
            return true;
        } catch (SecurityException | IllegalStateException e) {
            Log.w("GuardStatus","Status notification unavailable",e);
            return false;
        }
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        requested=false;
        if (!needed(this) || !publish(true)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        live=this;
        configure();
        GateService.changed();
        return START_STICKY;
    }
    @Override public void onDestroy() {
        stopBackup();
        if (live==this) live=null;
        requested=false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        GateService.changed();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    public static final class Pause extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent intent) {
            Store.enable(c,false);
        }
    }
}
