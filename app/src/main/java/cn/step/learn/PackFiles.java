package cn.step.learn;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A pack is data only. Names, lengths and checksums are pinned in the signed APK. */
final class PackFiles {
    static final int MAX_SIZE = 8 * 1024 * 1024;
    static final String[] NAMES = {"content.json","speech.tsv","speech.ogg"};
    private static final int[] LIMITS = {512*1024,256*1024,MAX_SIZE};

    private PackFiles() {}

    static boolean ready(File dir) {
        if (!dir.isDirectory()) return false;
        for (String name:NAMES) if (new File(dir,name).length()==0) return false;
        return true;
    }

    static boolean remove(File dir) {
        if (!dir.exists()) return true;
        for (String name:NAMES) new File(dir,name).delete();
        return dir.delete();
    }

    private static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    static void verify(File archive,long bytes,String sha) throws IOException {
        if (bytes<=0 || bytes>MAX_SIZE || archive.length()!=bytes) throw new IOException("Pack size");
        MessageDigest hash;
        try { hash=MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        byte[] buf=new byte[16384];
        try (InputStream in=new FileInputStream(archive)) {
            int n;
            while ((n=in.read(buf))!=-1) {
                interrupted();
                hash.update(buf,0,n);
            }
        }
        StringBuilder actual=new StringBuilder();
        for (byte b:hash.digest()) actual.append(Integer.toHexString(256+(b&255)),1,3);
        if (!sha.contentEquals(actual)) throw new IOException("Pack checksum");
    }

    interface Validator { void validate(File staged) throws IOException; }

    static void install(File zip,long size,String hash,File target,Validator validator) throws IOException {
        verify(zip,size,hash);
        File stage=Files.createTempDirectory(target.getParentFile().toPath(),"partial-").toFile();
        try {
            byte[] buffer=new byte[16384];
            try (ZipInputStream input=new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
                for (int i=0;i<NAMES.length;i++) {
                    ZipEntry entry=input.getNextEntry();
                    if (entry==null || !NAMES[i].equals(entry.getName()) || entry.isDirectory())
                        throw new IOException("Unexpected entry");
                    int written=0;
                    try (OutputStream out=new FileOutputStream(new File(stage,NAMES[i]))) {
                        int n;
                        while ((n=input.read(buffer))!=-1) {
                            interrupted();
                            written+=n;
                            if (written>LIMITS[i]) throw new IOException("Oversized entry");
                            out.write(buffer,0,n);
                        }
                    }
                    if (written==0) throw new IOException("Empty entry");
                    input.closeEntry();
                }
                if (input.getNextEntry()!=null) throw new IOException("Extra entries");
            }
            validator.validate(stage);
            interrupted();
            // Expose a complete directory in one operation, never a partially written deck.
            if (target.exists()) throw new IOException("Already installed");
            Files.move(stage.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally {
            remove(stage);
        }
    }
}
