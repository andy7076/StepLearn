package cn.step.learn;

import java.util.Arrays;
import java.util.HashSet;

/** Synthetic windows as returned by overlapping UsageStats queries. */
public final class UsageProbeTest {
    static void expect(UsageTransition state, long now, String expected, boolean reentered) {
        UsageTransition.Result result = state.finish(now);
        assert java.util.Objects.equals(result.target, expected) : "wrong foreground at " + now;
        assert result.reentered == reentered : "wrong session at " + now;
    }

    private static void cancelVideoLesson() {
        UsageTransition state = new UsageTransition(java.util.Set.of("player"));
        state.event(100, true, "player", "Video");
        expect(state, 150, "player", false);
        state.event(180, false, "player", "Video");
        state.videoLesson(200, true);
        expect(state, 600, "player", false);

        // Some launchers omit HOME. Replaying the pause must not extend the grace period.
        state.videoLesson(1000, false);
        expect(state, 1050, "player", false);
        state.videoLesson(1000, false);
        expect(state, 1500, null, false);
        state.event(1700, true, "player", "Video");
        expect(state, 1950, "player", false);

        // A quick cancel and relaunch between two polls must trigger exactly one re-entry.
        state.event(1980, false, "player", "Video");
        state.videoLesson(2000, true);
        expect(state, 2400, "player", false);
        for (int poll = 0; poll < 2; poll++) {
            state.videoLesson(2500, false);
            state.event(2530, true, "home", "Launcher");
            state.event(2650, true, "player", "Video");
            expect(state, 2850 + 450 * poll, "player", poll == 0);
        }
    }

    public static void main(String[] args) {
        UsageTransition local = new UsageTransition(java.util.Set.of("player"));
        local.local(10,true,"cn.step.learn.MainActivity");
        assert local.finish(50).lastResume < 0;
        local.event(100,true,"player","Video");
        expect(local,110,"player",false);
        local.event(120,false,"player","Video");
        local.local(130,true,".VideoLessonActivity");
        expect(local,800,"player",false);
        local.local(900,true,"cn.step.learn.MainActivity");
        UsageTransition.Result away = local.finish(1000);
        assert away.target==null && away.lastResume==100;
        cancelVideoLesson();
        UsageTransition s = new UsageTransition(new HashSet<>(Arrays.asList("a","b")));
        s.event(2, true, "other", "X");
        expect(s, 50, null, false);
        s.event(100, true, "a", "A");
        expect(s, 101, "a", false);
        // The old activity is paused, and the new one appears in the next poll.
        s.event(100, true, "a", "A");
        s.event(400, false, "a", "A");
        expect(s, 410, "a", false);
        s.event(405, true, "a", "B");
        s.event(410, false, "a", "A");
        s.event(310, true, "other", "Y");
        expect(s, 1000, "a", false);
        // Even if a complete exit/re-entry occurs inside one query window, re-test.
        s.event(1500, true, "a", "B");
        s.event(1300, true, "home", "H");
        s.event(1200, false, "a", "B");
        expect(s, 1600, "a", true);
        s.event(1300, true, "home", "H");
        s.event(1500, true, "a", "B");
        expect(s, 1800, "a", false);
        // Some devices timestamp multiple transitions in the same millisecond.
        s.event(2000, true, "other", "X");
        s.event(2000, true, "a", "A");
        expect(s, 2010, "a", true);
        s.event(2000, true, "other", "X");
        s.event(2000, true, "a", "A");
        expect(s, 2100, "a", false);
        s.event(2000, true, "other", "X");
        s.event(2000, true, "a", "A");
        s.event(2000, true, "b", "B");
        expect(s, 2200, "b", false);
        s.event(2210, false, "a", "A");
        expect(s, 2600, "b", false);
        // A pause without any new activity must eventually remove the overlay.
        s.event(2700, false, "b", "B");
        expect(s, 2710, "b", false);
        expect(s, 3300, null, false);
        s.event(3400, true, "a", null);
        expect(s, 3410, "a", false);
        s.event(3500, true, "unselected", "X");
        expect(s, 3510, null, false);
        // A target already paused before the first poll must not cover the next app.
        s.event(3600, true, "a", "A");
        s.event(3680, false, "a", "A");
        expect(s, 3690, null, false);
        s.event(3695, true, "a", "B");
        expect(s, 3700, "a", false);
        s.event(4000,true,"b","Video");
        expect(s,4100,"b",false);
        s.event(4200,false,"b","Video");
        s.videoLesson(4260,true);
        expect(s,5100,"b",false);
        s.videoLesson(4260,true);
        s.videoLesson(10000,false);
        s.event(10025,true,"b","Video");
        expect(s,10500,"b",false);
        s.event(11000,false,"b","Video");
        s.videoLesson(11030,true);
        s.event(11075,false,"b","Video");
        expect(s,12000,"b",false);
        s.videoLesson(13000,false);
        s.event(13050,true,"home","Launcher");
        expect(s,13200,null,false);
        s.videoLesson(14000,true);
        expect(s,14500,null,false);
        // Empty probes are not evidence that a foreground app was detected.
        UsageTransition v = new UsageTransition(new HashSet<>(Arrays.asList("a","b")));
        assert v.finish(6000).lastResume < 0;
        // An event delivered four seconds late can still arrive in the next window.
        v.event(2050,true,"a","app.SplashActivity");
        v.event(2200,false,"a","app.SplashActivity");
        v.event(2300,true,"a","app.MainActivity");
        UsageTransition.Result opened = v.finish(6200);
        assert opened.launched && "a".equals(opened.target) && opened.lastResume == 2300;
        v.event(2050,true,"a","app.SplashActivity");
        v.event(2300,true,"a","app.MainActivity");
        assert !v.finish(6650).launched;
        v.event(6700,true,"home","Launcher");
        v.event(6800,true,"a","app.MainActivity");
        UsageTransition.Result restored = v.finish(6900);
        assert restored.reentered && !restored.launched;
        v.event(7000,true,"home","Launcher");
        v.event(7200,true,"a","app.SplashScreenActivity");
        assert v.finish(7300).launched;
        v.event(7500,true,"b","app.MainActivity");
        assert !v.finish(7700).launched;
        System.out.println("PASS: delayed, overlapping and out-of-order usage events, app exits and re-entry");
    }
}
