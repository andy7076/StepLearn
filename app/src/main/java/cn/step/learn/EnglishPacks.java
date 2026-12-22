package cn.step.learn;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.util.JsonReader;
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
        final int count,size,previousCount;
        final String[] hashes;
        final File dir,previousDir;
        private Lesson loaded;
        private boolean broken,previousBroken;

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
            JSONArray hashesJson=row.optJSONArray("parts");
            hashes=hashesJson==null?new String[]{sha}:new String[hashesJson.length()];
            if (hashesJson!=null) for (int i=0;i<hashes.length;i++) hashes[i]=hashesJson.getString(i);
            JSONObject prior=row.optJSONObject("previous");
            previousCount=prior==null?0:prior.getInt("count");
            if (prior!=null && (builtIn() || previousCount<=0 || previousCount>=count ||
                    !prior.getString("sha256").matches("[a-f0-9]{64}"))) throw new JSONException("Invalid prefix");
            previousDir=prior==null?null:new File(dir.getParentFile(),
                    id+"-"+prior.getString("sha256").substring(0,16));
        }
        boolean builtIn() { return CORE.equals(id); }
        String stem() { return builtIn() ? id : id+"-"+sha.substring(0,16); }
        String sizeText() {
            return size<1048576 ? (size+1023)/1024+" KB" : String.format(Locale.ROOT,"%.1f MB",size/1048576.0);
        }
        synchronized boolean latest() { return builtIn() || (!broken && PackFiles.ready(dir)); }
        synchronized boolean hasUpdate() {
            return previousDir!=null && !latest() && !previousBroken && PackFiles.ready(previousDir);
        }
        synchronized boolean present() { return latest() || hasUpdate(); }
        synchronized int localCount() { return hasUpdate()?previousCount:count; }
        synchronized boolean remove() {
            if (builtIn()) return false;
            loaded=null;
            return (previousDir==null || PackFiles.remove(previousDir)) && PackFiles.remove(dir);
        }
        synchronized Lesson lesson(Context c) {
            if (loaded!=null) return loaded;
            if (latest()) {
                try { return loaded=new Lesson(c,this,dir,count); }
                catch (IOException | RuntimeException bad) {
                    if (builtIn()) throw new IllegalStateException("Invalid core",bad);
                    broken=true;
                }
            }
            if (hasUpdate()) {
                try { return loaded=new Lesson(c,this,previousDir,previousCount); }
                catch (IOException | RuntimeException bad) { previousBroken=true; }
            }
            return null;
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
        final File audioDir;
        Lesson(Context c,Pack pack,File dir,int expected) throws IOException {
            // Validation may read a temporary directory. Playback starts after its atomic move.
            audioDir=expected==pack.previousCount?pack.previousDir:pack.dir;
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
            List<Round.Card> items=new ArrayList<>(expected);
            Set<String> seen=new HashSet<>();
            // Stream the larger decks without retaining the JSON tree or the full document.
            try (JsonReader rows=new JsonReader(reader(c,dir,"content.json"))) {
                rows.beginArray();
                while (rows.hasNext()) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    JSONObject row=new JSONObject();
                    rows.beginObject();
                    while (rows.hasNext()) row.put(rows.nextName(),rows.nextString());
                    rows.endObject();
                    Round.Card card=new Round.Card(row.getString("topic"),row.getString("term"),
                            row.getString("meaning"),row.optString("example"),row.optString("translation"),
                            row.getString("pos"),row.optString("cue",row.optString("collocation")),
                            row.optString("cueZh",row.optString("gloss")),row.optString("excludeGroup"),
                            row.getString("ipa"),row.optString("forms"));
                    if (!pack.id.equals(card.topic) || !seen.add(card.term.toLowerCase(Locale.ROOT))
                            || card.ipa.isEmpty() || card.term.isEmpty() || !card.english()
                            || card.meaning.isEmpty() || !sounds.containsKey(card.term)
                            || card.example.isEmpty()!=card.translation.isEmpty()
                            || (!card.example.isEmpty() && (card.termAt()<0 || !sounds.containsKey(card.example)))
                            || (card.dialogue() && (card.example.isEmpty() || !sounds.containsKey(card.context))))
                        throw new IOException("Card mismatch");
                    items.add(card);
                }
                rows.endArray();
                if (items.size()!=expected) throw new IOException("Count");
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
            try (FileInputStream in=new FileInputStream(new File(lesson.audioDir,"speech.ogg"))) {
                player.setDataSource(in.getFD(),range[0],range[1]);
            }
        }
    }

    // One writer for all packs, even if an activity is recreated during cancellation.
    static void download(Context c,Pack pack,IntConsumer percent) throws IOException {
        synchronized (DOWNLOAD_LOCK) {
            if (pack.latest() && pack.lesson(c)!=null && pack.latest()) return;
            if (pack.builtIn()) throw new IOException("Core is bundled");
            File parent=pack.dir.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Storage unavailable");
            File[] leftovers=parent.listFiles((f,n)->n.startsWith("partial-"));
            if (leftovers!=null) for (File item:leftovers) {
                if (item.isDirectory()) PackFiles.remove(item); else item.delete();
            }
            if (pack.dir.exists() && !PackFiles.remove(pack.dir)) throw new IOException("Cannot replace damaged pack");
            File tmp=File.createTempFile("partial-",".zip",parent);
            try {
                PackFiles.fetch(tmp,pack.stem(),pack.size,pack.hashes,UpdateSources.packs("").length,percent,
                        (file,mirror,out,size,progress)->UpdateClient.transfer(
                                UpdateSources.packs(file)[mirror],out,size,progress));
                Lesson[] checked=new Lesson[1];
                PackFiles.install(tmp,pack.size,pack.sha,pack.dir,dir->checked[0]=new Lesson(c,pack,dir,pack.count));
                synchronized (pack) {
                    pack.broken=false;
                    pack.loaded=checked[0];
                    if (pack.previousDir!=null) PackFiles.remove(pack.previousDir);
                }
            } finally { tmp.delete(); }
        }
    }
    private static final Object DOWNLOAD_LOCK=new Object();
}
