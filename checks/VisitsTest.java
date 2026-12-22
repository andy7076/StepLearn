package cn.step.learn;

import java.util.Set;

public final class VisitsTest {
    public static void main(String[] args) {
        Visits visits = new Visits();
        assert Visits.DEFAULT_RULE == Visits.SESSION && Visits.DEFAULT_RULE == 0;
        visits.pass("default");
        assert visits.resume("default", Visits.DEFAULT_RULE, false);
        assert !visits.resume("default", Visits.DEFAULT_RULE, true);
        // Seeing the overlay or cancelling it is never a pass.
        assert !visits.resume("a",0,true);
        assert !visits.resume("a",0,false);
        visits.pass("a");
        for (int i=0; i<20; i++) assert visits.resume("a",0,false);
        assert !visits.resume("b",0,false);
        assert !visits.resume("a",Visits.EVERY_ENTRY,false);
        assert !visits.resume("a",15,false);
        visits.pass("b");
        assert !visits.resume("a",0,true);
        assert visits.resume("b",0,false);
        visits.closed("b");
        assert !visits.resume("b",0,false);
        visits.pass("b");
        visits.keep(Set.of("a"));
        assert !visits.resume("b",0,false);
        visits.handoff("a",200L);
        assert !visits.consume("b",201L);
        assert visits.consume("a",210L);
        assert !visits.consume("a",211L);
        visits.handoff("b",400L);
        assert !visits.consume("b",8400L);
        visits.handoff("b",8600L);
        visits.pass("a");
        visits.clear();
        assert !visits.consume("b",8700L);
        assert !visits.resume("a",0,false);
        System.out.println("PASS: app visits, re-entry, package closure, manual pause and shortcut handoff");
    }
}
