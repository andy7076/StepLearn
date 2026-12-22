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
    public static void main(String[] args) throws Exception {
        UpdateRelease r = new UpdateRelease(4,"1.3.0",NAME,3021,HASH,"1\u202e23");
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
