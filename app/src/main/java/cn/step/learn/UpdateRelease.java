package cn.step.learn;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Pattern;

/** A manifest identifies an artifact, never an arbitrary URL or local path. */
final class UpdateRelease {
    static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}(?:\\.[0-9]{1,6}){1,3}");
    final long code, size;
    final String version, file, hash, notes;

    UpdateRelease(long code, String version, String file, long size, String hash, String notes) {
        if (code < 1 || code > 2_100_000_000L || size < 1 || size > MAX_BYTES
                || !VERSION.matcher(version).matches() || !file.equals("StepLearn-" + version + ".apk")
                || !hash.matches("[a-fA-F0-9]{64}") || notes.length() > 2000)
            throw new IllegalArgumentException("Invalid release");
        this.code = code;
        this.version = version;
        this.file = file;
        this.size = size;
        this.hash = hash.toLowerCase(Locale.ROOT);
        this.notes = notes.replaceAll("[\\u202a-\\u202e\\u2066-\\u2069]", "").trim();
    }

    boolean matches(String installedId, long installedVersion, String archiveId,
                    long archiveVersion, String archiveName, long actualSize, String digest) {
        return code > installedVersion && code == archiveVersion && version.equals(archiveName)
                && installedId.equals(archiveId) && size == actualSize && hash.equals(digest);
    }

    static URL endpoint(String source) throws IOException {
        URL url = new URL(source);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost().isEmpty()
                || url.getUserInfo() != null || (url.getPort()!=-1 && url.getPort()!=443))
            throw new IOException("Invalid endpoint");
        return url;
    }

    static URL redirect(URL original, URL current, String location) throws IOException {
        if (location == null) throw new IOException("Missing redirect");
        URL next = endpoint(new URL(current, location).toString());
        String host = next.getHost().toLowerCase(Locale.ROOT);
        if (original.getHost().equalsIgnoreCase(host)
                || ("github.com".equalsIgnoreCase(original.getHost())
                && ("release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host)
                    || "github-releases.githubusercontent.com".equals(host))))
            return next;
        throw new IOException("Untrusted redirect");
    }
}
