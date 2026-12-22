package cn.step.learn;

/** Recreate the sequence seen after ColorOS removes a recent task. */
public final class RecoveryTest {
    public static void main(String[] args) {
        GuardState.Connection timer = new GuardState.Connection();
        assert timer.display(GuardState.WAITING, 100, null)==GuardState.WAITING;
        assert timer.display(GuardState.WAITING, 1200, null)==GuardState.WAITING;
        assert timer.display(GuardState.WAITING, 3000, null)==GuardState.DETACHED;
        assert timer.display(GuardState.WAITING, 8000, null)==GuardState.DETACHED;
        assert timer.display(GuardState.WAITING, 8001, GuardState.BACKUP)==GuardState.BACKUP;
        assert timer.display(GuardState.ACTIVE, 8100, GuardState.BACKUP)==GuardState.ACTIVE;
        assert timer.display(GuardState.WAITING, 8101, null)==GuardState.WAITING;
        assert timer.display(GuardState.INTERRUPTED, 8102, null)==GuardState.INTERRUPTED;
        assert timer.display(GuardState.PAUSED, 8103, GuardState.BACKUP)==GuardState.PAUSED;
        assert timer.display(GuardState.INTERRUPTED, 8104, GuardState.MONITORING)==GuardState.MONITORING;
        assert timer.display(GuardState.OFF, 8105, GuardState.CHECKING)==GuardState.CHECKING;
        assert timer.display(GuardState.UNKNOWN, 8106, GuardState.LIMITED)==GuardState.LIMITED;
        for (int i=0;i<256;i++) {
            boolean linked=(i&1)!=0, allowed=(i&2)!=0, enabled=(i&4)!=0, targets=(i&8)!=0;
            boolean optedIn=(i&16)!=0, ready=(i&32)!=0, protect=(i&64)!=0;
            boolean independent=(i&128)!=0;
            boolean fallback=GuardState.useBackup(linked,allowed,enabled,targets,optedIn,ready,independent);
            assert fallback == (!linked && (allowed || independent) && enabled && targets && optedIn && ready);
            assert GuardState.hideTask(protect,enabled,targets,linked,allowed,fallback)
                    == (protect && enabled && targets && (linked || allowed || fallback));
        }
        assert !GuardState.useBackup(false,null,true,true,true,true,false);
        assert GuardState.useBackup(false,null,true,true,true,true,true);
        assert !GuardState.hideTask(true,true,true,false,null,false);
        System.out.println("PASS: reconnect deadline, fallback conditions, recents and pause");
    }
}
