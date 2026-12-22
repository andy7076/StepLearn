package cn.step.learn;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.*;

public class PackTest {
    private static String sha(File f) throws Exception {
        return sha(Files.readAllBytes(f.toPath()));
    }
    private static String sha(byte[] contents) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
    }
    private static void checkRetry(File dir) throws Exception {
        byte[] one=new byte[PackFiles.PART_SIZE];
        byte[] two={1,2,3,4};
        File file=new File(dir,"retried.zip");
        int[] calls={0,0}, progress={0};
        PackFiles.fetch(file,"exam",one.length+two.length,new String[]{sha(one),sha(two)},3,n->progress[0]=n,
                (name,mirror,out,length,notify)->{
                    if (name.equals("exam-1.bin")) {
                        calls[0]++;
                        assert length==one.length && mirror==0;
                        out.write(one);
                    } else {
                        calls[1]++;
                        assert name.equals("exam-2.bin") && length==two.length;
                        if (mirror==0) {
                            out.write(7);
                            throw new IOException("Interrupted network");
                        }
                        out.write(mirror==1?new byte[4]:two);
                    }
                    notify.accept(100);
                });
        assert calls[0]==1 && calls[1]==3 && progress[0]==100;
        assert file.length()==one.length+two.length;
        try (InputStream in=new FileInputStream(file)) {
            in.skipNBytes(one.length);
            assert java.util.Arrays.equals(in.readAllBytes(),two);
        }
        try {
            PackFiles.fetch(file,"short",two.length,new String[]{sha(two)},2,n->{},
                    (name,mirror,out,length,notify)->out.write(0));
            throw new AssertionError("Incomplete data accepted");
        } catch (IOException expected) { /* last mirror failed */ }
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
        assert PackFiles.expandedPosition(93,120)==93;
        assert PackFiles.expandedPosition(240,120)==120;
        assert PackFiles.expandedPosition(-1,120)==0;
        assert PackFiles.partName("sample",PackFiles.PART_SIZE,0).equals("sample.zip");
        assert PackFiles.partName("sample",PackFiles.PART_SIZE+1,PackFiles.PART_SIZE).equals("sample-2.bin");
        File dir=Files.createTempDirectory(Path.of(args[0]),"decks").toFile();
        checkRetry(dir);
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
        int split=0;
        for (File first:new File("docs/packs").listFiles((f,n)->n.endsWith("-1.bin"))) {
            String stem=first.getName().replace("-1.bin","");
            File archive=new File(dir,stem+".zip");
            try (OutputStream stream=new BufferedOutputStream(new FileOutputStream(archive))) {
                int i=0;
                while (true) {
                    File part=new File(first.getParentFile(),PackFiles.partName(stem,PackFiles.MAX_SIZE,i));
                    if (!part.exists()) break;
                    assert part.length()>0 && part.length()<=PackFiles.PART_SIZE;
                    Files.copy(part.toPath(),stream);
                    i+=PackFiles.PART_SIZE;
                }
            }
            String digest=sha(archive);
            assert archive.length()>PackFiles.PART_SIZE && stem.endsWith("-"+digest.substring(0,16));
            PackFiles.install(archive,archive.length(),digest,dest,f->{assert PackFiles.ready(f);});
            assert PackFiles.remove(dest);
            split++;
        }
        File bad=new File(dir,"bad.zip");
        for (String name:new String[]{"../escape","content.json"}) {
            try (ZipOutputStream out=new ZipOutputStream(new FileOutputStream(bad))) {
                out.putNextEntry(new ZipEntry(name));
                out.write(new byte[4*1024*1024+1]);
            }
            reject(bad,sha(bad),dest,f->{throw new AssertionError();});
            assert !new File(dir,"escape").exists();
        }
        Thread.currentThread().interrupt();
        try { reject(packs[0],sha(packs[0]),dest,f->{throw new AssertionError();}); }
        finally { Thread.interrupted(); }
        System.out.println("PASS: "+packs.length+" ZIPs, "+split+" split packs, invalid hashes, cancellation, rollback and extraction limits");
    }
}
