package cn.step.learn;

import java.util.Set;

public final class VisitsTest {
    public static void main(String[] args) {
        assert Visits.DEFAULT_MINUTES==30;
        for (int old : new int[]{-1,0,4,999}) assert Visits.minutes(old)==30;
        for (int saved : new int[]{5,15,30,60}) assert Visits.minutes(saved)==saved;
        Visits visits = new Visits();
        // Seeing or cancelling a lesson never grants access.
        assert !visits.resume("a",true,10,0);
        assert !visits.resume("a",false,20,0);
        visits.pass("a");
        long end=300_000L;
        // Even after expiry, background, multi-window and other apps don't end a visit.
        for (int i=0; i<20; i++) assert visits.resume("a",false,end+i,end);
        assert !visits.resume("b",false,end,0);
        assert !visits.resume("a",true,end+25,end);
        // The same fixed deadline covers multiple launches. Never extend it.
        for (int minutes : new int[]{5,15,30,60}) {
            end=minutes*60_000L;
            visits.clear();
            assert visits.resume("a",true,1,end);
            visits.closed("a");
            assert visits.resume("a",true,end-1,end);
            assert visits.resume("a",false,end,end);
            assert !visits.resume("a",true,end,end);
        }
        visits.pass("b");
        visits.closed("b");
        assert !visits.resume("b",false,9,0);
        visits.pass("b");
        visits.keep(Set.of("a"));
        assert !visits.resume("b",false,9,0);
        // The entrance starts just one visit, even at the deadline.
        visits.handoff("a",200L);
        assert !visits.resume("b",true,201,0);
        assert visits.resume("a",true,210,200);
        assert visits.resume("a",false,211,200);
        assert !visits.resume("a",true,212,200);
        visits.handoff("b",400L);
        assert !visits.resume("b",true,8400L,0);
        visits.handoff("b",8600L);
        visits.pass("a");
        visits.clear();
        assert !visits.resume("b",true,8700L,0);
        assert !visits.resume("a",false,8800L,0);
        System.out.println("PASS: duration migration, expiry on new launch only, warm visits, cancellation and shortcut handoff");
    }
}
