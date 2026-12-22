package cn.step.learn;

import android.content.*;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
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
    private final LessonAudio audio;
    private final LessonFocus focus;
    private TextView audioStatus;
    private TextView exitStatus;
    private Runnable unregisterBack;
    private Runnable visible;
    private boolean closed;
    private int version;
    private Paint barPaint;

    GateView(Context c, String pkg, Runnable onPass, Runnable onQuit) {
        this(c,pkg,onPass,onQuit,false);
    }
    GateView(Context c, String pkg, Runnable onPass, Runnable onQuit, boolean review) {
        super(c);
        u = new Ui(c);
        this.pkg = pkg;
        audio = new LessonAudio(c,this::showAudioStatus);
        focus = pkg == null ? null : new LessonFocus(c,audio::stop);
        if (focus != null) focus.start();
        this.label = pkg == null ? (review ? "错题复习" : "自由练习") : Store.label(c,pkg);
        this.onPass = onPass;
        this.onQuit = onQuit;
        this.review = review;
        this.round = Store.start(c,review);
        setBackgroundColor(BG);
        if (pkg != null && Build.VERSION.SDK_INT >= 30) {
            setOnApplyWindowInsetsListener((v,w)->{
                android.graphics.Insets i = w.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                setPadding(i.left,i.top,i.right,i.bottom);return w;
            });
        }
        render();
    }
    void drawBehindBars() {
        barPaint = new Paint();
        barPaint.setColor(GateBackdrop.BAR);
        setWillNotDraw(false);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (barPaint == null) return;
        canvas.drawRect(0,0,getWidth(),getPaddingTop(),barPaint);
        canvas.drawRect(0,getHeight()-getPaddingBottom(),getWidth(),getHeight(),barPaint);
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        hideStatusBar(this);
        if (pkg != null && Build.VERSION.SDK_INT >= 33) {
            android.window.OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
            if (dispatcher != null) {
                android.window.OnBackInvokedCallback back = this::exit;
                dispatcher.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
                unregisterBack = () -> dispatcher.unregisterOnBackInvokedCallback(back);
            }
        }
    }

    // Immersive only for the lesson. Keep navigation, transient bars and system
    // gestures available. Never alter another app's window or system policy.
    static void hideStatusBar(View view) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = view.getWindowInsetsController();
            if (bars != null) {
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(WindowInsets.Type.statusBars());
            }
        } else {
            view.setSystemUiVisibility(view.getSystemUiVisibility() | SYSTEM_UI_FLAG_FULLSCREEN
                    | SYSTEM_UI_FLAG_IMMERSIVE_STICKY | SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    void exitFailed() {
        if (!closed && exitStatus != null) exitStatus.setVisibility(VISIBLE);
    }

    void whenVisible(Runnable callback) {
        visible = callback;
        post(this::confirmVisible);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && visible != null) post(this::confirmVisible);
    }

    private void confirmVisible() {
        if (visible==null || closed || !isShown() || !hasWindowFocus()
                || getWindowVisibility()!=VISIBLE || getWidth()==0 || getHeight()==0) return;
        Runnable callback = visible;
        visible = null;
        callback.run();
    }

    @Override protected void onDetachedFromWindow() {
        if (focus != null) focus.close();
        audio.stop();
        if (unregisterBack != null) {
            unregisterBack.run();
            unregisterBack = null;
        }
        super.onDetachedFromWindow();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (pkg != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) exit();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    void dispose() { dispose(false); }

    void dispose(boolean leavingApp) {
        closed = true;
        visible = null;
        audio.close();
        if (focus != null) focus.close(leavingApp);
    }

    void exit() { if (!closed) onQuit.run(); }

    private void showAudioStatus(String message) {
        if (closed || audioStatus == null) return;
        audioStatus.setTextColor(message.startsWith("正在") ? GREEN : RED);
        audioStatus.setText(message);
        audioStatus.setVisibility(message.isEmpty() ? GONE : VISIBLE);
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
        audio.stop();
        audioStatus = null;
        LinearLayout page = u.mount(this);
        LinearLayout header = u.add(page,u.pad(u.row(),20,10),5);
        if (pkg!=null) {
            u.add(header,u.appIcon(pkg),30,30,0,0); u.gap(header,9);
        } else {
            u.glyph(header,review?"notes":"book",GREEN,23);u.gap(header,9);
        }
        u.flex(header,u.single(u.text(pkg==null ? label : (round.phase()==COMPLETE ? label : "打开 "+label+" 前"),16,INK,true)));
        u.gap(header,8);
        if (round.phase()!=COMPLETE) {
            TextView close = u.fit(header,u.pad(u.center(u.text(pkg==null?"退出练习":getContext() instanceof StudyLaunchActivity?"取消打开":"返回桌面",14,MUTED,true)),13,11));
            close.setMinHeight(u.d(48));
            u.tap(close,WHITE,24,this::exit);
        }
        if (pkg != null && !(getContext() instanceof StudyLaunchActivity)) {
            exitStatus = u.add(page,u.center(u.text("未能切到桌面，请使用系统主页键或上滑回桌面。",14,RED,false)),0);
            exitStatus.setVisibility(GONE);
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
        t.setMaxLines(term.length()>17?2:1);
        t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        t.setAutoSizeTextTypeUniformWithConfiguration(16,maxSize,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return t;
    }

    private void speakButton(LinearLayout row,String what,String text,int size,int color) {
        View play=u.add(row,u.tile("audio",GREEN,color),size,size,0,0);
        play.setContentDescription("朗读"+what);
        u.tap(play,color,13,action(() -> audio.play(text)));
    }
    private void pronunciation(LinearLayout parent, Round.Card item) {
        if (item.ipa.isEmpty()) return;
        TextView ipa = u.center(u.text("美式  /"+item.ipa+"/",16,MUTED,false));
        ipa.setIncludeFontPadding(true);
        ipa.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        u.add(parent,ipa,2);
    }
    private TextView example(Round.Card item) {
        TextView t=u.text(item.example,17,INK,false);
        int start=item.termAt();
        if (start>=0) {
            int end=start+item.term.length();
            SpannableString sentence=new SpannableString(item.example);
            sentence.setSpan(new ForegroundColorSpan(GREEN),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sentence.setSpan(new StyleSpan(android.graphics.Typeface.BOLD),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setText(sentence);
        }
        t.setLineSpacing(u.d(3),1);
        return t;
    }

    private void study(LinearLayout body,LinearLayout footer) {
        Round.Card item=round.current();
        boolean last = round.studiedIndex()+1 == round.cards.size();
        boolean english=item.english();
        String hint=english && Store.quizMode(getContext())!=Round.MEANING ?
                "留意单词在句子里的用法。" : "记住每个词的含义，学完后全部答对即可通过。";
        if (item.dialogue()) hint="读一遍对话，想想你会怎么回应。";
        u.add(body,u.text(hint,14,MUTED,false),14);
        LinearLayout card = u.add(body,u.pad(u.col(),18,17),16);
        card.setBackground(u.box(WHITE,26,0xffe8ece6));
        LinearLayout top=u.add(card,u.row(),0);
        u.fit(top,u.chip(Store.topicName(item.topic),GREEN,MINT));
        u.flex(top,new Space(getContext()));
        if (english) speakButton(top,item.dialogue()?"短语":"单词",item.term,44,BG);
        u.add(card,word(item.term,42),MATCH,item.term.length()>17?76:60,0,english?8:25);
        pronunciation(card,item);
        u.add(card,u.center(u.text((english && !item.dialogue()?item.pos+"  ":"")+item.meaning,20,GREEN,true)),5);
        if (english) {
            LinearLayout pair=u.add(card,u.pad(u.row(),5,0),19);
            u.fit(pair,u.text(item.dialogue()?"对方":"搭配",13,MUTED,true));
            u.gap(pair,12);
            LinearLayout phrase=u.flex(pair,u.col());
            u.add(phrase,u.text(item.context,16,INK,true),0);
            u.add(phrase,u.text(item.contextZh,14,MUTED,false),4);
            if (item.dialogue()) speakButton(pair,"对方的话",item.context,36,BG);
        }
        LinearLayout sentence = u.add(card,u.pad(u.col(),15,13),english?16:32);
        sentence.setBackground(u.box(0xfffff6d9,18));
        LinearLayout label=u.add(sentence,u.row(),0);
        u.flex(label,u.text(item.dialogue()?"回应":"例句",13,0xff855412,true));
        if (english) speakButton(label,item.dialogue()?"回应":"例句",item.example,38,0xfffff6d9);
        u.add(sentence,example(item),english?3:9);
        if (!item.translation.isEmpty())
            u.add(sentence,u.text(item.translation,14,MUTED,false),8).setLineSpacing(u.d(2),1);
        if (english) {
            audioStatus = u.add(footer,u.pad(u.center(u.text("",14,GREEN,true)),0,6),0);
            audioStatus.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            audioStatus.setVisibility(GONE);
        }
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
        boolean cloze=round.cloze();
        String solution=round.solution();
        LinearLayout question=u.add(body,u.pad(u.col(),15,14),16);
        question.setBackground(u.box(SUN,23));
        if (cloze) {
            String clue = item.dialogue() ? "补全回应  ·  "+item.meaning :
                    "补全例句  ·  "+item.pos+"  "+item.meaning;
            u.add(question,u.center(u.text(clue,14,0xff5b4e29,true)),0);
            if (item.dialogue())
                u.add(question,u.center(u.text(item.context,15,0xff5b4e29,false)),8);
            if (answered) {
                u.add(question,u.center(example(item)),9);
                pronunciation(question,item);
            }
            else u.add(question,u.center(u.text(item.blank(),19,INK,true)),9).setLineSpacing(u.d(3),1);
            u.add(question,u.center(u.text(item.translation,14,0xff5b4e29,false)),8);
        } else {
            u.add(question,u.center(u.text("选择正确的含义"+(item.english()?"  ·  "+item.pos:""),14,0xff5b4e29,true)),0);
            u.add(question,word(item.term,35),MATCH,item.term.length()>17?68:51,0,3);
            pronunciation(question,item);
            if (item.dialogue())
                u.add(question,u.center(u.text(item.context,14,0xff5b4e29,false)),3);
            if (item.english())
                u.add(question,u.center(u.text(item.example,15,0xff5b4e29,false)),4).setLineSpacing(u.d(2),1);
        }
        u.gap(body,6);
        int i=0;
        for(String option : round.options()) {
            boolean correct = answered && option.equals(solution);
            boolean wrong = answered && !correct && option.equals(round.answer());
            int ink = correct ? GREEN : wrong ? RED : INK;
            int fill = correct ? MINT : wrong ? PINK : WHITE;
            LinearLayout row = u.add(body,u.pad(u.row(),15,10),9);
            row.setMinimumHeight(u.d(56));
            row.setBackground(u.box(fill,19,correct||wrong?ink:SOFT));
            TextView code = u.add(row,u.center(u.text(String.valueOf((char)('A'+i++)),15,correct||wrong?WHITE:MUTED,true)),32,32,0,0);
            code.setBackground(u.box(correct||wrong?ink:BG,11));
            u.gap(row,14);
            u.flex(row,u.text(option,option.length()>20 ? 16:17,ink,true));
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
            u.add(footer,u.center(u.text(good ? "答对了！" : "正确答案是「"+solution+"」，稍后再试。",15,good ? GREEN:RED,true)),0);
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
            u.add(footer,u.center(u.text(min+" 分钟内重新打开该应用免测",14,MUTED,false)),0);
        }
        TextView forward = u.add(footer,u.button(pkg==null ? (review?"返回错题本":"完成练习") : (getContext() instanceof StudyLaunchActivity ? "打开 " : "继续使用 ")+label,action(onPass)),12);
        u.single(forward);
    }
}
