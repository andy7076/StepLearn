package cn.step.learn;

import android.content.*;
import android.content.pm.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import cn.step.learn.Round.Card;

final class Store {
    // Indices 0..3 are already present on users' devices. Append new topics only.
    static final String[] KEYS = {"daily","travel","work","idiom","chat","help","team","feel"};
    static final String[] TOPICS = {"日常英语","旅行英语","职场英语","常用成语",
            "邀约与闲聊","求助与办事","讨论与协作","感受与回应"};
    static final String[] MODES={"看词选义","例句填空","混合练习"};
    static int quizMode(Context c) { return prefs(c).getInt("quizMode",Round.MIXED); }
    static int position(Context c,String topic) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("expanded15",false)) {
            // The original three decks repeated after 40 entries. A second lap
            // through old cards must not make unseen entries appear completed.
            SharedPreferences.Editor e=p.edit();
            for (String old:new String[]{"daily","travel","work"}) {
                String key="at_"+old;
                e.putInt(key,Math.min(40,Math.max(0,p.getInt(key,0))));
            }
            e.putBoolean("expanded15",true).apply();
        }
        return p.getInt("at_"+topic,0);
    }
    private static List<Card> bank;
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("study", Context.MODE_PRIVATE);
    }

    static Set<String> targets(Context c) { return new HashSet<>(prefs(c).getStringSet("targets", Collections.emptySet())); }
    private static final String VIDEO = "pauseVideo.";
    static boolean pauseVideoEnabled(Context c) { return prefs(c).getBoolean("pauseVideoEnabled",true); }
    static void pauseVideoEnabled(Context c,boolean enabled) {
        prefs(c).edit().putBoolean("pauseVideoEnabled",enabled).apply();
    }
    static boolean pauseVideo(Context c,String pkg) {
        SharedPreferences p = prefs(c);
        if (p.contains(VIDEO+pkg)) return p.getBoolean(VIDEO+pkg,false);
        // Some short-video apps declare the social category instead of video.
        switch (pkg) {
            case "com.ss.android.ugc.aweme":
            case "com.ss.android.ugc.aweme.lite":
            case "com.smile.gifmaker":
            case "com.kuaishou.nebula":
            case "tv.danmaku.bili":
                return true;
        }
        try {
            return c.getPackageManager().getApplicationInfo(pkg,0).category == ApplicationInfo.CATEGORY_VIDEO;
        } catch (PackageManager.NameNotFoundException missing) { return false; }
    }
    static void pauseVideo(Context c,String pkg,boolean enabled) {
        prefs(c).edit().putBoolean(VIDEO+pkg,enabled).apply();
    }
    static int minutes(Context c) { return prefs(c).getInt("minutes", Visits.DEFAULT_RULE); }
    static int count(Context c) { return prefs(c).getInt("count", 3); }
    static int topic(Context c) { return prefs(c).getInt("topic", 0); }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", true); }
    static boolean showStatus(Context c) { return prefs(c).getBoolean("showStatus",true); }
    static boolean closeOnLeave(Context c) {
        String brand = android.os.Build.BRAND;
        boolean colorOS = "OnePlus".equalsIgnoreCase(brand) || "OPPO".equalsIgnoreCase(brand)
                || "realme".equalsIgnoreCase(brand);
        return prefs(c).getBoolean("closeOnLeave",colorOS);
    }
    static void closeOnLeave(Context c,boolean value) {
        prefs(c).edit().putBoolean("closeOnLeave",value).apply();
    }
    static void showStatus(Context c,boolean show) {
        prefs(c).edit().putBoolean("showStatus",show).apply();
        GuardStatusService.sync(c);
    }
    static boolean backup(Context c) { return prefs(c).getBoolean("backup",false); }
    static void backup(Context c, boolean enabled) {
        SharedPreferences.Editor update=prefs(c).edit().putBoolean("backup",enabled);
        if (enabled) update.putBoolean("showStatus",true);
        update.apply();
        GuardStatusService.sync(c);
    }
    static void updateGuard(Context c) {
        if (GateService.connected()) GateService.refresh();
        else { GuardStatusService.sync(c); GateService.changed(); }
    }
    static boolean everConnected(Context c) { return prefs(c).getBoolean("connectedBefore", false); }
    static void noteConnection(Context c) {
        if (!everConnected(c)) prefs(c).edit().putBoolean("connectedBefore", true).apply();
    }
    private static final String PASS = "pass.";
    private static int boot(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (SecurityException e) { return -1; }
    }
    static void rememberPass(Context c, String pkg, long expiry) {
        int nowBoot = boot(c);
        if (nowBoot < 0) return;
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        if (p.getInt("boot",-1) != nowBoot) clearPasses(p,e,Collections.emptySet());
        e.putLong(PASS + pkg,expiry).putInt("boot",nowBoot).apply();
    }
    static void restorePasses(Context c, Map<String,Long> result, Set<String> selected, int minutes) {
        if (minutes <= 0 || selected.isEmpty()) return;
        SharedPreferences p = prefs(c);
        int current = boot(c), saved = p.getInt("boot",-1);
        long now = android.os.SystemClock.elapsedRealtime();
        for (String pkg : selected) {
            long deadline = p.getLong(PASS+pkg,0);
            if (GuardState.validPass(saved,current,minutes,now,deadline)) result.put(pkg,deadline);
        }
    }
    private static void clearPasses(SharedPreferences p, SharedPreferences.Editor e, Set<String> keep) {
        for (String key : p.getAll().keySet())
            if (key.startsWith(PASS) && !keep.contains(key.substring(PASS.length()))) e.remove(key);
    }
    static void resetPasses(Context c) {
        Visits.current.clear();
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor edit = p.edit();
        clearPasses(p,edit,Collections.emptySet());
        edit.apply();
    }
    static void enable(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putBoolean("enabled", on);
        if (!on) {
            Visits.current.clear();
            clearPasses(p,e,Collections.emptySet());
        }
        e.apply();
        updateGuard(c);
    }
    static void select(Context c, Set<String> packages) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putStringSet("targets", new HashSet<>(packages));
        for (String old : targets(c)) if (!packages.contains(old)) e.remove(VIDEO+old);
        Visits.current.keep(packages);
        clearPasses(p,e,packages);
        e.apply();
        updateGuard(c);
    }
    static void set(Context c, String name, int value) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putInt(name, value);
        if ("minutes".equals(name) && value != minutes(c)) {
            Visits.current.clear();
            clearPasses(p,e,Collections.emptySet());
        }
        e.apply();
        updateGuard(c);
    }
    static String label(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }
    static String topicName(String key) { return TOPICS[Arrays.asList(KEYS).indexOf(key)]; }

    static Set<String> exclusions(Context c) {
        Set<String> skip = new HashSet<>(Arrays.asList(c.getPackageName(), "android",
            "com.android.systemui", "com.android.settings", "com.android.phone", "com.android.dialer",
            "com.google.android.dialer", "com.android.emergency", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.packageinstaller","com.google.android.packageinstaller"));
        PackageManager pm = c.getPackageManager();
        for (Intent i : new Intent[]{ new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                new Intent(Intent.ACTION_DIAL), new Intent(Settings.ACTION_SETTINGS) }) {
            for (ResolveInfo entry : pm.queryIntentActivities(i, PackageManager.MATCH_ALL))
                skip.add(entry.activityInfo.packageName);
        }
        TelecomManager phone = c.getSystemService(TelecomManager.class);
        if (phone != null) skip.add(phone.getDefaultDialerPackage());
        return skip;
    }
    static boolean allowed(Context c, String pkg) { return !exclusions(c).contains(pkg); }

    static synchronized List<Card> cards(Context c) {
        if (bank != null) return bank;
        List<Card> all = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                c.getAssets().open("content.json"), StandardCharsets.UTF_8))) {
            StringBuilder json = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) json.append(line);
            JSONArray array = new JSONArray(json.toString());
            for (int i = 0; i < array.length(); i++) {
                JSONObject row = array.getJSONObject(i);
                all.add(new Card(row.getString("topic"), row.getString("term"),
                    row.getString("meaning"), row.getString("example"), row.getString("translation"),
                    row.optString("pos"),row.optString("cue",row.optString("collocation")),
                    row.optString("cueZh",row.optString("gloss")),row.optString("excludeGroup")));
            }
        } catch (IOException | JSONException error) { throw new IllegalStateException("题库损坏", error); }
        return bank = Collections.unmodifiableList(all);
    }

    static Set<String> errors(Context c) { return new HashSet<>(prefs(c).getStringSet("errors", Collections.emptySet())); }
    static void mark(Context c, String term) {
        Set<String> errors = errors(c);
        errors.add(term);
        prefs(c).edit().putStringSet("errors", errors).apply();
    }
    static Round start(Context c, boolean review) {
        List<Card> all = cards(c);
        String topic = KEYS[topic(c)];
        Set<String> wrong = errors(c);
        List<Card> pool = new ArrayList<>();
        for (Card card : all)
            if (review ? wrong.contains(card.term) : topic.equals(card.topic)) pool.add(card);
        Random random = new Random();
        if (review) Collections.shuffle(pool, random);
        int n = Math.min(count(c), pool.size());
        int pos = review ? 0 : position(c,topic);
        List<Card> selected = new ArrayList<>();
        for (int i = 0; i < n; i++) selected.add(pool.get((pos + i) % pool.size()));
        return new Round(all, selected, random, pos,quizMode(c));
    }

    static int today(Context c, String key) {
        return LocalDate.now().toEpochDay() == prefs(c).getLong("day", -1) ? prefs(c).getInt(key,0) : 0;
    }
    static int streak(Context c) {
        long gap = LocalDate.now().toEpochDay() - prefs(c).getLong("day", -1);
        return gap == 0 || gap == 1 ? prefs(c).getInt("streak",0) : 0;
    }
    static void complete(Context c, Round round, boolean review) {
        if (round.phase() != Round.Phase.COMPLETE) return;
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor edit = p.edit();
        long day = LocalDate.now().toEpochDay();
        int streak = day == p.getLong("day", -1) ? streak(c) : streak(c) + 1;
        if (!review) {
            String key = "at_" + round.cards.get(0).topic;
            // A gate can finish while an older manual practice is still open.
            edit.putInt(key, Math.max(p.getInt(key,0), round.startPosition + round.cards.size()));
        } else {
            Set<String> errors = errors(c);
            for (Card card : round.cards)
                if (!round.missed.contains(card.term)) errors.remove(card.term);
            edit.putStringSet("errors", errors);
        }
        edit.putLong("day",day).putInt("streak",streak)
            .putInt("rounds",today(c,"rounds") + 1)
            .putInt("learned",today(c,"learned") + round.cards.size()).apply();
    }
}
