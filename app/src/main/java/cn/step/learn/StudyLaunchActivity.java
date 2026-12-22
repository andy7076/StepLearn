package cn.step.learn;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

/** Opens a selected application only through an explicit StepLearn entry. */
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
        proceed(false);
    }

    private void unavailable() {
        Toast.makeText(this,"该应用已移除或不可打开，请重新选择应用",Toast.LENGTH_LONG).show();
        finish();
    }

    // Only onCreate and the lesson's successful Open button invoke this method.
    // Cancellation, Back and leaving the activity never open an application.
    private void proceed(boolean passed) {
        if (isFinishing() || isDestroyed()) return;
        boolean selected = Store.targets(this).contains(target);
        boolean enabled = Store.enabled(this);
        boolean pinned = (!selected || !enabled) && StudyShortcut.pinned(this,target);
        long now = SystemClock.elapsedRealtime();
        boolean exempt = selected && enabled && Store.expiry(this,target,now)>now;
        Visits.Route route = Visits.route(selected,enabled,pinned,exempt);
        if (route == Visits.Route.REJECT || !Store.allowed(this,target)) {
            unavailable();
            return;
        }
        // Never forward the caller's extras, flags or component to a third party.
        Intent launch = getPackageManager().getLaunchIntentForPackage(target);
        if (launch == null || launch.getComponent() == null
                || !target.equals(launch.getComponent().getPackageName())) {
            unavailable();
            return;
        }
        if (route == Visits.Route.STUDY && !passed) {
            if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
            lesson = new GateView(this,target,()->proceed(true),this::finish);
            setContentView(lesson);
            return;
        }
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            if (passed && route == Visits.Route.STUDY) Store.rememberPass(this,target,now);
            finish();
        } catch (ActivityNotFoundException | SecurityException error) {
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
