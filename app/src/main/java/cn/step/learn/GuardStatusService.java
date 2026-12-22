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
    private String lastResult;
    static GuardState backupState() {
        return usingBackup() ? live.probe.health() : GuardState.DETACHED;
    }
    static String backupDetail() {
        if (backupState()==GuardState.LIMITED)
            return "未收到近期切换信号。请检查使用情况访问和悬浮窗权限，也可以重新启动检测。";
        if (backupState()!=GuardState.BACKUP) return "正在检测前台应用切换。";
        return live.lastResult!=null ? live.lastResult :
                "已检测到应用切换，暂未检测到守护名单中的应用。点这里可重启检测。";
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
                    session=new GateSession(visual,type,()->startActivity(
                            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)),this::unavailable);
                    probe=new UsageProbe(this,targets,(pkg,launch)->{
                        if (session==null) return;
                        if (pkg!=null && !Backup.needed(this)) { sync(this); return; }
                        if (launch) session.preview(pkg);
                        session.foreground(pkg);
                        if (session!=null && pkg!=null) {
                            boolean opening = session.showingLesson(() ->
                                    lastResult = "上次已加载学习页。若没有看到，请检查悬浮窗权限。");
                            lastResult = opening ? "已请求显示学习页，尚未确认显示。请检查悬浮窗权限。" :
                                    "上次识别到的应用在免测中。可结束免测并重启检测。";
                        }
                    },this::unavailable,this::onProbeHealth);
                    getContentResolver().registerContentObserver(
                            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),false,observer);
                    observing=true;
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
        if (observing) getContentResolver().unregisterContentObserver(observer);
        observing=false;
        if (probe!=null) probe.stop();
        probe=null;
        if (session!=null) session.close();
        session=null;
        watched=null;
        lastResult=null;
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
        NotificationChannel channel = new NotificationChannel(CHANNEL,"应用守护",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setDescription("查看守护状态或暂停应用守护");
        manager.createNotificationChannel(channel);
        String title = GateService.connected() ? "正在守护 " + count + " 个应用" :
                backupState()==GuardState.BACKUP ? "备用守护中 · " + count + " 个应用" :
                backupState()==GuardState.LIMITED ? "备用守护需要检查" : "正在检测备用守护";
        Notification.Builder builder = new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.guard)
                .setContentTitle(title)
                .setContentText("点此管理应用守护和学习规则。")
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setShowWhen(false).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"暂停守护",pause).build());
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
