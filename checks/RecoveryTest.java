package cn.step.learn;

/** Recreate the sequence seen after ColorOS removes a recent task. */
public final class RecoveryTest {
    public static void main(String[] args) {
        GuardState.Connection timer = new GuardState.Connection();
        assert timer.display(GuardState.WAITING, 100, false)==GuardState.WAITING;
        assert timer.display(GuardState.WAITING, 1200, false)==GuardState.WAITING;
        assert timer.display(GuardState.WAITING, 3000, false)==GuardState.DETACHED;
        assert timer.display(GuardState.WAITING, 8000, false)==GuardState.DETACHED;
        assert timer.display(GuardState.WAITING, 8001, true)==GuardState.BACKUP;
        assert timer.display(GuardState.ACTIVE, 8100, true)==GuardState.ACTIVE;
        assert timer.display(GuardState.WAITING, 8101, false)==GuardState.WAITING;
        assert timer.display(GuardState.INTERRUPTED, 8102, true)==GuardState.INTERRUPTED;
        assert timer.display(GuardState.PAUSED, 8103, true)==GuardState.PAUSED;
        for (int i=0;i<128;i++) {
            boolean linked=(i&1)!=0, allowed=(i&2)!=0, enabled=(i&4)!=0, targets=(i&8)!=0;
            boolean optedIn=(i&16)!=0, ready=(i&32)!=0, protect=(i&64)!=0;
            boolean fallback=GuardState.useBackup(linked,allowed,enabled,targets,optedIn,ready);
            assert fallback == (!linked && allowed && enabled && targets && optedIn && ready);
            assert GuardState.hideTask(protect,enabled,targets,linked,allowed)
                    == (protect && enabled && targets && (linked || allowed));
        }
        assert !GuardState.useBackup(false,null,true,true,true,true);
        assert !GuardState.hideTask(true,true,true,false,null);
        System.out.println("PASS: reconnect deadline, fallback conditions, recents and pause");
    }
}
