package cn.step.learn;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;

/** Host checks for the release policy. Uses no external network or Android APIs. */
public final class UpdateTest {
    private static final String HASH = "9A".repeat(32);
    private static final String NAME = "StepLearn-1.3.0.apk";
    private static int rejected;
    private interface Attempt { void run() throws IOException; }
    private static void reject(Attempt attempt) {
        try { attempt.run(); throw new AssertionError("unexpectedly accepted"); }
        catch (IllegalArgumentException | IOException correct) { rejected++; }
    }
    private static UpdateRelease reminder(UpdateRelease r, long installed, long lastCode, long time, long now) {
        UpdateReminder check=new UpdateReminder();
        assert check.begin();
        assert !check.begin(); // Repeated window focus while a check is still in flight.
        check.receive(r,installed,lastCode,time,now);
        assert !check.begin(); // Focus returns after another dialog or backgrounding.
        UpdateRelease found=check.take();
        assert check.take()==null;
        return found;
    }
    private static void testLaunch(UpdateRelease r) {
        long now=1_800_000_000_000L, day=86_400_000L;
        assert reminder(r,3,0,0,now)==r;
        assert reminder(r,4,0,0,now)==null;
        assert reminder(r,5,0,0,now)==null;
        assert reminder(r,3,4,now-day+1,now)==null;
        assert reminder(r,3,4,now-day,now)==r;
        assert reminder(r,3,3,now-1,now)==r;
        assert reminder(r,3,4,now+1,now)==r;
        assert reminder(r,3,5,now-1,now)==null;
        UpdateReminder superseded=new UpdateReminder();
        assert superseded.begin();
        superseded.cancel(); // A manual check wins even if a late auto response arrives.
        superseded.receive(r,3,0,0,now);
        assert superseded.take()==null && !superseded.begin();
        UpdateReminder destroyed=new UpdateReminder();
        assert destroyed.begin();
        destroyed.receive(r,3,0,0,now);
        destroyed.cancel();
        assert destroyed.take()==null;
        System.out.println("PASS: launch reminders, new versions, quiet period and cancellation");
    }
    public static void main(String[] args) throws Exception {
        UpdateRelease r = new UpdateRelease(4,"1.3.0",NAME,3021,HASH,"1\u202e23");
        testLaunch(r);
        String id="cn.step.learn", lower=HASH.toLowerCase(Locale.ROOT);
        assert r.notes.equals("123");
        assert r.matches(id,3,id,4,"1.3.0",3021,lower);
        assert !r.matches(id,4,id,4,"1.3.0",3021,lower);
        assert !r.matches(id,5,id,4,"1.3.0",3021,lower);
        assert !r.matches(id,3,id,4,"1.3.1",3021,lower);
        assert !r.matches(id,3,id,5,"1.3.0",3021,lower);
        assert !r.matches(id,3,"example.other",4,"1.3.0",3021,lower);
        assert !r.matches(id,3,id,4,"1.3.0",3020,lower);
        assert !r.matches(id,3,id,4,"1.3.0",3021,"0".repeat(64));
        for (String file : new String[]{"../"+NAME,"/absolute/"+NAME,"https://example.org/"+NAME,
                NAME+"?bad",NAME+".bak","StepLearn-1.2.apk","StepLearn-1.3.0.APK",""}) {
            reject(()->new UpdateRelease(4,"1.3.0",file,3021,HASH,""));
        }
        reject(()->new UpdateRelease(-1,"1.3.0",NAME,3021,HASH,""));
        reject(()->new UpdateRelease(4,"1.3.0",NAME,0,HASH,""));
        reject(()->new UpdateRelease(4,"1.3.0",NAME,UpdateRelease.MAX_BYTES+1,HASH,""));
        reject(()->new UpdateRelease(4,"1.3.0",NAME,3021,"abc",""));
        reject(()->new UpdateRelease(4,"1.3.0",NAME,3021,HASH,"x".repeat(2001)));
        URL host=UpdateRelease.endpoint("https://github.com/example/StepLearn");
        assert UpdateRelease.redirect(host,host,"/releases").getHost().equals("github.com");
        URL assets=UpdateRelease.redirect(host,host,"https://release-assets.githubusercontent.com/file");
        assert UpdateRelease.redirect(host,assets,"next").getHost().equals(assets.getHost());
        reject(()->UpdateRelease.redirect(host,host,"//example.org/file"));
        reject(()->UpdateRelease.redirect(host,host,"http://github.com/"));
        reject(()->UpdateRelease.redirect(host,host,"https://user@github.com/"));
        reject(()->UpdateRelease.redirect(host,host,"https://github.com:8080/file"));
        reject(()->UpdateRelease.redirect(host,host,"https://release-assets.githubusercontent.com.bad.example/"));
        reject(()->UpdateRelease.redirect(host,host,"file:///tmp/x"));
        reject(()->UpdateRelease.redirect(host,host,null));
        System.out.println("PASS: metadata, version and download policy, "+rejected+" invalid inputs rejected");
    }
}
