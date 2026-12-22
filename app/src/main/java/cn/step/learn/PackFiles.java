package cn.step.learn;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.DigestOutputStream;
import java.security.NoSuchAlgorithmException;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A pack is data only. Names, lengths and checksums are pinned in the signed APK. */
final class PackFiles {
    static final int MAX_SIZE = 64 * 1024 * 1024;
    static final int PART_SIZE = 16 * 1024 * 1024;
    static final String[] NAMES = {"content.json","speech.tsv","speech.ogg"};
    private static final int[] LIMITS = {4*1024*1024,1024*1024,MAX_SIZE};

    private PackFiles() {}

    static String partName(String stem, int size, int offset) {
        return size<=PART_SIZE ? stem+".zip" : stem+"-"+(offset/PART_SIZE+1)+".bin";
    }

    static int expandedPosition(int position,int previousCount) {
        // Several laps of an old course only cover its original prefix.
        return Math.min(previousCount,Math.max(0,position));
    }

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

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static void checkDigest(MessageDigest hash,String sha) throws IOException {
        StringBuilder actual=new StringBuilder();
        for (byte b:hash.digest()) actual.append(Integer.toHexString(256+(b&255)),1,3);
        if (!sha.contentEquals(actual)) throw new IOException("Pack checksum");
    }

    interface Fetcher {
        void fetch(String file,int mirror,OutputStream out,int length,IntConsumer progress) throws IOException;
    }

    // On a slow or unavailable mirror retry just that part. Never append partial bytes.
    static void fetch(File archive,String stem,int size,String[] hashes,int mirrors,
                      IntConsumer progress,Fetcher fetcher) throws IOException {
        if (size<=0 || size>MAX_SIZE || hashes.length!=(size+PART_SIZE-1)/PART_SIZE || mirrors<1)
            throw new IOException("Invalid volumes");
        try (FileOutputStream out=new FileOutputStream(archive)) {
            int preferred=0;
            for (int i=0;i<hashes.length;i++) {
                int start=i*PART_SIZE, length=Math.min(PART_SIZE,size-start);
                String file=partName(stem,size,start);
                for (int attempt=0;attempt<mirrors;attempt++) {
                    interrupted();
                    int mirror=(preferred+attempt)%mirrors;
                    MessageDigest digest=sha256();
                    out.getChannel().truncate(start).position(start);
                    try {
                        fetcher.fetch(file,mirror,new DigestOutputStream(out,digest),length,
                                n->progress.accept((int)((100L*start+(long)n*length)/size)));
                        if (out.getChannel().position()!=start+length) throw new IOException("Part size");
                        checkDigest(digest,hashes[i]);
                        preferred=mirror;
                        break;
                    } catch (IOException failure) {
                        if (attempt+1==mirrors) throw failure;
                    }
                }
            }
        }
    }

    static void verify(File archive,long bytes,String sha) throws IOException {
        if (bytes<=0 || bytes>MAX_SIZE || archive.length()!=bytes) throw new IOException("Pack size");
        MessageDigest hash=sha256();
        byte[] buf=new byte[16384];
        try (InputStream in=new FileInputStream(archive)) {
            int n;
            while ((n=in.read(buf))!=-1) {
                interrupted();
                hash.update(buf,0,n);
            }
        }
        checkDigest(hash,sha);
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
