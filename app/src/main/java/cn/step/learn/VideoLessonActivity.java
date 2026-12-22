package cn.step.learn;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

/**
 * The opaque background of a video lesson. An overlay alone leaves the video
 * Activity resumed. Keeping the existing lesson window above this task means
 * a launch denied by the OS still leaves a working quiz and audio focus.
 */
public final class VideoLessonActivity extends Activity {
    private static Hold pending;
    private Hold owner;

    /** Main thread only. Never launch a target app to resume it. */
    static final class Hold {
        private final long id = SystemClock.elapsedRealtimeNanos();
        private final long deadline = SystemClock.elapsedRealtime() + 2000;
        private final Runnable quit;
        private VideoLessonActivity screen;

        Hold(Context context, Runnable quit) {
            this.quit = quit;
            pending = this;
            try {
                context.startActivity(new Intent(context,VideoLessonActivity.class)
                        .putExtra("lesson",id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (RuntimeException denied) {
                pending = null;
            }
        }

        void close() {
            if (pending == this) pending = null;
            if (screen != null) {
                screen.finish();
                screen = null;
            }
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Ignore late starts, restored tasks and callbacks from a previous lesson.
        if (pending == null || pending.id != getIntent().getLongExtra("lesson",-1)
                || SystemClock.elapsedRealtime() > pending.deadline) {
            finish();
            return;
        }
        owner = pending;
        pending = null;
        owner.screen = this;
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::onBackPressed);
        Ui u = new Ui(this);
        setContentView(u.center(u.text("先学一下",22,Ui.GREEN,true)));
    }

    @Override public void onBackPressed() {
        if (owner != null && owner.screen == this) owner.quit.run();
        else finish();
    }

    @Override protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();
    }

    @Override protected void onDestroy() {
        if (owner != null && owner.screen == this) owner.screen = null;
        super.onDestroy();
    }
}
