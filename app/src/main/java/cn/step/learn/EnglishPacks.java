package cn.step.learn;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.zip.CRC32;

/** The bundled catalog works offline, and only a manual download makes a network request. */
final class EnglishPacks {
    static final String CORE="core";
    private static final Map<String,Pack> catalog=new LinkedHashMap<>();
    private static final Map<Long,String> oldTerms=new HashMap<>();

    static final class Pack {
        final String id,title,group,hint,sha;
        final int count,size;
        final File dir;
        private Lesson loaded;
        private boolean broken;

        Pack(Context c,JSONObject row) throws JSONException {
            id=row.getString("id");
            title=row.getString("title");
            group=row.getString("group");
            hint=row.getString("hint");
            count=row.getInt("count");
            size=row.optInt("size");
            sha=row.optString("sha256");
            if (!id.matches("[a-z0-9]+") || count<10 || (!builtIn() &&
                    (size<1 || size>PackFiles.MAX_SIZE || !sha.matches("[a-f0-9]{64}"))))
                throw new JSONException("Invalid pack");
            dir=builtIn()?null:new File(new File(c.getFilesDir(),"english"),stem());
        }
        boolean builtIn() { return CORE.equals(id); }
        String stem() { return builtIn() ? id : id+"-"+sha.substring(0,16); }
        String sizeText() {
            return size<1048576 ? (size+1023)/1024+" KB" : String.format(Locale.ROOT,"%.1f MB",size/1048576.0);
        }
        synchronized boolean present() { return builtIn() || (!broken && PackFiles.ready(dir)); }
        synchronized boolean remove() {
            if (builtIn()) return false;
            loaded=null;
            return PackFiles.remove(dir);
        }
        synchronized Lesson lesson(Context c) {
            if (loaded!=null) return loaded;
            if (!present()) return null;
            try { return loaded=new Lesson(c,this,dir); }
            catch (IOException | RuntimeException bad) {
                if (builtIn()) throw new IllegalStateException("Invalid core",bad);
                broken=true;
                return null;
            }
        }
    }

    private static InputStream stream(Context c,File dir,String name) throws IOException {
        return dir==null ? c.getAssets().open(name) : new FileInputStream(new File(dir,name));
    }
    private static BufferedReader reader(Context c,File dir,String name) throws IOException {
        return new BufferedReader(new InputStreamReader(stream(c,dir,name),StandardCharsets.UTF_8));
    }
    private static JSONArray json(Context c,File dir,String file) throws IOException,JSONException {
        try (BufferedReader in=reader(c,dir,file)) {
            StringBuilder s=new StringBuilder();
            String line;
            while ((line=in.readLine())!=null) s.append(line);
            return new JSONArray(s.toString());
        }
    }

    static synchronized Collection<Pack> all(Context c) {
        if (catalog.isEmpty()) {
            try {
                JSONArray data=json(c,null,"catalog.json");
                for (int i=0;i<data.length();i++) {
                    JSONObject row=data.getJSONObject(i);
                    Pack pack=new Pack(c,row);
                    catalog.put(pack.id,pack);
                    JSONArray legacy=row.optJSONArray("legacy");
                    if (legacy!=null) for (int j=0;j<legacy.length();j++)
                        oldTerms.put(legacy.getLong(j),pack.id);
                }
            } catch (IOException | JSONException e) { throw new IllegalStateException("Invalid catalog",e); }
        }
        return Collections.unmodifiableCollection(catalog.values());
    }

    static Pack get(Context c,String id) {
        all(c);
        Pack pack=catalog.get(id);
        return pack!=null ? pack : catalog.get(CORE);
    }

    static String oldTopic(Context c,String text) {
        all(c);
        CRC32 key=new CRC32();
        key.update(text.getBytes(StandardCharsets.UTF_8));
        return oldTerms.get(key.getValue());
    }

