package cn.step.learn;

import android.app.AppOpsManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Process;
import android.provider.Settings;

/** An independent fallback needs separate user consent, including on upgrades. */
final class Backup {
    static boolean usage(Context c) {
        try {
            return c.getSystemService(AppOpsManager.class).checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.getPackageName())
                    == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException unavailable) { return false; }
    }
    static boolean overlay(Context c) {
        try { return Settings.canDrawOverlays(c); }
        catch (RuntimeException unavailable) { return false; }
    }
    static boolean notices(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel channel=nm.getNotificationChannel(GuardStatusService.CHANNEL);
        return nm.areNotificationsEnabled() &&
                (channel==null || channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static boolean ready(Context c) {
        return Store.showStatus(c) && notices(c) && usage(c) && overlay(c);
    }
    static boolean needed(Context c) {
        if (GateService.connected() || !Store.backup(c) || !Store.enabled(c)) return false;
        boolean independent=Store.independent(c);
        return GuardState.useBackup(false, independent ? null : GateService.authorized(c),true,
                !Store.targets(c).isEmpty(),true,ready(c),independent);
    }
}
