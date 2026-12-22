package cn.step.learn;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Main-thread player for independently encoded Ogg clips in one uncompressed asset. */
final class LessonAudio {
    private static final String ERROR = "发音播放失败，请点喇叭重试";
    private static Map<String, long[]> index;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Consumer<String> status;
    private MediaPlayer player;
    private final Runnable timeout = () -> finish(player, ERROR);

    LessonAudio(Context c, Consumer<String> status) {
        this.app = c.getApplicationContext();
        this.status = status;
    }

    // Only cache offsets and lengths. Never retain a window or file descriptor.
    private static long[] clip(AssetManager assets, String text) throws IOException {
        if (index == null) {
            Map<String, long[]> loaded = new HashMap<>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    assets.open("speech.tsv"), StandardCharsets.UTF_8))) {
                String row;
                while ((row = in.readLine()) != null) {
                    String[] fields = row.split("\t", 3);
                    if (fields.length != 3) throw new IOException("Invalid speech index");
                    loaded.put(fields[2], new long[]{Long.parseLong(fields[0]), Long.parseLong(fields[1])});
                }
            }
            index = loaded;
        }
        long[] range = index.get(text);
        if (range == null) throw new IOException("Missing clip");
        return range;
    }

    void play(String text) {
        if (status == null) return;
        release();
        try {
            AudioManager audio = app.getSystemService(AudioManager.class);
            if (audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                status.accept("请调高媒体音量后重试");
                return;
            }
            AssetManager assets = app.getAssets();
            long[] range = clip(assets, text);
            MediaPlayer next = new MediaPlayer();
            player = next;
            next.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            try (AssetFileDescriptor file = assets.openFd("speech.ogg")) {
                long offset = range[0], length = range[1];
                if (offset < 0 || length <= 0 || offset > file.getLength() - length)
                    throw new IOException("Invalid clip range");
                next.setDataSource(file.getFileDescriptor(), file.getStartOffset() + offset, length);
            }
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