    static final class Lesson {
        final List<Round.Card> cards;
        final Map<String,long[]> sounds=new HashMap<>();
        Lesson(Context c,Pack pack,File dir) throws IOException {
            long size;
            if (dir==null) {
                try (AssetFileDescriptor afd=c.getAssets().openFd("speech.ogg")) { size=afd.getLength(); }
            } else size=new File(dir,"speech.ogg").length();
            long offset=0;
            try (BufferedReader in=reader(c,dir,"speech.tsv")) {
                String line;
                while ((line=in.readLine())!=null) {
                    String[] part=line.split("\t",3);
                    if (part.length!=3 || Long.parseLong(part[0])!=offset) throw new IOException("Index");
                    long length=Long.parseLong(part[1]);
                    if (length<1 || length>size-offset || sounds.put(part[2],new long[]{offset,length})!=null)
                        throw new IOException("Invalid speech range");
                    offset+=length;
                }
            } catch (NumberFormatException bad) { throw new IOException("Index",bad); }
            if (offset!=size) throw new IOException("Audio length");
            List<Round.Card> items=new ArrayList<>();
            Set<String> seen=new HashSet<>();
            try {
                JSONArray rows=json(c,dir,"content.json");
                if (rows.length()!=pack.count) throw new IOException("Count");
                for (int i=0;i<rows.length();i++) {
                    JSONObject row=rows.getJSONObject(i);
                    Round.Card card=new Round.Card(row.getString("topic"),row.getString("term"),
                            row.getString("meaning"),row.getString("example"),row.getString("translation"),
                            row.getString("pos"),row.optString("cue",row.optString("collocation")),
                            row.optString("cueZh",row.optString("gloss")),row.optString("excludeGroup"),
                            row.getString("ipa"));
                    if (!pack.id.equals(card.topic) || !seen.add(card.term) || card.ipa.isEmpty()
                            || card.meaning.isEmpty() || card.termAt()<0 || !sounds.containsKey(card.term)
                            || !sounds.containsKey(card.example) || (card.dialogue() && !sounds.containsKey(card.context)))
                        throw new IOException("Card mismatch");
                    items.add(card);
                }
            } catch (JSONException e) { throw new IOException("Invalid cards",e); }
            cards=Collections.unmodifiableList(items);
        }
    }

    static void play(Context c,String id,String text,MediaPlayer player) throws IOException {
        Pack pack=get(c,id);
        Lesson lesson=pack.lesson(c);
        long[] range=lesson==null ? null : lesson.sounds.get(text);
        if (range==null) throw new IOException("Missing audio");
        if (pack.builtIn()) {
            try (AssetFileDescriptor file=c.getAssets().openFd("speech.ogg")) {
                player.setDataSource(file.getFileDescriptor(),file.getStartOffset()+range[0],range[1]);
            }
        } else {
            try (FileInputStream in=new FileInputStream(new File(pack.dir,"speech.ogg"))) {
                player.setDataSource(in.getFD(),range[0],range[1]);
            }
        }
    }

    // One writer for all packs, even if an activity is recreated during cancellation.
    static void download(Context c,Pack pack,IntConsumer percent) throws IOException {
        synchronized (DOWNLOAD_LOCK) {
            if (pack.present() && pack.lesson(c)!=null) return;
            if (pack.builtIn()) throw new IOException("Core is bundled");
            File parent=pack.dir.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Storage unavailable");
            File[] leftovers=parent.listFiles((f,n)->n.startsWith("partial-"));
            if (leftovers!=null) for (File item:leftovers) {
                if (item.isDirectory()) PackFiles.remove(item); else item.delete();
            }
            if (pack.dir.exists() && !pack.remove()) throw new IOException("Cannot replace damaged pack");
            IOException last=null;
            for (String source:UpdateSources.packs(pack.stem()+".zip")) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                File tmp=File.createTempFile("partial-",".zip",parent);
                try {
                    try (OutputStream out=new FileOutputStream(tmp)) {
                        UpdateClient.transfer(source,out,pack.size,percent);
                    }
                    PackFiles.install(tmp,pack.size,pack.sha,pack.dir,dir->new Lesson(c,pack,dir));
                    synchronized (pack) { pack.broken=false; pack.loaded=null; }
                    return;
                } catch (IOException e) { last=e; }
                finally { tmp.delete(); }
            }
            throw new IOException("No available mirror",last);
        }
    }
    private static final Object DOWNLOAD_LOCK=new Object();
}
