package cn.step.learn;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/** Provides visible status and a pause control only while the user's gate is connected. */
public final class GuardStatusService extends Service {
    private static final String CHANNEL = "study_guard";
    private static final int ID = 17;
    private static GuardStatusService live;
    private static boolean requested;

    static boolean running() { return live != null; }

    private static boolean needed(Context c) {
        return GateService.connected() && Store.enabled(c) && !Store.targets(c).isEmpty()
                && Store.showStatus(c);
    }

    static void sync(Context c) {
        Intent service = new Intent(c,GuardStatusService.class);
        if (!needed(c)) {
            if (live != null || requested) c.stopService(service);
        } else if (live != null) {
            live.publish(false);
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
        Notification.Builder builder = new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.guard)
                .setContentTitle("正在守护 "+count+" 个应用")
                .setContentText("打开所选应用前，先学习 "+Store.count(this)+" 个词。点此管理。")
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
        GateService.changed();
        return START_STICKY;
    }
    @Override public void onDestroy() {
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
