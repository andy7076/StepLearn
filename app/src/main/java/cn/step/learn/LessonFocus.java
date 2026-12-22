package cn.step.learn;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Best-effort audio focus for one visible guard lesson. All calls run on the main thread. */
final class LessonFocus {
    private static final long STARTUP_MS = 2000, RETRY_MS = 35;
    private static final long HOME_TRANSITION_MS = 1400;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable retry = this::retryOnce;
    private final AudioManager audio;
    private AudioFocusRequest request;
    private Runnable onInterrupt;
    private long deadline;
    private boolean canRetry;

    LessonFocus(Context c, Runnable onInterrupt) {
        this.onInterrupt = onInterrupt;
        AudioManager service;
        try { service = c.getApplicationContext().getSystemService(AudioManager.class); }
        catch (RuntimeException unavailable) { service = null; }
        audio = service;
    }

    void start() {
        if (audio == null || onInterrupt == null || request != null) return;
        try {
            if (audio.getMode() != AudioManager.MODE_NORMAL) return;
            request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(this::changed, main)
                    .build();
            deadline = SystemClock.elapsedRealtime() + STARTUP_MS;
            canRetry = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (RuntimeException unavailable) {
            close();
        }
    }

    private void changed(int change) {
        if (onInterrupt == null) return;
        if (change != AudioManager.AUDIOFOCUS_LOSS) main.removeCallbacks(retry);
        if (change >= 0) return;
        // A video can start just after the lesson appears. Yield to calls and other
        // temporary interruptions, and never compete for focus after the first retry.
        if (canRetry && change == AudioManager.AUDIOFOCUS_LOSS
                && SystemClock.elapsedRealtime() + RETRY_MS <= deadline)
            main.postDelayed(retry, RETRY_MS);
        canRetry = false;
        try { onInterrupt.run(); }
        catch (RuntimeException ignored) { /* The player may already be gone. */ }
    }

    private void retryOnce() {
        if (request == null || SystemClock.elapsedRealtime() > deadline) return;
        try {
            if (audio.getMode() == AudioManager.MODE_NORMAL) audio.requestAudioFocus(request);
        } catch (RuntimeException unavailable) {
            close();
        }
    }

    void close() {
        close(false);
    }

    void close(boolean leavingApp) {
        onInterrupt = null;
        canRetry = false;
        main.removeCallbacks(retry);
        AudioFocusRequest old = request;
        request = null;
        if (old == null) return;
        Runnable abandon = () -> {
            try { audio.abandonAudioFocusRequest(old); }
            catch (RuntimeException ignored) { /* Audio service disconnected. */ }
        };
        // Home becomes visible before the player's onStop. Returning focus
        // immediately on cancel can restart a video during that animation.
        if (leavingApp) main.postDelayed(abandon,HOME_TRANSITION_MS);
        else abandon.run();
    }
}
