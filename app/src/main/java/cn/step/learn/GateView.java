package cn.step.learn;

import android.content.*;
import android.os.Build;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.util.*;

import static cn.step.learn.Ui.*;
import static cn.step.learn.Round.Phase.*;

/** Identical lesson for manual practice and the user-activated accessibility overlay. */
final class GateView extends FrameLayout {
    private final Ui u;
    private final String pkg, label;
    private final Runnable onPass, onQuit;
    private final boolean review;
    private final Round round;
    private TextToSpeech voice;
    private boolean ready, closed;
    private String toRead;
    private final boolean canSpeak;
    private int version;

    GateView(Context c, String pkg, Runnable onPass, Runnable onQuit) {
        this(c,pkg,onPass,onQuit,false);
    }
    GateView(Context c, String pkg, Runnable onPass, Runnable onQuit, boolean review) {
        super(c);
        u = new Ui(c);
        this.pkg = pkg;
        this.label = pkg == null ? (review ? "错题复习" : "自由练习") : Store.label(c,pkg);
        this.onPass = onPass;
        this.onQuit = onQuit;
        this.review = review;
        this.round = Store.start(c,review);
        canSpeak = !c.getPackageManager().queryIntentServices(new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),0).isEmpty();
        setBackgroundColor(BG);
        if (pkg != null && Build.VERSION.SDK_INT >= 30) {
            setOnApplyWindowInsetsListener((v,w)->{
                android.graphics.Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                setPadding(i.left,i.top,i.right,i.bottom);return w;
            });
        }
        render();
    }
    void dispose() {
        closed = true;
        if (voice != null) { voice.stop(); voice.shutdown(); voice=null; }
    }
    void exit() { if (!closed) onQuit.run(); }

    private void read(String term) {
        if (closed) return;
        toRead = term;
        if (voice != null) {
            if (ready) pronounce();
            return;
        }
        voice = new TextToSpeech(getContext().getApplicationContext(),status->post(()->{
            if (closed || voice == null) return;
            if (status == TextToSpeech.SUCCESS) {
                voice.setLanguage(Locale.US);
                Set<Voice> installed = voice.getVoices();
                Voice selected=null;
                if (installed != null) for (Voice candidate : installed) {
                    if (candidate.isNetworkConnectionRequired() || !candidate.getLocale().getLanguage().equals("en")
                        || candidate.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                    selected=candidate;
                    if (Locale.US.equals(candidate.getLocale())) break;
                }
                if (selected != null && voice.setVoice(selected)==TextToSpeech.SUCCESS) {
                    ready=true; pronounce(); return;
                }
            }
            voice.shutdown(); voice=null;
            Toast.makeText(getContext(),"手机上没有可用的离线英语语音包",Toast.LENGTH_SHORT).show();
        }));
    }
    private void pronounce() {
        if (toRead!=null && voice.speak(toRead,TextToSpeech.QUEUE_FLUSH,null,"word")==TextToSpeech.ERROR)
            Toast.makeText(getContext(),"无法播放发音",Toast.LENGTH_SHORT).show();
    }
    private Runnable action(Runnable callback) {
        int current = version;
        return ()->{ if (current==version && !closed) callback.run(); };
    }
    private void advance() {
        round.advance();
        if (round.phase()==COMPLETE) Store.complete(getContext(),round,review);
        render();
    }
    private void render() {
        version++;
        toRead=null;
        if (voice!=null && ready) voice.stop();
        LinearLayout page = u.col();
        u.mount(this,page);
        LinearLayout header = u.add(page,u.pad(u.row(),20,10),5);
        if (pkg!=null) {
            u.add(header,u.appIcon(pkg),30,30,0,0); u.gap(header,9);
        } else {
            u.glyph(header,review?"notes":"book",GREEN,23);u.gap(header,9);
        }
        u.flex(header,u.single(u.text(pkg==null ? label : (round.phase()==COMPLETE ? label : "打开 "+label+" 前"),16,INK,true)));
        u.gap(header,8);
        if (round.phase()!=COMPLETE) {
            TextView close = u.fit(header,u.pad(u.center(u.text(pkg==null?"退出练习":"返回桌面",14,MUTED,true)),13,11));
            u.tap(close,WHITE,24,this::exit);
        }
        LinearLayout body = u.scroll(page);
        LinearLayout footer = u.footer(page);
        if (round.phase()==COMPLETE) { success(body,footer); return; }

        boolean studying = round.phase()==STUDY;
        int size=round.cards.size();
        int step = studying ? round.studiedIndex()+1 : round.passed();
        if (round.phase()==FEEDBACK && round.correct()) step++;
        LinearLayout line = u.add(body,u.row(),17);
        u.flex(line,u.text(studying ? "先学一下" : "小测验",25,INK,true));
        u.fit(line,u.text((studying ? "学习  " : "答对  ")+step+" / "+size,14,GREEN,true));
        LinearLayout progress = u.add(body,u.row(),13);
        for (int i=0; i<size; i++) {
            if (i>0) u.gap(progress,5);
            View bar = u.add(progress,new View(getContext()),0,6,1,0);
            bar.setBackground(u.box(i<step?GREEN:0xffdce3dc,6));
        }
        if (studying) study(body,footer);
        else quiz(body,footer);
    }
    private TextView word(String term, int maxSize) {
        TextView t = u.center(u.text(term,maxSize,INK,true));
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(16,maxSize,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return t;
    }

    private void study(LinearLayout body,LinearLayout footer) {
        Round.Card item=round.current();
        boolean last = round.studiedIndex()+1 == round.cards.size();
        u.add(body,u.text("记住每个词的含义，学完后全部答对即可通过。",14,MUTED,false),15);
        LinearLayout card = u.add(body,u.pad(u.col(),20,22),22);
        card.setBackground(u.box(WHITE,26,0xffe8ece6));
        LinearLayout top=u.add(card,u.row(),0);
        u.fit(top,u.chip(Store.topicName(item.topic),GREEN,MINT));
        u.flex(top,new Space(getContext()));
        if (!item.translation.isEmpty() && canSpeak) {
            View play=u.add(top,u.tile("audio",GREEN,BG),44,44,0,0);
            play.setContentDescription("播放发音");u.tap(play,BG,13,()->read(item.term));
        }
        u.add(card,word(item.term,44),MATCH,68,0,31);
        u.add(card,u.center(u.text(item.meaning,21,GREEN,true)),9);
        LinearLayout sentence = u.add(card,u.pad(u.col(),16,17),37);
        sentence.setBackground(u.box(0xfffff6d9,18));
        u.add(sentence,u.text("例句",13,0xff926020,true),0);
        u.add(sentence,u.text(item.example,17,INK,true),9).setLineSpacing(u.d(3),1);
        if (!item.translation.isEmpty())
            u.add(sentence,u.text(item.translation,14,MUTED,false),8).setLineSpacing(u.d(2),1);
        LinearLayout actions=u.add(footer,u.row(),0);
        if (round.studiedIndex()>0) {
            TextView prev = u.fit(actions,u.pad(u.center(u.text("上一个",16,GREEN,true)),20,16));
            prev.setMinHeight(u.d(56));
            u.tap(prev,MINT,19,action(()->{round.previous();render();}));u.gap(actions,12);
        }
        u.flex(actions,u.button(last?"开始测验":"下一个",action(this::advance)));
    }
    private void quiz(LinearLayout body,LinearLayout footer) {
        Round.Card item=round.current();
        boolean answered = round.phase()==FEEDBACK;
        LinearLayout question = u.add(body,u.pad(u.col(),12,18),22);
        question.setBackground(u.box(SUN,23));
        u.add(question,u.center(u.text("选择正确的含义",14,0xff5b4e29,true)),0);
        u.add(question,word(item.term,36),MATCH,55,0,3);
        u.gap(body,10);
        int i=0;
        for(String option : round.options()) {
            boolean correct = answered && option.equals(item.meaning);
            boolean wrong = answered && !correct && option.equals(round.answer());
            int ink = correct ? GREEN : wrong ? RED : INK;
            int fill = correct ? MINT : wrong ? PINK : WHITE;
            LinearLayout row = u.add(body,u.pad(u.row(),15,13),11);
            row.setMinimumHeight(u.d(62));
            row.setBackground(u.box(fill,19,correct||wrong?ink:SOFT));
            TextView code = u.add(row,u.center(u.text(String.valueOf((char)('A'+i++)),15,correct||wrong?WHITE:MUTED,true)),32,32,0,0);
            code.setBackground(u.box(correct||wrong?ink:BG,11));
            u.gap(row,14);
            u.flex(row,u.text(option,17,ink,true));
            if (correct || wrong) u.glyph(row,correct?"check":"x",ink,22);
            if (!answered) u.tap(row,fill,19,action(()->{
                round.submit(option);
                if (!round.correct()) Store.mark(getContext(),item.term);
                render();
            }));
        }
        if (answered) {
            boolean good = round.correct();
            boolean done = good && round.passed()+1==round.cards.size();
            boolean again = !good && round.passed()+1==round.cards.size();
            u.add(footer,u.center(u.text(good ? "答对了！" : "正确答案是「"+item.meaning+"」，稍后再试。",15,good ? GREEN:RED,true)),0);
            u.add(footer,u.button(done ? "查看结果" : again ? "再试一次" : "下一题",action(this::advance)),12);
        } else {
            u.add(footer,u.center(u.text("全部答对即可通过，错题会再考一次。",14,MUTED,false)),0);
        }
    }
    private void success(LinearLayout body,LinearLayout footer) {
        body.setGravity(Gravity.CENTER);
        ImageView art = new ImageView(getContext()); art.setImageResource(R.drawable.reader);
        u.add(body,art,232,200,0,0);
        u.add(body,u.center(u.text("测验通过！",30,INK,true)),20);
        int n = round.cards.size();
        u.add(body,u.center(u.text("已答对全部 "+n+" 题",17,GREEN,true)),14);
        String summary = review ? "本轮移除 "+(n-round.missed.size())+" 个错题" :
                round.missed.isEmpty() ? "全部一次答对" : "已将 "+round.missed.size()+" 个词收进错题本";
        u.add(body,u.center(u.text(summary,15,MUTED,false)),10);
        if (pkg!=null) {
            int min=Store.minutes(getContext());
            u.add(footer,u.center(u.text(min==0?"离开后再次打开需要重新学习":"通过后 "+min+" 分钟内，该应用免测",14,MUTED,false)),0);
        }
        TextView forward = u.add(footer,u.button(pkg==null ? (review?"返回错题本":"完成练习") : "继续使用 "+label,action(onPass)),12);
        u.single(forward);
    }
}
