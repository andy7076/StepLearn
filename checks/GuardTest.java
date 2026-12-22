package cn.step.learn;

import java.util.*;

public final class GuardTest {
    public static void main(String[] args) {
        assert GuardState.resolve(false, true, false, false, true) == GuardState.WAITING;
        assert GuardState.resolve(true, true, true, false, true) == GuardState.ACTIVE;
        assert GuardState.resolve(true, true, true, false, false) == GuardState.EMPTY;
        assert GuardState.resolve(true, true, true, true, true) == GuardState.PAUSED;
        assert GuardState.resolve(false, false, true, false, true) == GuardState.INTERRUPTED;
        assert GuardState.resolve(false, false, false, false, true) == GuardState.OFF;
        assert GuardState.resolve(false, null, true, false, true) == GuardState.UNKNOWN;
        assert GuardState.resolve(false, true, true, true, true) == GuardState.PAUSED;
        assert GuardState.resolve(true, false, false, false, true) == GuardState.ACTIVE;
        long end = 310_000L;
        assert GuardState.validPass(4,4,5,10_000,end);
        assert !GuardState.validPass(4,4,5,end,end);
        assert !GuardState.validPass(4,4,0,10_000,end);
        assert !GuardState.validPass(4,5,5,10_000,end);
        assert !GuardState.validPass(-1,-1,5,10_000,end);
        assert !GuardState.validPass(4,4,5,9_999,end);
        System.out.println("PASS: connection, authorization loss, pauses, empty list, grace and reboot");
    }
}
