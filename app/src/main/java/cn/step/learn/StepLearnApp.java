package cn.step.learn;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;

import com.umeng.analytics.MobclickAgent;
import com.umeng.commonsdk.UMConfigure;

/** Both the main icon and study shortcuts run in this process. No SDK calls before opt-in. */
public final class StepLearnApp extends Application {
    private static final String CHOICE = "uapp_consent_v1";
    private static final String CHANNEL = "github";
    private boolean initialized;
    private boolean stopped;

    private SharedPreferences preferences() {
        return getSharedPreferences(BuildConfig.DEBUG ? "privacy_preview" : "privacy", MODE_PRIVATE);
    }

    boolean decided() { return preferences().contains(CHOICE); }
    boolean allowed() { return preferences().getBoolean(CHOICE, false); }
    boolean awaitingRestart() { return stopped && allowed(); }

    @Override public void onCreate() {
        super.onCreate();
        if (allowed()) startAnalytics();
    }

    /** Called on the main thread, including when upgrading an installation without a choice. */
    boolean choose(boolean grant) {
        // Persist a withdrawal before returning to the UI, even if Android kills this process.
        boolean saved = preferences().edit().putBoolean(CHOICE, grant).commit();
        if (!saved) {
            if (initialized) stopAnalytics();
            throw new IllegalStateException("Cannot save statistics preference");
        }
        if (!grant) {
            if (initialized) stopAnalytics();
            return false;
        }
        return startAnalytics();
    }

    private boolean startAnalytics() {
        if (initialized || stopped || !allowed() || BuildConfig.UMENG_APP_KEY.isEmpty()) return false;
        try {
            UMConfigure.setLogEnabled(false);
            UMConfigure.enableAplCollection(false);
            UMConfigure.enableDeviceIdCollectionInBackground(false);
            UMConfigure.enableImeiCollection(false);
            UMConfigure.enableImsiCollection(false);
            UMConfigure.enableIccidCollection(false);
            UMConfigure.enableWiFiMacCollection(false);
            UMConfigure.enableInstallReferrerCollection(false);
            UMConfigure.preInit(this, BuildConfig.UMENG_APP_KEY, CHANNEL);
            UMConfigure.submitPolicyGrantResult(this, true);
            MobclickAgent.setCatchUncaughtExceptions(false);
            UMConfigure.init(this, BuildConfig.UMENG_APP_KEY, CHANNEL, UMConfigure.DEVICE_TYPE_PHONE, null);
            initialized = true;
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            // An unavailable library must never prevent a lesson or shortcut from opening.
            stopAnalytics();
            Log.w("StepLearn", "Usage statistics unavailable");
            return false;
        }
    }

    private void stopAnalytics() {
        initialized = false;
        stopped = true;
        // disable() applies to the current process. The preference gates future starts.
        try { MobclickAgent.disable(); }
        catch (RuntimeException | LinkageError unavailable) { Log.w("StepLearn","Cannot disable U-App"); }
        try { UMConfigure.submitPolicyGrantResult(this, false); }
        catch (RuntimeException | LinkageError unavailable) { Log.w("StepLearn","Cannot notify U-App of withdrawal"); }
    }
}
