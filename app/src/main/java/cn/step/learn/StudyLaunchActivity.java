package cn.step.learn;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** Optional launcher shortcut. Never run the target before the user passes here. */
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
        if (!selected()) {
            unavailable();
            return;
        }
        if (!Store.enabled(this)) {
            openTarget();
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        lesson = new GateView(this,target,this::openTarget,this::finish);
        setContentView(lesson);
    }

    private boolean selected() {
        return target != null && Store.targets(this).contains(target) && Store.allowed(this,target);
    }

    private void unavailable() {
        Toast.makeText(this,"该应用已移除或不可打开，请重新选择应用",Toast.LENGTH_LONG).show();
        finish();
    }

    private void openTarget() {
        if (isFinishing()) return;
        Intent launch = selected() ? getPackageManager().getLaunchIntentForPackage(target) : null;
        if (launch == null) {
            unavailable();
            return;
        }
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if (Store.enabled(this)) Visits.current.handoff(target,android.os.SystemClock.elapsedRealtime());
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
