package cn.step.learn;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.function.Consumer;

/** Main-thread player for independently encoded Ogg clips in the current English pack. */
final class LessonAudio {
    private static final String ERROR = "发音播放失败，请点喇叭重试";

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Consumer<String> status;
    private MediaPlayer player;
    private final Runnable timeout = () -> finish(player, ERROR);

    LessonAudio(Context c, Consumer<String> status) {
        this.app = c.getApplicationContext();
        this.status = status;
    }

    void play(String topic,String text) {
        if (status == null) return;
        release();
        try {
            AudioManager audio = app.getSystemService(AudioManager.class);
            if (audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                status.accept("请调高媒体音量后重试");
                return;
            }
            MediaPlayer next = new MediaPlayer();
            player = next;
            next.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            EnglishPacks.play(app,topic,text,next);
            next.setOnPreparedListener(this::start);
            next.setOnCompletionListener(p -> finish(p, ""));
            next.setOnErrorListener((p, what, extra) -> {
                finish(p, ERROR);
                return true;
            });
            main.postDelayed(timeout, 5000);
            next.prepareAsync();
            status.accept("正在准备发音…");
        } catch (IOException | RuntimeException unavailable) {
            release();
            status.accept(ERROR);
        }
    }

    private void start(MediaPlayer source) {
        if (source != player) return;
        try {
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 12000);
            source.start();
            status.accept("正在播放");
        } catch (RuntimeException unavailable) {
            finish(source, ERROR);
        }
    }

    private void finish(MediaPlayer source, String message) {
        if (source == null || source != player) return;
        release();
        status.accept(message);
    }

    private void release() {
        main.removeCallbacks(timeout);
        MediaPlayer old = player;
        player = null;
        if (old != null) {
            try { old.release(); }
            catch (RuntimeException ignored) { /* Media service already disconnected. */ }
        }
    }

    void stop() {
        release();
        if (status != null) status.accept("");
    }

    void close() {
        status = null;
        release();
    }
}
