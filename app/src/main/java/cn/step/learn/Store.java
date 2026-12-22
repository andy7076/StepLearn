package cn.step.learn;

import android.content.*;
import android.content.pm.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import cn.step.learn.EnglishPacks.Pack;
import java.time.LocalDate;
import java.util.*;
import cn.step.learn.Round.Card;

final class Store {
    // The previous numeric choices are only used to suggest a pack on upgrade.
    private static final String[] LEGACY={"daily","travel","work",null,"chat","help","team","feel"};
    static final String[] MODES={"看词选义","选词练习","混合练习"};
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
        int position=p.getInt("at_"+topic,0);
        Pack pack=EnglishPacks.get(c,topic);
        String flag="expanded18_"+topic;
        if (pack.previousCount>0 && pack.latest() && !p.getBoolean(flag,false)) {
            position=PackFiles.expandedPosition(position,pack.previousCount);
            p.edit().putInt("at_"+topic,position).putBoolean(flag,true).apply();
        }
        return position;
    }
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("study", Context.MODE_PRIVATE);
    }

    static Set<String> targets(Context c) { return new HashSet<>(prefs(c).getStringSet("targets", Collections.emptySet())); }
    static int minutes(Context c) { return Visits.minutes(prefs(c).getInt("minutes",Visits.DEFAULT_MINUTES)); }
    static int count(Context c) { return prefs(c).getInt("count", 3); }
    static Pack pending(Context c) {
        SharedPreferences p=prefs(c);
        String selected=p.getString("englishPack",null);
        if (selected!=null) {
            Pack pack=EnglishPacks.get(c,selected);
            return pack.present() ? null : pack;
        }
        // The pre-1.5 cursor migration also writes zeroes on a fresh install.
        boolean practicedDaily=p.getInt("at_daily",0)>0 || !p.getStringSet("errors",Collections.emptySet()).isEmpty();
        int old=p.getInt("topic",practicedDaily ? 0 : -1);
        return old>=0 && old<LEGACY.length && LEGACY[old]!=null ? EnglishPacks.get(c,LEGACY[old]) : null;
    }
    static Pack current(Context c) {
        Pack pack=EnglishPacks.get(c,prefs(c).getString("englishPack",EnglishPacks.CORE));
        return pack.present() ? pack : EnglishPacks.get(c,EnglishPacks.CORE);
    }
    static boolean choose(Context c,Pack pack) {
        if (pack.lesson(c)==null) return false;
        prefs(c).edit().putString("englishPack",pack.id).apply();
        return true;
    }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", true); }

    // Preserve the per-app deadlines recorded by previous versions on this boot.
    private static final String PASS = "pass.";
    private static int boot(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (SecurityException e) { return -1; }
    }
    static void rememberPass(Context c, String pkg, long now) {
        long expiry = Visits.deadline(now, minutes(c));
        int nowBoot = boot(c);
        if (nowBoot < 0) return;
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        if (p.getInt("boot",-1) != nowBoot) clearPasses(p,e,Collections.emptySet());
        e.putLong(PASS + pkg,expiry).putInt("boot",nowBoot).apply();
    }
    static long expiry(Context c, String pkg, long now) {
        SharedPreferences p = prefs(c);
        long deadline = p.getLong(PASS+pkg,0);
        if (deadline<=now) return 0;
        return Visits.validPass(p.getInt("boot",-1),boot(c),minutes(c),now,deadline) ? deadline : 0;
    }
    private static void clearPasses(SharedPreferences p, SharedPreferences.Editor e, Set<String> keep) {
        for (String key : p.getAll().keySet())
            if (key.startsWith(PASS) && !keep.contains(key.substring(PASS.length()))) e.remove(key);
    }
    static void enable(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putBoolean("enabled", on);
        if (!on) clearPasses(p,e,Collections.emptySet());
        e.apply();
        StudyShortcut.sync(c);
    }
    static void select(Context c, Set<String> packages) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putStringSet("targets", new HashSet<>(packages));
        clearPasses(p,e,packages);
        e.apply();
        StudyShortcut.sync(c);
    }
    static void set(Context c, String name, int value) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putInt(name, value);
        if ("minutes".equals(name) && value != minutes(c)) {
            // The new duration applies from the next quiz.
            clearPasses(p,e,Collections.emptySet());
        }
        e.apply();
    }
    static String label(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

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

    static Set<String> errors(Context c) {
        SharedPreferences p=prefs(c);
        if (!p.contains("englishErrors")) {
            // Old mistakes contain only terms. Resolve them before optional packs are downloaded.
            Set<String> converted=new HashSet<>();
            for (String text:p.getStringSet("errors",Collections.emptySet())) {
                String id=EnglishPacks.oldTopic(c,text);
                if (id!=null) converted.add(id+":"+text);
            }
            p.edit().putStringSet("englishErrors",converted).apply();
        }
        return new HashSet<>(p.getStringSet("englishErrors",Collections.emptySet()));
    }
    static void mark(Context c,Card card) {
        Set<String> errors=errors(c);
        errors.add(card.key());
        prefs(c).edit().putStringSet("englishErrors",errors).apply();
    }
    static int mistakes(Set<String> errors,Pack pack) {
        int count=0;
        String prefix=pack.id+":";
        for (String key:errors) if (key.startsWith(prefix)) count++;
        return count;
    }
    static List<Card> reviewBank(Context c,Set<String> errors) {
        List<Card> all=new ArrayList<>();
        for (Pack pack:EnglishPacks.all(c)) {
            if (mistakes(errors,pack)==0) continue;
            EnglishPacks.Lesson lesson=pack.lesson(c);
            if (lesson!=null) all.addAll(lesson.cards);
        }
        return all;
    }
    static Round start(Context c, boolean review) {
        List<Card> pool=new ArrayList<>(), all;
        int pos=0;
        Random random=new Random();
        if (review) {
            Set<String> wrong=errors(c);
            all=reviewBank(c,wrong);
            for (Card card:all) if (wrong.contains(card.key())) pool.add(card);
            Collections.shuffle(pool,random);
        } else {
            Pack active=current(c);
            EnglishPacks.Lesson lesson=active.lesson(c);
            if (lesson==null) {
                active=EnglishPacks.get(c,EnglishPacks.CORE);
                lesson=active.lesson(c);
            }
            all=lesson.cards;
            pool=all;
            pos=position(c,active.id);
        }
        int n=Math.min(count(c),pool.size());
        List<Card> selected=new ArrayList<>();
        for (int i=0;i<n;i++) selected.add(pool.get((pos+i)%pool.size()));
        return new Round(all,selected,random,pos,quizMode(c));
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
            // A shortcut lesson can finish while an older practice is still open.
            edit.putInt(key, Math.max(p.getInt(key,0), round.startPosition + round.cards.size()));
        } else {
            Set<String> errors = errors(c);
            for (Card card : round.cards)
                if (!round.missed.contains(card.key())) errors.remove(card.key());
            edit.putStringSet("englishErrors", errors);
        }
        edit.putLong("day",day).putInt("streak",streak)
            .putInt("rounds",today(c,"rounds") + 1)
            .putInt("learned",today(c,"learned") + round.cards.size()).apply();
    }
}
