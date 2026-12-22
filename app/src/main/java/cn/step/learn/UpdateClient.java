package cn.step.learn;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Blocking operations. Called only by the update dialog's background worker. */
final class UpdateClient {
    private static final int MANIFEST_LIMIT = 32 * 1024;
    private final Context context;
    private final PackageInfo current;
    static final class InvalidApk extends IOException { }

    UpdateClient(Context c) {
        context = c.getApplicationContext();
        try {
            current = context.getPackageManager().getPackageInfo(context.getPackageName(), signatureFlag());
        } catch (PackageManager.NameNotFoundException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    String currentVersion() { return current.versionName; }
    long currentCode() { return version(current); }

    private static int signatureFlag() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }
    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
    private static Set<Signature> signers(PackageInfo info) {
        Signature[] signatures = Build.VERSION.SDK_INT < 28 ? info.signatures :
                (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners());
        return signatures == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(signatures));
    }

    /** Probe in parallel. A stale-but-reachable mirror should not mask a newer release. */
    UpdateRelease latest() throws IOException, InterruptedException {
        String[] urls = UpdateSources.manifests();
        if (urls.length == 0) throw new IOException("No update sources");
        ExecutorService probes = Executors.newFixedThreadPool(Math.min(4, urls.length));
        CompletionService<UpdateRelease> responses = new ExecutorCompletionService<>(probes);
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        UpdateRelease best = null;
        try {
            for (String url : urls) responses.submit(() -> manifest(url));
            for (int i=0; i<urls.length; i++) {
                Future<UpdateRelease> next = responses.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (next == null) break;
                try {
                    UpdateRelease item = next.get();
                    if (best == null || best.code < item.code) best = item;
                } catch (ExecutionException ignored) { /* Another source can still reply. */ }
            }
        } finally {
            probes.shutdownNow();
        }
        if (best == null) throw new IOException("No valid manifest");
        return best;
    }

    private static UpdateRelease manifest(String source) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        transfer(source, bytes, MANIFEST_LIMIT, null);
        JSONObject object = new JSONObject(bytes.toString(StandardCharsets.UTF_8.name()));
        return new UpdateRelease(number(object,"versionCode"),object.getString("versionName"),
                object.getString("file"),number(object,"size"),object.getString("sha256"),
                object.optString("notes",""));
    }
    private static long number(JSONObject object,String key) {
        Object value = object.opt(key);
        if (!(value instanceof Integer || value instanceof Long)) throw new IllegalArgumentException(key);
        return ((Number)value).longValue();
    }

    File download(UpdateRelease release, IntConsumer progress) throws IOException {
        File dir = UpdateProvider.directory(context);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create update cache");
        File[] stale = dir.listFiles();
        if (stale != null) for (File file : stale) if (UpdateProvider.expired(file)) file.delete();
        File target = new File(dir, release.hash + ".apk");
        boolean invalid = false;
        for (String url : UpdateSources.downloads(release.file)) {
            checkCancelled();
            File temp = File.createTempFile("partial-", ".apk", dir);
            try {
                progress.accept(0);
                try (FileOutputStream output = new FileOutputStream(temp)) {
                    transfer(url, output, release.size, progress);
                }
                verify(temp,release);
                checkCancelled();
                if (!temp.renameTo(target)) throw new IOException("Cannot cache verified APK");
                return target;
            } catch (IOException failure) {
                if (failure instanceof InvalidApk) invalid = true;
                checkCancelled();
            } finally {
                temp.delete();
            }
        }
        if (invalid) throw new InvalidApk();
        throw new IOException("All downloads failed");
    }

    void verify(File apk, UpdateRelease release) throws IOException {
        if (apk.length()!=release.size || UpdateProvider.expired(apk)) throw new InvalidApk();
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        try (InputStream input = new FileInputStream(apk)) {
            byte[] data = new byte[16384];
            int n;
            while ((n=input.read(data))!=-1) {
                checkCancelled();
                digest.update(data,0,n);
            }
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) {
            hex.append(Character.forDigit((b>>4)&15,16)).append(Character.forDigit(b&15,16));
        }
        if (!release.hash.contentEquals(hex)) throw new InvalidApk();
        PackageInfo info;
        try {
            info = context.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), signatureFlag());
        } catch (RuntimeException invalid) { throw new InvalidApk(); }
        if (info == null || !release.matches(current.packageName,currentCode(),info.packageName,
                version(info),info.versionName,apk.length(),hex.toString()) || signers(info).isEmpty()
                || !signers(info).equals(signers(current))) throw new InvalidApk();
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    static void transfer(String source, OutputStream output, long limit, IntConsumer progress)
            throws IOException {
        boolean fixedSize = progress != null;
        URL original = UpdateRelease.endpoint(source), url = original;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(fixedSize ? 180 : 7);
        for (int redirects=0; redirects<=4; redirects++) {
            checkCancelled();
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(4000);
                connection.setReadTimeout(fixedSize ? 8000 : 4000);
                connection.setRequestProperty("Accept-Encoding","identity");
                connection.setRequestProperty("User-Agent","StepLearn-Update");
                if (!fixedSize) connection.setRequestProperty("Cache-Control","no-cache");
                int status = connection.getResponseCode();
                if (status==301 || status==302 || status==303 || status==307 || status==308) {
                    url = UpdateRelease.redirect(original, url, connection.getHeaderField("Location"));
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                long advertised = connection.getContentLengthLong();
                if (advertised>limit || (fixedSize && advertised>=0 && advertised!=limit)) throw new IOException("Size mismatch");
                try (InputStream in = connection.getInputStream()) {
                    byte[] buffer = new byte[16384];
                    long total=0;
                    int count, last=-1;
                    while ((count=in.read(buffer))!=-1) {
                        checkCancelled();
                        total += count;
                        if (total>limit || System.nanoTime()>deadline) throw new IOException("Limit exceeded");
                        output.write(buffer,0,count);
                        int percent = (int)(100*total/limit);
                        if (fixedSize && last!=percent) { progress.accept(percent); last=percent; }
                    }
                    if (fixedSize && total!=limit) throw new IOException("Incomplete download");
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }
}
