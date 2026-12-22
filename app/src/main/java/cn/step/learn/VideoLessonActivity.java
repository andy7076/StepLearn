package cn.step.learn;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import java.util.function.Consumer;

/** Use the lesson itself as the foreground Activity that pauses the player. */
public final class VideoLessonActivity extends Activity {
    private static Hold pending;
    private Hold owner;
    private boolean paused;

    /** All callbacks and ownership changes run on the main thread. */
    static final class Hold {
        private final long id = SystemClock.elapsedRealtimeNanos();
        private final long deadline = SystemClock.elapsedRealtime() + 2000;
        private final Runnable quit, stopped;
        private final Consumer<VideoLessonActivity> ready;
        private VideoLessonActivity screen;

        Hold(Runnable quit, Runnable stopped, Consumer<VideoLessonActivity> ready) {
            this.quit = quit;
            this.stopped = stopped;
            this.ready = ready;
        }

        boolean start(Context context) {
            pending = this;
            try {
                context.startActivity(new Intent(context,VideoLessonActivity.class)
                        .putExtra("lesson",id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                return true;
            } catch (RuntimeException denied) {
                pending = null;
                return false;
            }
        }

        boolean paused() { return screen != null && screen.paused; }

        // Only after the user passes and explicitly taps Continue. MAIN with
        // NEW_TASK reuses the existing task, or starts it if the OS dropped it.
        boolean resumeTarget(String pkg) {
            if (screen == null || screen.isFinishing() || screen.paused) return false;
            try {
                Intent launch = screen.getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch == null || launch.getComponent() == null
                        || !pkg.equals(launch.getComponent().getPackageName())) return false;
                launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                screen.startActivity(launch);
                return true;
            } catch (RuntimeException unavailable) {
                // Finishing the lesson can still uncover the existing target task.
                return false;
            }
        }

        boolean home() {
            if (pending == this) pending = null; // Do not reopen over Home after a delayed start.
            if (screen == null || screen.isFinishing()) return false;
            try {
                screen.startActivity(homeIntent());
                return true;
            } catch (RuntimeException denied) { return false; }
        }

        void close() {
            if (pending == this) pending = null;
            if (screen != null) {
                screen.finish();
                screen = null;
            }
        }
    }

    static Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (pending == null || pending.id != getIntent().getLongExtra("lesson",-1)
                || SystemClock.elapsedRealtime() > pending.deadline) {
            finish();
            return;
        }
        owner = pending;
        pending = null;
        owner.screen = this;
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 34)
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN,0,0);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::onBackPressed);
        owner.ready.accept(this);
    }

    void behindOverlay() {
        // The backup detector needs a visible overlay before it can start an
        // Activity. Avoid a second splash screen or a second copy of the card.
        View background = new View(this);
        background.setBackgroundColor(Ui.BG);
        setContentView(background);
        background.post(() -> { if (background.isAttachedToWindow()) GateView.hideStatusBar(background); });
    }

    @Override protected void onResume() {
        super.onResume();
        paused = false;
    }

    @Override protected void onPause() {
        paused = true;
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (owner != null && owner.screen == this) owner.quit.run();
        else finish();
    }

    @Override protected void onStop() {
        super.onStop();
        if (owner != null && owner.screen == this) {
            owner.screen = null;
            owner.stopped.run();
        }
        if (!isFinishing()) finish();
    }

    @Override protected void onDestroy() {
        if (owner != null && owner.screen == this) owner.screen = null;
        super.onDestroy();
    }
}
