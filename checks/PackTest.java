package cn.step.learn;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.*;

public class PackTest {
    private static String sha(File f) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath())));
    }
    private static void reject(File zip,String hash,File dest,PackFiles.Validator validate) throws Exception {
        try {
            PackFiles.install(zip,zip.length(),hash,dest,validate);
            throw new AssertionError("Unverified pack installed");
        } catch (IOException expected) { /* no partial deck */ }
        assert !dest.exists();
        assert dest.getParentFile().listFiles((f,n)->n.startsWith("partial-")).length==0;
    }

    public static void main(String[] args) throws Exception {
        File dir=Files.createTempDirectory(Path.of(args[0]),"decks").toFile();
        File dest=new File(dir,"installed");
        File[] packs=new File("docs/packs").listFiles((f,n)->n.endsWith(".zip"));
        assert packs!=null && packs.length>=24;
        for (File zip:packs) {
            String digest=sha(zip);
            assert zip.getName().endsWith("-"+digest.substring(0,16)+".zip");
            reject(zip,"0".repeat(64),dest,f->{throw new AssertionError();});
            reject(zip,digest,dest,f->{throw new IOException("bad metadata");});
            PackFiles.install(zip,zip.length(),digest,dest,f->{assert PackFiles.ready(f);});
            assert PackFiles.ready(dest);
            assert PackFiles.remove(dest);
        }
        File bad=new File(dir,"bad.zip");
        for (String name:new String[]{"../escape","content.json"}) {
            try (ZipOutputStream out=new ZipOutputStream(new FileOutputStream(bad))) {
                out.putNextEntry(new ZipEntry(name));
                out.write(new byte[600*1024]);
            }
            reject(bad,sha(bad),dest,f->{throw new AssertionError();});
            assert !new File(dir,"escape").exists();
        }
        Thread.currentThread().interrupt();
        try { reject(packs[0],sha(packs[0]),dest,f->{throw new AssertionError();}); }
        finally { Thread.interrupted(); }
        System.out.println("PASS: "+packs.length+" packs, invalid hashes, cancellation, rollback and extraction limits");
    }
}
