package cn.step.learn;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

import static cn.step.learn.Ui.*;
import cn.step.learn.EnglishPacks.Pack;

public final class MainActivity extends Activity {
    private Ui u;
    private FrameLayout root;
    private GateView practice;
    private UpdateManager updates;
    private Page current;
    private int homeScrollY;
    // Only a successful pin callback or a fresh launcher query can confirm a shortcut.
    private Set<String> pinned = Collections.emptySet();
    private boolean pinsKnown, resumed, expanded;
    private int pinQuery;
    private String requestedPin, guideFor;
    private enum Page { HOME, APPS, REVIEW, PRACTICE, PACKS }
    private int packTab;
    private ScrollView packList;
    private Thread downloading;
    private Dialog progressDialog;
    private Dialog privacyDialog;
    private Dialog policyDialog;
    private StepLearnApp app;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app=(StepLearnApp)getApplication();
        if (savedInstanceState != null) homeScrollY = savedInstanceState.getInt("homeScrollY");
        if (savedInstanceState!=null) {
            requestedPin=savedInstanceState.getString("requestedPin");
            guideFor=savedInstanceState.getString("guideFor");
            expanded=savedInstanceState.getBoolean("expanded");
        }
        u = new Ui(this);
        updates = new UpdateManager(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,w) -> {
                Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom);
                return w;
            });
        }
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::handleBack);
        home();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("homeScrollY", homeScrollY);
        state.putString("requestedPin",requestedPin);
        state.putString("guideFor",guideFor);
        state.putBoolean("expanded",expanded);
        super.onSaveInstanceState(state);
    }
    // Android 13+ uses the dispatcher registered in onCreate. This override serves API 26–32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { handleBack(); }
    private void handleBack() {
        if (current == Page.HOME) closePage();
        else if (practice != null) practice.exit();
        else home();
    }
    private void closePage() { finish(); }

    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        updates.onResume();
        StudyShortcut.sync(this);
        if (current==Page.HOME) home();
        else if (current==Page.REVIEW) review();
        refreshPins();
        showPendingGuide();
    }
    @Override protected void onPause() {
        resumed=false;
        super.onPause();
    }

    private boolean readyForPrompt() {
        return resumed && current==Page.HOME && guideFor==null && progressDialog==null
                && privacyDialog==null && policyDialog==null && !isFinishing() && !isDestroyed();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || updates==null || updates.isBusy() || !readyForPrompt()) return;
        updates.checkOnLaunch(this::readyForPrompt);
    }

    private void refreshPins() {
        int query=++pinQuery;
        StudyShortcut.loadPinned(this,found->{
            if (query!=pinQuery || isFinishing() || isDestroyed()) return;
            pinsKnown=found!=null;
            pinned=pinsKnown ? new HashSet<>(found) : Collections.emptySet();
            if (requestedPin!=null && pinsKnown && pinned.contains(requestedPin))
                confirmed(requestedPin);
            else if (resumed && current==Page.HOME) home();
        });
    }

    private void addIcon(String pkg) {
        Set<String> apps=Store.targets(this);
        if (apps.add(pkg)) Store.select(this,apps);
        homeScrollY=0;
        expanded=apps.size()>4;
        requestedPin=pkg;
        home();
        // Also handles a shortcut still on the desktop after removal from our list.
        if (pinsKnown && pinned.contains(pkg)) {
            confirmed(pkg);
            return;
        }
        StudyShortcut.pin(this,pkg,()->confirmed(pkg));
    }

    private void confirmed(String pkg) {
        if (isDestroyed() || isFinishing() || !Store.targets(this).contains(pkg)) return;
        pinQuery++;
        pinned=new HashSet<>(pinned);
        pinned.add(pkg);
        if (pkg.equals(requestedPin)) {
            guideFor=pkg;
            requestedPin=null;
        }
        if (resumed && current==Page.HOME) home();
        showPendingGuide();
    }
    private void showPendingGuide() {
        if (!resumed || current!=Page.HOME || guideFor==null || updates.isBusy()) return;
        String pkg=guideFor;
        guideFor=null;
        if (Store.targets(this).contains(pkg)) organize(pkg,true);
    }

    @Override protected void onDestroy() {
        cancelPack();
        if (policyDialog!=null) policyDialog.dismiss();
        if (privacyDialog!=null) {
            privacyDialog.setOnDismissListener(null);
            privacyDialog.dismiss();
        }
        updates.dispose();
        if (practice != null) practice.dispose();
        super.onDestroy();
    }

    private LinearLayout page(Page which) {
        if (which!=Page.PACKS) packList=null;
        if (practice != null) {
            practice.dispose();
            practice = null;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController bars = root.getWindowInsetsController();
                if (bars != null) {
                    bars.show(WindowInsets.Type.statusBars());
                    bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_DEFAULT);
                }
            }
        }
        current = which;
        return u.mount(root);
    }
    private void home() {
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(root.getWindowToken(),0);
        LinearLayout page = page(Page.HOME);
        LinearLayout body = u.scroll(page);
        preserveHomePosition((ScrollView) body.getParent());
        LinearLayout top = u.add(body,u.row(),MATCH,54,0,10);
        u.flex(top,u.text("先学一下",25,INK,true));
        LinearLayout notes = u.fit(top,u.pad(u.row(),13,10));
        u.glyph(notes,"notes",INK,18); u.gap(notes,6);
        int errors = Store.errors(this).size();
        u.fit(notes,u.text("错题本" + (errors>0 ? "  " + errors : ""),14,INK,true));
        u.tap(notes,WHITE,24,this::review);

        if (!app.decided()) privacyNotice(body);
        hero(body);
        icons(body);
        section(body,"学习规则");
        LinearLayout b = card(body);
        boolean enabled=Store.enabled(this);
        toggle(b,"打开前答题",enabled ? "仅从学习图标打开时生效" : "已暂停，点学习图标将直接打开应用",enabled,
                on->{Store.enable(this,on);home();});
        u.line(b,16);
        Pack active=Store.current(this);
        value(row(b,"book","英语词库",0xffe3f1ff,0xff3971aa,this::chooseTopic),active.title,GREEN);
        Pack pending=Store.pending(this);
        if (pending!=null) {
            String action=pending.present() ? "点此继续学习" : "下载后可继续学习";
            TextView hint=u.add(b,u.pad(u.text("上次学的「"+pending.title+"」已保留进度，"+action+"。",14,GREEN,true),16,12),0);
            u.tap(hint,MINT,16,()->{ if (pending.present()) choosePack(pending); else packDetails(pending); });
        } else if (active.hasUpdate()) {
            TextView hint=u.add(b,u.pad(u.text("「"+active.title+"」已扩至 "+active.count+" 条，点此更新词包",14,GREEN,true),16,12),0);
            u.tap(hint,MINT,16,()->packDetails(active));
        }
        u.line(b,65);
        value(row(b,"cards","每次学习",0xfffff0d6,0xffa9631d,this::chooseCount),Store.count(this)+" 个",MUTED);
        u.line(b,65);
        value(row(b,"notes","英语题型",0xfff0eafd,0xff7759ac,this::chooseMode),
                    Store.MODES[Store.quizMode(this)],MUTED);
        u.line(b,65);
        int min = Store.minutes(this);
        value(row(b,"time","免测时长",0xfffce7e4,0xffc05847,this::chooseMinutes),min+" 分钟",MUTED);
        section(body,"更多");
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException unavailable) { version = ""; }
        LinearLayout more = card(body);
        value(row(more,"download","检查更新",MINT,GREEN,updates::check),"v"+version,GREEN);
        u.line(more,65);
        String status=app.awaitingRestart() ? "重启后生效" : (app.allowed() ? "已开启" : "已关闭");
        value(row(more,"stats","使用统计",0xfff0eafd,0xff7759ac,this::statisticsSettings),status,MUTED);
        u.line(more,65);
        value(row(more,"info","关于先学一下",0xffe3f1ff,0xff3971aa,this::about),"项目主页",MUTED);
        u.add(u.footer(page),u.button("自由练习",()->practice(false)),0);
    }

    private void icons(LinearLayout body) {
        Set<String> selected=Store.targets(this);
        LinearLayout title=section(body,"桌面图标");
        if (selected.isEmpty()) {
            LinearLayout intro=u.pad(card(body),17,16);
            LinearLayout main=u.add(intro,u.row(),0);
            u.add(main,u.tile("book",GREEN,MINT),48,48,0,0);
            u.gap(main,14);
            LinearLayout words=u.flex(main,u.col());
            u.add(words,u.text("从桌面先学再开",17,INK,true),0);
            TextView tip=u.add(words,u.text("为常用应用添加学习图标，答题通过后再打开。",14,MUTED,false),5);
            tip.setLineSpacing(u.d(3),1);
            LinearLayout add=u.add(intro,u.row(),16);
            add.setGravity(Gravity.CENTER);
            add.setMinimumHeight(u.d(50));
            u.glyph(add,"plus",WHITE,20); u.gap(add,6);
            u.fit(add,u.text("添加图标",16,WHITE,true));
            u.tap(add,GREEN,16,this::picker);
            return;
        }
        LinearLayout append=u.fit(title,u.pad(u.row(),12,9));
        u.glyph(append,"plus",GREEN,18); u.gap(append,3);
        u.fit(append,u.text("添加",15,GREEN,true));
        u.tap(append,MINT,20,this::picker);

        List<String> apps=new ArrayList<>(selected);
        Map<String,String> names=new HashMap<>();
        for (String pkg:apps) names.put(pkg,Store.label(this,pkg));
        java.text.Collator order=java.text.Collator.getInstance(Locale.CHINA);
        apps.sort((a,b)->{
            int byPin=Boolean.compare(pinned.contains(a),pinned.contains(b));
            return byPin!=0 ? byPin : order.compare(names.get(a),names.get(b));
        });
        LinearLayout list=card(body);
        int size=expanded ? apps.size() : Math.min(4,apps.size());
        String example=apps.get(0);
        for (int i=0;i<apps.size();i++) {
            String pkg=apps.get(i);
            if (pinned.contains(pkg)) example=pkg;
            if (i>=size) continue;
            if (i>0) u.line(list,74);
            iconRow(list,pkg,names.get(pkg));
        }
        if (apps.size()>4) {
            u.line(list,16);
            TextView more=u.add(list,u.center(u.text(expanded?"收起列表":"查看全部 "+apps.size()+" 个应用",14,GREEN,true)),0);
            more.setMinHeight(u.d(48));
            u.tap(more,Color.TRANSPARENT,16,()->{expanded=!expanded;home();});
        }
        String demo=example;
        LinearLayout help=u.add(list,u.pad(u.row(),16,13),0);
        u.glyph(help,"home",GREEN,18); u.gap(help,8);
        u.flex(help,u.text("如何收起原图标",14,GREEN,true));
        u.glyph(help,"next",GREEN,15);
        u.tap(help,0xffe7f5ec,18,()->organize(demo,false));
    }

    private void iconRow(LinearLayout list,String pkg,String name) {
        boolean present=pinned.contains(pkg);
        boolean missing=getPackageManager().getLaunchIntentForPackage(pkg)==null;
        LinearLayout line=u.add(list,u.pad(u.row(),15,10),0);
        u.add(line,u.appIcon(pkg),44,44,0,0);
        u.gap(line,12);
        LinearLayout words=u.flex(line,u.col());
        u.add(words,u.single(u.text(name,16,INK,true)),0);
        String info=missing ? "应用不可用" : present ? "已添加到桌面" : pinsKnown ? "尚未添加到桌面" : "请在桌面确认";
        u.add(words,u.single(u.text(info,13,present && !missing ? GREEN : MUTED,false)),4);
        u.gap(line,5);
        if (!missing && !present) {
            TextView pin=u.fit(line,u.pad(u.center(u.text("添加图标",14,GREEN,true)),11,8));
            pin.setContentDescription("添加"+name+"的桌面图标");
            pin.setMinHeight(u.d(42));
            u.tap(pin,MINT,14,()->addIcon(pkg));
        }
        FrameLayout manage=u.add(line,new FrameLayout(this),40,44,0,0);
        manage.addView(u.mark("more",MUTED),new FrameLayout.LayoutParams(u.d(23),u.d(23),Gravity.CENTER));
        manage.setContentDescription("管理"+name);
        u.tap(manage,Color.TRANSPARENT,18,()->manageIcon(pkg));
        u.tap(line,Color.TRANSPARENT,18,()->manageIcon(pkg));
    }

    private void manageIcon(String pkg) {
        String name=Store.label(this,pkg);
        boolean present=pinned.contains(pkg);
        boolean available=getPackageManager().getLaunchIntentForPackage(pkg)!=null;
        Sheet sheet=new Sheet(name,!available ? "应用已卸载或不可用。移出列表后，可长按桌面上的快捷方式将它移除。" :
                present ? "学习图标与原应用同名。要删除快捷方式，请在桌面长按学习图标并选择「移除」。" :
                "点「添加图标」并在桌面确认。原应用和数据都会保留。");
        if (!present && available)
            sheet.action("添加图标",()->addIcon(pkg),true);
        if (available) sheet.action("如何收起原图标",()->organize(pkg,false),present);
        sheet.action("移出列表",()->{
            Sheet remove=new Sheet("移出「"+name+"」？","移出后不再要求答题。若桌面上还留有学习图标，它会改为「直达·"+name+"」。长按该图标可将它从桌面移除。");
            remove.action("移出列表",()->{
                Set<String> apps=Store.targets(this);
                apps.remove(pkg);
                Store.select(this,apps);
                if (pkg.equals(requestedPin)) requestedPin=null;
                home();
            },true);
            remove.action("取消",()->{},false);
            remove.show();
        },false);
        sheet.show();
    }

    private void organize(String pkg,boolean added) {
        String name=Store.label(this,pkg);
        Sheet sheet=new Sheet(added?"学习图标已添加":"如何收起原图标",
                "两个图标同名，右下角带小鸭子的是学习图标。如果桌面不显示角标，请在免测期外点开确认。");
        LinearLayout icons=u.add(sheet.body,u.row(),2);
        exampleIcon(icons,u.appIcon(pkg),name,"移除原图标",false);
        u.gap(icons,12);
        exampleIcon(icons,u.appIcon(pkg),name,"保留学习图标",true);
        TextView tips=u.add(sheet.body,u.text("长按原图标，选择「移除」或「从桌面移除」。请勿选择「卸载」。",15,INK,true),18);
        tips.setLineSpacing(u.d(4),1);
        TextView detail=u.add(sheet.body,u.text("没有「移除」时，可把原图标收进文件夹。想恢复时，从文件夹或应用抽屉拖回主屏幕即可。",14,MUTED,false),12);
        detail.setLineSpacing(u.d(4),1);
        TextView limit=u.add(sheet.body,u.text("从应用抽屉、搜索或通知打开时不会出题。",13,MUTED,false),10);
        limit.setLineSpacing(u.d(3),1);
        u.gap(sheet.body,8);
        sheet.action("去桌面整理",()->{
            try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (ActivityNotFoundException | SecurityException ignored) { closePage(); }
        },true);
        sheet.show();
    }

    private void exampleIcon(LinearLayout parent,ImageView icon,String name,String action,boolean keep) {
        LinearLayout box=u.flex(parent,u.pad(u.col(),8,14));
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(u.box(keep?MINT:BG,18));
        FrameLayout preview=u.add(box,new FrameLayout(this),54,54,0,0);
        preview.addView(icon,new FrameLayout.LayoutParams(MATCH,MATCH));
        if (keep) {
            // Illustrate the launcher badge only in this guide. Never bake it into the shortcut.
            ImageView badge=new ImageView(this);
            badge.setImageResource(R.mipmap.ic_launcher);
            preview.addView(badge,new FrameLayout.LayoutParams(u.d(21),u.d(21),Gravity.BOTTOM|Gravity.RIGHT));
        }
        u.add(box,u.center(u.single(u.text(name,14,INK,true))),7);
        LinearLayout caption=u.add(box,u.row(),7);
        caption.setGravity(Gravity.CENTER);
        int color=keep?GREEN:MUTED;
        u.glyph(caption,keep?"check":"x",color,15); u.gap(caption,4);
        u.fit(caption,u.text(action,13,color,true));
    }

    private void toggle(LinearLayout parent,String name,String detail,boolean on,java.util.function.Consumer<Boolean> change) {
        LinearLayout item = u.add(parent,u.pad(u.row(),16,12),0);
        LinearLayout labels=u.flex(item,u.col());
        u.add(labels,u.text(name,16,INK,true),0);
        u.add(labels,u.text(detail,13,MUTED,false),4);
        Switch button=u.fit(item,new Switch(this));
        button.setMinHeight(u.d(44));
        button.setContentDescription(name);
        button.setChecked(on);
        button.setOnCheckedChangeListener((v,checked)->change.accept(checked));
        u.tap(item,Color.TRANSPARENT,18,button::toggle);
    }
    private void preserveHomePosition(ScrollView scroll) {
        // Several state changes can rebuild Home before the next frame. Only a
        // laid-out Home can replace the saved offset, never an interim empty view.
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                   int oldL, int oldT, int oldR, int oldB) {
                scroll.removeOnLayoutChangeListener(this);
                // Restore before drawing. ScrollView clamps when a setting hides rows.
                scroll.scrollTo(0, homeScrollY);
                homeScrollY = scroll.getScrollY();
                scroll.setOnScrollChangeListener((view,x,y,oldX,oldY) -> {
                    if (view.isAttachedToWindow() && current == Page.HOME) homeScrollY = y;
                });
            }
        });
    }

    private void hero(LinearLayout body) {
        LinearLayout h = u.add(body,u.row(),13);
        h.setMinimumHeight(u.d(144)); h.setBackground(u.box(SUN,26)); h.setClipToOutline(true);
        LinearLayout left = u.add(h,u.col(),0,WRAP,1.13f,0);
        left.setPadding(u.d(20),u.d(15),0,u.d(15));
        u.add(left,u.text("今日已学",15,INK,true),0);
        LinearLayout total = u.add(left,u.row(),3);
        total.setGravity(Gravity.BOTTOM);
        TextView num = u.fit(total,u.text(String.valueOf(Store.today(this,"learned")),45,INK,true));
        num.setLetterSpacing(-.04f);
        TextView unit = u.fit(total,u.text("  个",16,INK,true));
        unit.setPadding(0,0,0,u.d(6));
        int days = Store.streak(this);
        u.add(left,u.text("完成 "+Store.today(this,"rounds")+" 轮  ·  连续 "+days+" 天",13,0xff55471f,true),8);
        ImageView art = new ImageView(this); art.setImageResource(R.drawable.reader);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        u.add(h,art,0,144,1f,0);
    }
    private LinearLayout section(LinearLayout body, String title) {
        LinearLayout line = u.add(body,u.row(),22);
        u.flex(line,u.text(title,18,INK,true));
        return line;
    }
    private LinearLayout card(LinearLayout body) {
        LinearLayout box = u.add(body,u.col(),11);
        box.setBackground(u.box(WHITE,22,0xffecefe8)); return box;
    }
    private LinearLayout row(LinearLayout box,String glyph,String label,int light,int dark,Runnable action) {
        LinearLayout line = u.add(box,u.pad(u.row(),16,12),0);
        line.setMinimumHeight(u.d(64));
        u.add(line,u.tile(glyph,dark,light),38,38,0,0);
        u.gap(line,12);
        u.flex(line,u.text(label,16,INK,true));
        u.tap(line,Color.TRANSPARENT,18,action);
        return line;
    }
    private void value(LinearLayout line,String s,int color) {
        u.fit(line,u.text(s,14,color,color==GREEN));
        u.gap(line,6); u.glyph(line,"next",0xff99a59f,16);
    }
    private void picker() {
        LinearLayout page = page(Page.APPS);
        header(page,"添加桌面图标");
        Set<String> active=Store.targets(this);
        active.retainAll(pinned);
        new AppPicker(u,page,active,pkg->{if (current==Page.APPS) addIcon(pkg);});
    }
    private void header(LinearLayout page,String title) {
        LinearLayout head = u.add(page,u.pad(u.row(),10,7),4);
        View back = u.add(head,u.pad(u.tile("back",INK,WHITE),0,0),44,44,0,0);
        back.setContentDescription("返回"); u.tap(back,WHITE,14,this::home);
        u.flex(head,u.center(u.text(title,19,INK,true))); u.gap(head,44);
    }
    private void review() {
        LinearLayout page = page(Page.REVIEW);
        header(page,"错题本");
        LinearLayout body = u.scroll(page);
        Set<String> errors = Store.errors(this);
        if (errors.isEmpty()) {
            body.setGravity(Gravity.CENTER);
            ImageView art = new ImageView(this); art.setImageResource(R.drawable.reader);
            u.add(body,art,180,165,0,0);
            u.add(body,u.center(u.text("还没有错题",22,INK,true)),14);
            u.add(body,u.center(u.text("测验中答错的词会自动收录在这里。",14,MUTED,false)),11);
            u.add(u.footer(page),u.button("开始练习",()->practice(false)),0);
        } else {
            List<Round.Card> available=new ArrayList<>();
            for (Round.Card item:Store.reviewBank(this,errors))
                if (errors.contains(item.key())) available.add(item);
            int n=Math.min(Store.count(this),available.size());
            TextView tip = u.add(body,u.text("共 "+errors.size()+" 个错题。复习时一次答对，就会从这里移除。",14,MUTED,false),16);
            tip.setLineSpacing(u.d(3),1);
            for (Pack pack:EnglishPacks.all(this)) {
                int missing=Store.mistakes(errors,pack);
                if (missing==0 || pack.present()) continue;
                LinearLayout get=u.pad(card(body),16,14);
                u.add(get,u.text(pack.title+"  ·  "+missing+" 个错题",16,INK,true),0);
                u.add(get,u.text("下载词包后可复习  ·  "+pack.sizeText(),14,GREEN,true),6);
                u.tap(get,WHITE,20,()->packDetails(pack));
            }
            for (Round.Card item:available) {
                LinearLayout entry = u.pad(card(body),18,15);
                LinearLayout row = u.add(entry,u.row(),0);
                u.flex(row,u.text(item.term,item.term.length()>17 ? 17:20,INK,true));
                u.gap(row,8);
                u.fit(row,u.chip(EnglishPacks.get(this,item.topic).title,GREEN,MINT));
                if (!item.ipa.isEmpty()) u.add(entry,u.text("美式  /"+item.ipa+"/",15,MUTED,false),6);
                u.add(entry,u.text(item.meaning,15,MUTED,false),6);
            }
            if (n>0) u.add(u.footer(page),u.button("复习 "+n+" 个错题",()->practice(true)),0);
        }
    }
    private void practice(boolean review) {
        current = Page.PRACTICE;
        Runnable done = review ? this::review : this::home;
        practice = new GateView(this,null,done,done,review);
        root.removeAllViews();
        root.addView(practice,new FrameLayout.LayoutParams(MATCH,MATCH));
    }

    private final class Sheet {
        final Dialog dialog = new Dialog(MainActivity.this);
        final LinearLayout body = u.pad(u.col(),22,18);
        Sheet(String title, String description) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            ScrollView scroll = new ScrollView(MainActivity.this);
            scroll.addView(body);
            scroll.setBackground(u.box(WHITE,26));
            dialog.setContentView(scroll);
            Window window = dialog.getWindow();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            dialog.setCanceledOnTouchOutside(true);
            LinearLayout h = u.add(body,u.row(),0);
            u.flex(h,u.text(title,21,INK,true));
            View close = u.add(h,u.tile("x",INK,BG),40,40,0,0);
            close.setContentDescription("关闭");u.tap(close,BG,16,dialog::dismiss);
            TextView info = u.add(body,u.text(description,15,MUTED,false),12);
            info.setLineSpacing(u.d(5),1); u.gap(body,13);
        }
        void show() {
            dialog.show();
            Window window = dialog.getWindow();
            int width = Math.min(getResources().getDisplayMetrics().widthPixels-u.d(16),u.d(560));
            window.setLayout(width,WRAP);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.y=u.d(10); window.setAttributes(attrs);
        }
        void action(String label,Runnable run,boolean primary) {
            TextView t = primary ? u.button(label,()->{dialog.dismiss();run.run();}) :
                u.pad(u.center(u.text(label,16,GREEN,true)),10,14);
            if (!primary) u.tap(t,MINT,16,()->{ dialog.dismiss(); run.run(); });
            u.add(body,t,9);
        }
    }

    private void openLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url))); }
        catch (ActivityNotFoundException | SecurityException ex) {
            Toast.makeText(this,"未找到浏览器",Toast.LENGTH_SHORT).show();
        }
    }

    private void chooseStatistics(boolean allow) {
        // Register the first visible Activity with the SDK's automatic lifecycle tracker.
        boolean started;
        try { started=app.choose(allow); }
        catch (IllegalStateException failed) {
            Toast.makeText(this,"未能保存使用统计设置，请检查存储空间后重试",Toast.LENGTH_LONG).show();
            return;
        }
        if (started) {
            recreate();
            return;
        }
        home();
        if (app.awaitingRestart()) Toast.makeText(this,"下次冷启动时将重新尝试开启统计",Toast.LENGTH_LONG).show();
    }

    private void privacyNotice(LinearLayout body) {
        LinearLayout notice=card(body);
        notice.setPadding(u.d(16),u.d(4),u.d(16),u.d(16));
        LinearLayout heading=u.add(notice,u.row(),0);
        u.flex(heading,u.text("隐私与使用统计",16,INK,true));
        TextView link=u.fit(heading,u.text("查看隐私政策",14,GREEN,true));
        link.setMinHeight(u.d(48));
        u.tap(link,WHITE,10,this::policy);
        u.add(notice,u.text("学习记录只保存在本机。经你同意，友盟统计分析 SDK 会使用设备标识、网络和使用信息统计日活。不开启也能正常使用。",14,MUTED,false),0)
                .setLineSpacing(u.d(3),1);
        LinearLayout actions=u.add(notice,u.row(),12);
        TextView decline=u.flex(actions,u.center(u.text("不开启",15,INK,true)));
        u.gap(actions,10);
        TextView allow=u.flex(actions,u.center(u.text("同意开启",15,GREEN,true)));
        decline.setMinHeight(u.d(48));
        allow.setMinHeight(u.d(48));
        u.tap(decline,BG,14,()->chooseStatistics(false));
        u.tap(allow,MINT,14,()->chooseStatistics(true));
    }

    // Only shown when the user explicitly opens the setting, never on launch.
    private void statisticsSettings() {
        if (privacyDialog!=null) return;
        boolean enabled=app.allowed();
        Sheet sheet=new Sheet("使用统计",
                "为了了解每天有多少人使用「先学一下」，经你同意后，友盟统计分析 SDK（友盟同欣（北京）科技有限公司）会处理设备标识（如 Android ID、OAID）、机型、系统版本、IP 地址、网络状态、启动次数和使用时长。"
                +"\n\n不会上传所选应用、单词、答题记录或错题。关闭统计不影响任何功能。"
                +(BuildConfig.DEBUG ? "\n\n调试版仅演示选项，不会向友盟发送数据。" : ""));
        policyLink(sheet);
        if (enabled) {
            sheet.action("关闭使用统计",()->chooseStatistics(false),true);
            sheet.action("保持开启",()->{},false);
        } else {
            sheet.action("同意并开启",()->chooseStatistics(true),true);
            sheet.action("不开启",()->chooseStatistics(false),false);
        }
        privacyDialog=sheet.dialog;
        sheet.dialog.setOnDismissListener(d->privacyDialog=null);
        sheet.show();
    }

    private void policyLink(Sheet sheet) {
        TextView link=u.pad(u.text("阅读《隐私政策》",15,GREEN,true),0,10);
        link.setMinHeight(u.d(48));
        u.add(sheet.body,link,0);
        u.tap(link,WHITE,8,this::policy);
    }

    private void policySection(Sheet sheet,String title,String details) {
        u.add(sheet.body,u.text(title,16,INK,true),12);
        u.add(sheet.body,u.text(details,15,MUTED,false),6).setLineSpacing(u.d(5),1);
    }

    private void policy() {
        if (policyDialog!=null) return;
        Sheet sheet=new Sheet("隐私政策","先学一下 · Android 版\n你可以拒绝使用统计，照常添加图标、学习和更新。");
        policyDialog=sheet.dialog;
        sheet.dialog.setOnDismissListener(d->policyDialog=null);
        policySection(sheet,"学习数据保存在手机上",
                "应用在本机读取可启动的应用，用于选择和创建学习图标。所选应用、单词、学习进度、答题记录、错题和免测时间不会上传给友盟。清除应用数据或卸载会移除本机记录。");
        policySection(sheet,"可选的使用统计",
                "为了了解每天有多少设备使用本应用和使用频率，我们在你同意后才启用友盟同欣（北京）科技有限公司的友盟统计分析 SDK（U-App）。"
                +"打开主应用和使用学习图标时，SDK 可通过网络处理设备标识（如 Android ID、OAID 和友盟生成的标识）、机型、系统和应用版本、IP 地址、网络类型、运营商、启动次数、页面访问和使用时长。"
                +"我们已关闭 SDK 对已安装应用列表、后台设备标识、IMEI、IMSI、ICCID、Wi-Fi MAC 和安装来源的采集。");
        policySection(sheet,"如何撤回同意",
                "在「更多 → 使用统计」中可随时关闭。关闭后停止统计，不会自动删除此前已上报的数据。你可以通过下方友盟链接了解数据保留和退出方式。");
        policySection(sheet,"下载和更新",
                "打开首页会向 GitHub Pages、GitHub Raw、GitHub Releases 和 jsDelivr 查询版本。只有你确认才会下载安装包或词包。服务方可以看到 IP 地址和请求的文件名。"
                +"应用声明联网、读取网络及 Wi-Fi 状态和请求安装应用权限。安装前会校验文件和签名，再由系统确认。");
        policySection(sheet,"联系方式","可在项目反馈页联系维护者。请勿在公开页面提交身份资料、账号或设备标识。以下外部链接需联网。");
        sheet.action("友盟隐私政策 ↗",()->openLink("https://www.umeng.com/page/policy"),false);
        sheet.action("友盟终端设备退出入口 ↗",()->openLink("https://outdip.umeng.com/opt_out.html"),false);
        sheet.action("项目反馈页 ↗",()->openLink("https://github.com/andy7076/StepLearn/issues"),false);
        sheet.action("返回",()->{},true);
        sheet.show();
    }

    private void about() {
        Sheet sheet = new Sheet("先学一下 · StepLearn",
                "从桌面上的学习图标进入会先答题。原应用仍可直接打开。学习不需要联网，也不在后台监测其他应用。"
                +"\n\n学习记录、应用名单和错题只保存在本机。打开首页会联网检查更新，下载词包和新版需要你确认。使用统计默认关闭，可在「更多」中管理。");
        sheet.action("打开项目主页",()->openLink(UpdateSources.home()),true);
        sheet.action("隐私政策",this::policy,false);
        sheet.show();
    }
    private void options(String title,String detail,String key,String[] labels,int[] values,int active) {
        Sheet sheet = new Sheet(title,detail);
        for (int i=0; i<labels.length; i++) {
            int value = values[i]; boolean chosen = active==value;
            LinearLayout option = u.add(sheet.body,u.pad(u.row(),16,14),6);
            u.flex(option,u.text(labels[i],16,chosen ? GREEN : INK,chosen));
            if (chosen) u.glyph(option,"check",GREEN,23);
            option.setSelected(chosen);option.setMinimumHeight(u.d(53));
            u.tap(option,chosen ? MINT : BG,16,()->{ Store.set(this,key,value);sheet.dialog.dismiss();home(); });
        }
        sheet.show();
    }
    private static final String[] TABS={"按年级","考试","场景","已下载"};

    private int tab(Pack p) {
        if ("大学与考试".equals(p.group)) return 1;
        if ("场景词汇".equals(p.group) || "口语对话".equals(p.group)) return 2;
        return 0;
    }
    private void chooseTopic() {
        Pack previous=Store.pending(this);
        library(tab(previous==null?Store.current(this):previous),0);
    }
    private void library(int which,int offset) {
        packTab=which;
        LinearLayout page=page(Page.PACKS);
        header(page,"英语词库");
        LinearLayout bar=u.add(page,u.row(),0);
        bar.setPadding(u.d(18),u.d(6),u.d(18),u.d(4));
        for (int i=0;i<TABS.length;i++) {
            int index=i;
            boolean selected=i==which;
            TextView t=u.flex(bar,u.center(u.text(TABS[i],15,selected?WHITE:MUTED,true)));
            t.setMinHeight(u.d(42)); t.setSelected(selected);
            u.tap(t,selected?GREEN:Color.TRANSPARENT,16,()->library(index,0));
        }
        LinearLayout body=u.scroll(page);
        ScrollView scroll=(ScrollView)body.getParent();
        packList=scroll;
        Pack active=Store.current(this);
        LinearLayout summary=u.add(body,u.pad(u.row(),16,15),12);
        summary.setBackground(u.box(MINT,20));
        u.add(summary,u.tile("book",GREEN,WHITE),45,45,0,0);
        u.gap(summary,12);
        LinearLayout summaryText=u.flex(summary,u.col());
        u.add(summaryText,u.text("正在学  ·  "+active.title,16,GREEN,true),0);
        int at=Store.position(this,active.id);
        int total=active.localCount();
        String progress=at>=total?"第 "+(1+at/total)+" 轮  ·  ":"已学 ";
        u.add(summaryText,u.text(progress+(at%total)+" / "+total+
                "  ·  每次学 "+Store.count(this)+" 个",13,MUTED,false),5);
        u.glyph(summary,"next",GREEN,16);
        u.tap(summary,MINT,20,()->packDetails(active));
        String[] tips={"各年级列出本级新词，按建议难度分级。可从任意年级开始。",
                "每个词包都能单独学习，包含基础词。不同考试词包之间会有重复。",
                "从生活场景学用词，或跟读对话练回应。","点「使用」切换词库。点词库名称可查看进度或移除下载。"};
        u.add(body,u.text(tips[which],14,MUTED,false),15).setLineSpacing(u.d(3),1);
        String group="";
        LinearLayout list=null;
        for (Pack p:EnglishPacks.all(this)) {
            boolean local=p.present();
            if (which==3 ? !local : tab(p)!=which) continue;
            String section=which==3?"本机词库":p.group;
            if (!group.equals(section)) {
                group=section;
                int words=0;
                if (which==0 && !p.builtIn()) {
                    for (Pack item:EnglishPacks.all(this)) if (section.equals(item.group)) words+=item.count;
                }
                section(body,words==0?section:section+"  ·  "+words+" 词");
                list=card(body);
            } else u.line(list,16);
            boolean chosen=p==active;
            LinearLayout row=u.add(list,u.pad(u.row(),15,13),0);
            LinearLayout labels=u.flex(row,u.col());
            u.add(labels,u.text(p.title,16,INK,true),0);
            String count=p.hasUpdate()?"本机 "+p.previousCount+" 条  ·  可更新至 "+p.count+" 条":
                    "共 "+p.count+" 条  ·  "+p.hint;
            u.add(labels,u.text(count,13,MUTED,false),5).setLineSpacing(u.d(2),1);
            u.gap(row,7);
            if (p.hasUpdate()) {
                TextView update=u.fit(row,u.pad(u.center(u.text("更新",15,GREEN,true)),15,11));
                update.setMinHeight(u.d(44));
                update.setContentDescription("更新"+p.title);
                u.tap(update,MINT,15,()->packDetails(p));
            } else if (chosen) {
                u.fit(row,u.chip("使用中",GREEN,MINT));
            } else if (local) {
                TextView use=u.fit(row,u.pad(u.center(u.text("使用",15,WHITE,true)),17,11));
                use.setMinHeight(u.d(44));
                use.setContentDescription("使用"+p.title);
                u.tap(use,GREEN,15,()->choosePack(p));
            } else {
                LinearLayout get=u.fit(row,u.pad(u.col(),9,6));
                get.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout download=u.fit(get,u.row());
                u.glyph(download,"download",GREEN,16); u.gap(download,3);
                u.fit(download,u.text("下载",14,GREEN,true));
                u.add(get,u.center(u.text(p.sizeText(),11,GREEN,false)),3);
                get.setContentDescription("下载"+p.title+" "+p.sizeText());
                u.tap(get,MINT,15,()->downloadPack(p));
            }
            u.tap(row,Color.TRANSPARENT,18,()->packDetails(p));
        }
        u.add(body,u.center(u.text("含美式音标与发音  ·  下载后可离线使用",13,MUTED,false)),18);
        if (offset>0) scroll.post(()->scroll.scrollTo(0,offset));
    }
    private void choosePack(Pack p) {
        if (Store.choose(this,p)) home();
        else {
            Toast.makeText(this,"词包不可用，请重新下载。",Toast.LENGTH_LONG).show();
            library(tab(p),0);
        }
    }
    private void refreshLibrary() {
        if (current==Page.PACKS) library(packTab,packList.getScrollY());
        else if (current==Page.REVIEW) review();
        else if (current==Page.HOME) home();
    }
    private void packDetails(Pack p) {
        int pos=Store.position(this,p.id);
        boolean active=Store.current(this)==p;
        int wrong=Store.mistakes(Store.errors(this),p);
        int count=p.localCount();
        String progress=pos==0?"尚未开始":pos>=count?"第 "+(1+pos/count)+" 轮，已学 "+(pos%count)+" 条":"已学 "+pos+" 条";
        String detail=p.hint+"\n共 "+count+" 条  ·  "+progress+(wrong>0?"  ·  "+wrong+" 个错题":"");
        if (!p.present()) {
            Sheet sheet=new Sheet(p.title,detail+"\n\n每次学 "+Store.count(this)+" 个。含美式音标与离线发音。");
            sheet.action("下载词包  ·  "+p.sizeText(),()->downloadPack(p),true);
            sheet.show();
            return;
        }
        boolean update=p.hasUpdate();
        if (update) detail+="\n\n新版共 "+p.count+" 条。更新保留进度和错题，下载完成前仍可使用原词包。";
        Sheet sheet=new Sheet(p.title,detail);
        if (update) sheet.action("更新词包  ·  "+p.sizeText(),()->downloadPack(p),true);
        if (!active) sheet.action("使用这个词库",()->choosePack(p),!update);
        else {
            sheet.action("自由练习",()->practice(false),!update);
            if (Store.pending(this)!=null)
                sheet.action("继续用核心基础，不再提醒",()->choosePack(p),false);
        }
        if (!p.builtIn()) sheet.action("移除下载",()->{
            Sheet confirm=new Sheet("移除「"+p.title+"」？","学习进度和错题会保留，重新下载即可继续。"+
                    (active?"当前词库将切回「核心基础」。":""));
            confirm.action("确认移除",()->{
                if (p.remove()) {
                    if (active || Store.pending(this)==p)
                        Store.choose(this,EnglishPacks.get(this,EnglishPacks.CORE));
                } else Toast.makeText(this,"移除失败，请稍后重试",Toast.LENGTH_SHORT).show();
                refreshLibrary();
            },true);
            confirm.action("取消",()->{},false);
            confirm.show();
        },false);
        sheet.show();
    }

    private void cancelPack() {
        Thread currentDownload=downloading;
        downloading=null;
        if (currentDownload!=null) currentDownload.interrupt();
        if (progressDialog!=null) progressDialog.dismiss();
        progressDialog=null;
    }
    private void downloadPack(Pack pack) {
        if (downloading!=null) return;
        boolean fromReview=current==Page.REVIEW;
        boolean upgrading=pack.hasUpdate();
        Sheet sheet=new Sheet((upgrading?"更新":"下载")+"「"+pack.title+"」",pack.count+" 条  ·  "+pack.sizeText()+"  ·  含离线发音");
        ProgressBar bar=u.add(sheet.body,new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),MATCH,9,0,8);
        TextView percent=u.add(sheet.body,u.center(u.text("正在连接…",14,MUTED,true)),9);
        sheet.action("取消下载",this::cancelPack,false);
        progressDialog=sheet.dialog;
        sheet.dialog.setOnCancelListener(dialog->cancelPack());
        sheet.show();
        Context app=getApplicationContext();
        downloading=new Thread(()->{
            Thread task=Thread.currentThread();
            boolean ok=false;
            try {
                EnglishPacks.download(app,pack,n->runOnUiThread(()->{
                    if (downloading!=task) return;
                    bar.setProgress(n);
                    percent.setText(n==100?"正在校验…":n+"%");
                }));
                ok=true;
            } catch (java.io.IOException | RuntimeException unavailable) { /* Present a retry action below. */ }
            boolean done=ok;
            runOnUiThread(()->{
                if (downloading!=task || isFinishing() || isDestroyed()) return;
                downloading=null;
                progressDialog=null;
                sheet.dialog.dismiss();
                refreshLibrary();
                if (!done) {
                    Sheet error=new Sheet("词包下载失败","请检查网络和存储空间后重试。当前词库、进度和错题不受影响。");
                    error.action("重新下载",()->downloadPack(pack),true);
                    error.action("稍后再试",()->{},false);
                    error.show();
                } else if (pack.id.equals(Store.current(this).id)) {
                    Toast.makeText(this,"已更新至 "+pack.count+" 条，进度和错题已保留",Toast.LENGTH_SHORT).show();
                } else if (fromReview) {
                    Toast.makeText(this,"已下载，可以复习了",Toast.LENGTH_SHORT).show();
                } else {
                    Sheet ready=new Sheet("「"+pack.title+"」已下载","可离线学习，切换词库不会丢失之前的进度。");
                    ready.action("使用这个词库",()->choosePack(pack),true);
                    ready.action("稍后使用",()->{},false);
                    ready.show();
                }
            });
        },"StepLearn-pack");
        downloading.start();
    }
    private void chooseMode() {
        options("英语题型","看词选义练理解。选词练习根据中文选英文，有例句或对话时补全句子。混合练习交替出题，答错后用原题型重考。",
                "quizMode",Store.MODES,new int[]{Round.MEANING,Round.CLOZE,Round.MIXED},Store.quizMode(this));
    }
    private void chooseCount() {
        options("每次学习","每个词都要答对，答错的题会在本轮再次出现。","count",
                new String[]{"1 个","3 个","5 个","10 个"},new int[]{1,3,5,10},Store.count(this));
    }
    private void chooseMinutes() {
        options("免测时长","通过测验后，在这段时间内再次点击同一学习图标可直接打开应用。每个应用单独计时。","minutes",
             new String[]{"5 分钟","15 分钟","30 分钟","60 分钟"},
             new int[]{5,15,30,60},Store.minutes(this));
    }
}
