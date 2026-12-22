package cn.step.learn;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

/** A pinned entry follows the current guard selection even if the launcher caches its icon. */
public final class StudyLaunchActivity extends Activity {
    private GateView lesson;
    private String target;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri uri = getIntent().getData();
        if (!Intent.ACTION_VIEW.equals(getIntent().getAction()) || uri == null
                || !"steplearn".equals(uri.getScheme()) || !"open".equals(uri.getAuthority())
                || uri.getPathSegments().size() != 1) {
            finish();
            return;
        }
        target = uri.getLastPathSegment();
        if (target == null || target.isEmpty()) {
            unavailable();
            return;
        }
        if (!Store.enabled(this) || !Store.targets(this).contains(target)) {
            openTarget(false);
            return;
        }
        if (!Store.allowed(this,target)) {
            unavailable();
            return;
        }
        long now=SystemClock.elapsedRealtime();
        if (Store.expiry(this,target,now)>now) {
            openTarget(false);
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        lesson = new GateView(this,target,()->openTarget(true),this::finish);
        setContentView(lesson);
    }

    private void unavailable() {
        Toast.makeText(this,"该应用已移除或不可打开，请重新选择应用",Toast.LENGTH_LONG).show();
        finish();
    }

    private void openTarget(boolean passed) {
        if (isFinishing()) return;
        boolean selected = Store.targets(this).contains(target);
        boolean guarded = selected && Store.enabled(this);
        // Direct mode is only for an existing shortcut we actually published.
        // Do not turn this exported Activity into an arbitrary package launcher.
        long now=SystemClock.elapsedRealtime();
        if ((!guarded && !StudyShortcut.pinned(this,target))
                || (guarded && (passed ? lesson==null : Store.expiry(this,target,now)<=now))
                || !Store.allowed(this,target)) {
            unavailable();
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(target);
        if (launch == null) {
            unavailable();
            return;
        }
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            if (guarded) {
                if (passed) Store.rememberPass(this,target,now);
                Visits.current.handoff(target,now);
            }
            finish();
        } catch (android.content.ActivityNotFoundException | SecurityException error) {
            unavailable();
        }
    }

    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();
    }

    @Override protected void onDestroy() {
        if (lesson != null) lesson.dispose();
        super.onDestroy();
    }
}
