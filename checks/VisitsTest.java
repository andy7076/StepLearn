package cn.step.learn;

import static cn.step.learn.Visits.Route.*;

public final class VisitsTest {
    public static void main(String[] args) {
        assert Visits.DEFAULT_MINUTES==30;
        for (int old : new int[]{-1,0,4,999}) assert Visits.minutes(old)==30;
        for (int minutes : new int[]{5,15,30,60}) {
            assert Visits.minutes(minutes)==minutes;
            long start = 10_000L;
            long end = Visits.deadline(start,minutes);
            assert end == start + minutes*60_000L;
            assert !Visits.validPass(4,4,minutes,start,0);
            // Reopening inside a pass doesn't shift its original deadline.
            for (long now : new long[]{start, start+1000, end-1}) {
                assert Visits.validPass(4,4,minutes,now,end);
            }
            assert !Visits.validPass(4,4,minutes,end,end);
            assert !Visits.validPass(4,4,minutes,end+1,end);
            assert !Visits.validPass(4,4,minutes,start-1,end);
            assert !Visits.validPass(4,5,minutes,start,end);
            assert !Visits.validPass(-1,-1,minutes,start,end);
        }
        for (boolean pinned : new boolean[]{false,true}) {
            // A launcher may not report its pinned list. Selected entries still require a quiz.
            assert Visits.route(true,true,pinned,false)==STUDY;
            assert Visits.route(true,true,pinned,true)==OPEN;
            // A stale pass must not make an arbitrary target launchable.
            for (boolean exempt : new boolean[]{false,true}) {
                assert Visits.route(false,true,pinned,exempt)==(pinned ? OPEN : REJECT);
                assert Visits.route(true,false,pinned,exempt)==(pinned ? OPEN : REJECT);
                assert Visits.route(false,false,pinned,exempt)==(pinned ? OPEN : REJECT);
            }
        }
        System.out.println("PASS: shortcut selection, paused and removed entries, fixed deadlines and reboots");
    }
}
