#!/bin/sh
# Compile the production Application against local spies only. No Android SDK or network.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d "${TMPDIR:-/tmp}/steplearn-analytics.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
cat > "$out/SharedPreferences.java" <<'JAVA'
package android.content;
public class SharedPreferences extends java.util.HashMap<String,Boolean> {
    public boolean contains(String key) { return containsKey(key); }
    public boolean getBoolean(String key, boolean fallback) { return getOrDefault(key, fallback); }
    public SharedPreferences edit() { return this; }
    public SharedPreferences putBoolean(String key, boolean value) { put(key, value); return this; }
    public boolean commit() { return true; }
}
JAVA
cat > "$out/Application.java" <<'JAVA'
package android.app;
import android.content.SharedPreferences;
public class Application {
    protected static final int MODE_PRIVATE = 0;
    private static final SharedPreferences saved = new SharedPreferences();
    public SharedPreferences getSharedPreferences(String name, int mode) { return saved; }
    public void onCreate() {}
}
JAVA
cat > "$out/Log.java" <<'JAVA'
package android.util;
public class Log { public static int w(String tag, String message) { return 0; } }
JAVA
cat > "$out/UMConfigure.java" <<'JAVA'
package com.umeng.commonsdk;
import android.app.Application;
public class UMConfigure {
    public static final int DEVICE_TYPE_PHONE = 1;
    public static String calls = "";
    public static String fault = "";
    public static void off(boolean enabled) { assert !enabled; calls += "-"; }
    public static void setLogEnabled(boolean b) { off(b); }
    public static void enableAplCollection(boolean b) { off(b); }
    public static void enableDeviceIdCollectionInBackground(boolean b) { off(b); }
    public static void enableImeiCollection(boolean b) { off(b); }
    public static void enableImsiCollection(boolean b) { off(b); }
    public static void enableIccidCollection(boolean b) { off(b); }
    public static void enableWiFiMacCollection(boolean b) { off(b); }
    public static void enableInstallReferrerCollection(boolean b) { off(b); }
    public static void preInit(Application app, String key, String channel) {
        assert key.equals("test") && channel.equals("github");
        calls += "pre ";
        if (fault.equals("pre")) throw new IllegalStateException();
    }
    public static void submitPolicyGrantResult(Application app, boolean yes) {
        calls += yes ? "grant " : "withdraw ";
        if (!yes && fault.equals("init")) throw new IllegalStateException();
    }
    public static void init(Application app, String key, String channel, int type, String secret) {
        assert key.equals("test") && channel.equals("github") && type == DEVICE_TYPE_PHONE && secret == null;
        calls += "init ";
        if (fault.equals("init")) throw new UnsatisfiedLinkError();
    }
}
JAVA
cat > "$out/MobclickAgent.java" <<'JAVA'
package com.umeng.analytics;
import static com.umeng.commonsdk.UMConfigure.*;
public class MobclickAgent {
    public static void setCatchUncaughtExceptions(boolean b) { off(b); }
    public static void disable() {
        calls += "disable ";
        if (fault.equals("init")) throw new NoClassDefFoundError();
    }
}
JAVA
cat > "$out/AnalyticsTest.java" <<'JAVA'
package cn.step.learn;
import static com.umeng.commonsdk.UMConfigure.*;
class BuildConfig { static boolean DEBUG = false; static String UMENG_APP_KEY = "test"; }
public class AnalyticsTest {
    static final String START = "--------pre grant -init ", STOP = "disable withdraw ";
    static void expect(String trace) { assert calls.equals(trace) : calls; calls = ""; }
    static StepLearnApp boot() {
        StepLearnApp app = new StepLearnApp();
        app.onCreate();
        return app;
    }
    public static void main(String[] args) {
        StepLearnApp app = boot();
        assert !app.decided() && !app.allowed();
        assert !app.choose(false);
        app = boot();
        assert app.decided() && !app.allowed();
        expect("");
        assert app.choose(true) && !app.choose(true);
        expect(START);
        app = boot();
        assert app.allowed() && !app.awaitingRestart();
        expect(START);
        assert !app.choose(false) && !app.allowed() && !app.choose(false);
        expect(STOP);
        assert !app.choose(true) && app.allowed() && app.awaitingRestart();
        expect("");
        app = boot();
        expect(START);
        app.choose(false);
        expect(STOP);
        app = boot();
        assert !app.allowed();
        BuildConfig.UMENG_APP_KEY = "";
        assert !app.choose(true);
        boot();
        expect("");
        BuildConfig.UMENG_APP_KEY = "test";
        fault = "pre";
        assert boot().awaitingRestart();
        expect("--------pre " + STOP);
        fault = "init";
        assert boot().awaitingRestart();
        expect(START + STOP);
        fault = "";
        boot();
        expect(START);
        System.out.println("Analytics consent and SDK failure checks passed (offline)");
    }
}
JAVA
javac --release 17 -encoding UTF-8 -classpath "$out" -d "$out" "$out"/*.java \
    app/src/main/java/cn/step/learn/StepLearnApp.java
java -ea -cp "$out" cn.step.learn.AnalyticsTest
