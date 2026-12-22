package cn.step.learn;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

import static cn.step.learn.Ui.*;

public final class MainActivity extends Activity {
    private Ui u;
    private FrameLayout root;
    private GateView practice;
    private UpdateManager updates;
    private Page current;
    private int homeScrollY;
    private GuardState state;
    private boolean watchingSettings;
    private boolean hadSystemStop;
    private boolean statusRunning;
    private boolean openingSettings, configuringBackup;
    private final GuardState.Connection connection=new GuardState.Connection();
    private final Runnable connectionTimeout = () -> {
        if (current == Page.HOME && state == GuardState.WAITING && !isFinishing()) home();
    };
    private enum Page { HOME, APPS, REVIEW, PRACTICE }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) homeScrollY = savedInstanceState.getInt("homeScrollY");
        if (Build.VERSION.SDK_INT >= 30 && !Store.everConnected(this)) {
            try {
                for (android.app.ApplicationExitInfo previous :
                        getSystemService(android.app.ActivityManager.class)
                            .getHistoricalProcessExitReasons(getPackageName(),0,8)) {
                    String reason = previous.getDescription();
                    if (reason != null && reason.contains("o-stop(")) { hadSystemStop = true; break; }
                }
            } catch (RuntimeException ignored) { /* Some ROMs do not retain exit history. */ }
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
        super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() { handleBack(); }
    private void handleBack() {
        if (current == Page.HOME) closePage();
        else if (practice != null) practice.exit();
        else home();
    }
    private void closePage() {
        // Finish our own activity, without asking the launcher to clean up the package.
        if (isTaskRoot() && !protectedTask()) finishAndRemoveTask();
        else finish();
    }
    private GuardState guardState() {
        boolean configuredBefore = Store.everConnected(this) || (hadSystemStop && !Store.targets(this).isEmpty());
        GuardState next = GuardState.resolve(GateService.connected(),GateService.authorized(this),
                configuredBefore,!Store.enabled(this),!Store.targets(this).isEmpty());
        return connection.display(next,SystemClock.elapsedRealtime(),
                GuardStatusService.usingBackup() ? GuardStatusService.backupState() : null);
    }
    private final Runnable update = () -> {
        if (isFinishing()) return;
        applyRecentTaskChoice();
        if (current == Page.HOME &&
                (state != guardState() || statusRunning != GuardStatusService.running())) home();
    };
    private final android.database.ContentObserver accessObserver =
            new android.database.ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            GuardStatusService.sync(MainActivity.this);
            update.run();
        }
    };
    @Override protected void onResume() {
        super.onResume();
        openingSettings=false;
        updates.onResume();
        StudyShortcut.sync(this);
        GateService.listen(update);
        try {
            getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                    false,accessObserver);
            watchingSettings=true;
        } catch (SecurityException ignored) { /* Binding callbacks still work. */ }
        GuardStatusService.sync(this);
        if (current == Page.HOME) home();
        else if (current == Page.REVIEW) review();
        applyRecentTaskChoice();
        if (configuringBackup) {
            configuringBackup=false;
            root.post(()->{ if (!isFinishing() && !isDestroyed() && current==Page.HOME) backupOptions(); });
        }
    }
    @Override protected void onPause() {
        root.removeCallbacks(connectionTimeout);
        GateService.unlisten(update);
        if (watchingSettings) getContentResolver().unregisterContentObserver(accessObserver);
        watchingSettings=false;
        super.onPause();
    }
    private boolean protectedTask() {
        return GuardState.hideTask(Store.closeOnLeave(this), Store.enabled(this),
                !Store.targets(this).isEmpty(), GateService.connected(), GateService.authorized(this),
                GuardStatusService.usingBackup());
    }
    private void applyRecentTaskChoice() {
        // Exclude this task consistently. Finishing it is a separate decision.
        boolean close = protectedTask();
        try {
            for (android.app.ActivityManager.AppTask task :
                    getSystemService(android.app.ActivityManager.class).getAppTasks()) {
                android.app.ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info != null && (Build.VERSION.SDK_INT>=29 ? info.taskId : info.id) == getTaskId()) {
                    task.setExcludeFromRecents(close);
                    break;
                }
            }
        } catch (IllegalArgumentException | SecurityException ignored) { /* Task already closing. */ }
    }
    @Override protected void onStop() {
        super.onStop();
        if (current==Page.HOME && !isFinishing() && !isChangingConfigurations()
                && !isInMultiWindowMode() && !openingSettings && !updates.isBusy()
                && !configuringBackup && protectedTask()
                && !getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()
                && getSystemService(PowerManager.class).isInteractive()) closePage();
    }
    @Override protected void onDestroy() {
        updates.dispose();
        if (practice != null) practice.dispose();
        super.onDestroy();
    }

    private LinearLayout page(Page which) {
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
        if (which != Page.HOME) applyRecentTaskChoice();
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

        hero(body);
        state = guardState();
        applyRecentTaskChoice();
        root.removeCallbacks(connectionTimeout);
        if (state==GuardState.WAITING)
            root.postDelayed(connectionTimeout,connection.remaining(SystemClock.elapsedRealtime()));
        statusRunning = GuardStatusService.running();
        Set<String> selected = Store.targets(this);
        LinearLayout title = section(body,"打开应用前先学习");
        boolean paused = state == GuardState.PAUSED;
        boolean fallback = GuardStatusService.usingBackup();
        Switch master = u.fit(title,new Switch(this));
        master.setMinHeight(u.d(44));
        master.setContentDescription("打开应用前先学习");
        master.setChecked(!paused);
        master.setOnCheckedChangeListener((v,on)->{
            Store.enable(this,on);
            home();
            if (on && selected.isEmpty()) picker();
        });
        LinearLayout a = card(body);
        LinearLayout entry = row(a, "apps", "选择应用", MINT, GREEN, this::picker);
        if (!selected.isEmpty()) {
            int n = 0;
            for (String pkg : new TreeSet<>(selected)) {
                if (++n > 3) break;
                u.add(entry,u.appIcon(pkg),22,22,0,0);
                u.gap(entry,4);
            }
        }
        value(entry, selected.isEmpty() ? "去选择" : selected.size()+" 个", selected.isEmpty() ? GREEN : MUTED);
        if (paused) {
            hint(a,"已关闭。打开应用时不会弹题，名单和学习记录已保留。",false);
        } else if (selected.isEmpty()) {
            hint(a,"选好应用后，设置打开时自动弹题，或添加先答题再打开的桌面图标。",false);
        } else {
            u.line(a,65);
            value(row(a,"book","先学再开",MINT,GREEN,this::pinShortcut),"添加桌面图标",GREEN);
            boolean connected=GateService.connected();
            boolean authorized=Boolean.TRUE.equals(GateService.authorized(this));
            u.line(a,65);
            value(row(a,"shield","无障碍服务",0xfff0eafd,0xff7759ac,
                            connected || authorized ? this::settings : this::permission),
                    connected ? "已连接" : state==GuardState.WAITING ? "连接中" :
                    authorized ? "去重新连接" : "去开启",connected ? MUTED : GREEN);
            if (!connected) {
                String help = authorized ? "系统开关已开，但服务未连接。点上方「去重新连接」，将「先学一下」关闭再打开。" :
                        fallback ? "无障碍未开启，正在用使用情况访问检测应用。" :
                        "从原图标打开时还不会弹题。请开启无障碍服务，或在下方设置断开后继续弹题。";
                hint(a,state==GuardState.WAITING ? "正在等待系统连接…" : help,!fallback && state!=GuardState.WAITING);
            }
            u.line(a,65);
            boolean enabled=Store.backup(this);
            boolean ready=enabled && Backup.ready(this);
            boolean independent=Store.independent(this);
            String mode=!enabled ? "去开启" : !ready ? "补全权限" :
                    !independent ? "仅限已授权" : connected ? "已开启" : !fallback ? "重新启动" :
                    state==GuardState.LIMITED ? "检查设置" : state==GuardState.BACKUP ? "已生效" : "检测中";
            value(row(a,"dot","断开后继续弹题",MINT,GREEN,this::backupOptions),mode,
                    ready && independent && (connected || fallback) ? MUTED : GREEN);
            if (fallback) hint(a,GuardStatusService.backupDetail(),state==GuardState.LIMITED);
        }
        section(body,"学习规则");
        LinearLayout b = card(body);
        value(row(b,"book","学习内容",0xffe3f1ff,0xff3971aa,this::chooseTopic), Store.TOPICS[Store.topic(this)],MUTED);
        u.line(b,65);
        value(row(b,"cards","每次学习",0xfffff0d6,0xffa9631d,this::chooseCount),Store.count(this)+" 个",MUTED);
        u.line(b,65);
        if (!"idiom".equals(Store.KEYS[Store.topic(this)])) {
            value(row(b,"notes","英语题型",0xfff0eafd,0xff7759ac,this::chooseMode),
                    Store.MODES[Store.quizMode(this)],MUTED);
            u.line(b,65);
        }
        int min = Store.minutes(this);
        value(row(b,"time","免测时长",0xfffce7e4,0xffc05847,this::chooseMinutes),min+" 分钟",MUTED);
        section(body,"后台运行");
        LinearLayout background = card(body);
        boolean notifications=Backup.notices(this);
        boolean show=Store.showStatus(this);
        String noticeHint = statusRunning && show
                ? "前台服务运行中，降低应用被系统清理的风险"
                : "启用前台服务，降低应用被系统清理的风险";
        if (!notifications) noticeHint += "。请允许通知以显示状态。";
        toggle(background,"在通知栏显示状态",noticeHint,show && notifications,this::changeNotification);
        u.line(background,16);
        toggle(background,"从最近任务中隐藏", "避免上划清理导致检测中断",Store.closeOnLeave(this),
                on->{Store.closeOnLeave(this,on);home();});
        u.line(background,16);
        value(row(background,"info","后台耗电设置",0xffe3f1ff,0xff3971aa,this::appDetails),"打开应用信息",GREEN);
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException unavailable) { version = ""; }
        LinearLayout more = card(body);
        value(row(more,"download","检查更新",MINT,GREEN,updates::check),"v"+version,GREEN);
        u.line(more,65);
        value(row(more,"info","关于先学一下",0xffe3f1ff,0xff3971aa,this::about),"项目主页",MUTED);
        LinearLayout bottom = u.footer(page);
        if (!paused && (state==GuardState.ACTIVE || fallback)) {
            LinearLayout actions = u.add(bottom,u.row(),0);
            TextView practice = u.fit(actions,u.pad(u.center(u.text("自由练习",16,GREEN,true)),17,14));
            practice.setMinHeight(u.d(56));
            u.tap(practice,MINT,19,()->practice(false));
            u.gap(actions,10);
            u.flex(actions,u.button("回到桌面",()->{
                try { startActivity(VideoLessonActivity.homeIntent()); }
                catch (ActivityNotFoundException | SecurityException ignored) { /* Close this page. */ }
                closePage();
            }));
        } else u.add(bottom,u.button("自由练习",()->practice(false)),0);
    }

    private void hint(LinearLayout parent,String message,boolean warning) {
        TextView note=u.add(parent,u.text(message,13,warning ? 0xff855217 : MUTED,false),0);
        note.setPadding(u.d(16),0,u.d(16),u.d(14));
        note.setLineSpacing(u.d(3),1);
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
        h.setMinimumHeight(u.d(166)); h.setBackground(u.box(SUN,26)); h.setClipToOutline(true);
        LinearLayout left = u.add(h,u.col(),0,WRAP,1.13f,0);
        left.setPadding(u.d(21),u.d(19),0,u.d(20));
        u.add(left,u.text("今日已学",15,INK,true),0);
        LinearLayout total = u.add(left,u.row(),3);
        total.setGravity(Gravity.BOTTOM);
        TextView num = u.fit(total,u.text(String.valueOf(Store.today(this,"learned")),52,INK,true));
        num.setLetterSpacing(-.04f);
        TextView unit = u.fit(total,u.text("  个",16,INK,true));
        unit.setPadding(0,0,0,u.d(6));
        int days = Store.streak(this);
        u.add(left,u.text("完成 "+Store.today(this,"rounds")+" 轮  ·  连续 "+days+" 天",13,0xff55471f,true),12);
        ImageView art = new ImageView(this); art.setImageResource(R.drawable.reader);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        u.add(h,art,0,166,1f,0);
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
        header(page,"选择应用");
        new AppPicker(u,page,()->{
            if (current != Page.APPS) return;
            home();
        });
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
            int n = Math.min(Store.count(this),errors.size());
            TextView tip = u.add(body,u.text("共 "+errors.size()+" 个错题。复习时一次答对，就会从这里移除。",14,MUTED,false),16);
            tip.setLineSpacing(u.d(3),1);
            for (Round.Card item : Store.cards(this)) if (errors.contains(item.term)) {
                LinearLayout entry = u.pad(card(body),18,15);
                LinearLayout row = u.add(entry,u.row(),0);
                u.flex(row,u.text(item.term,item.term.length()>17 ? 17:20,INK,true));
                u.gap(row,8);
                u.fit(row,u.chip(Store.topicName(item.topic),GREEN,MINT));
                if (!item.ipa.isEmpty()) u.add(entry,u.text("美式  /"+item.ipa+"/",15,MUTED,false),6);
                u.add(entry,u.text(item.meaning,15,MUTED,false),6);
            }
            u.add(u.footer(page),u.button("复习 "+n+" 个错题",()->practice(true)),0);
        }
    }
    private void practice(boolean review) {
        current = Page.PRACTICE;
        applyRecentTaskChoice();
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

    private void permission() {
        Sheet sheet = new Sheet("开启无障碍服务",
                "用于识别你打开的应用并弹出学习页。只在本机处理，不读取屏幕内容。"
                +"\n\n在系统设置中找到「先学一下」并打开开关。部分手机将它放在「已下载的应用」里。");
        sheet.action("前往无障碍设置",this::settings,true);
        sheet.action("系统不允许开启？",this::restrictedSettings,false);
        sheet.show();
    }
    private void restrictedSettings() {
        Sheet sheet = new Sheet("系统拒绝授权？",
                "安装来源未经过系统核验时，手机可能限制无障碍权限。此权限敏感，仅在确认安装包来源并信任开发者时再授权。"
                +"\n\n打开应用信息，在右上角菜单查看是否有「允许受限制的设置」。确认后返回系统无障碍设置，打开「先学一下」。"
                +"\n\n没有该选项时请查看系统弹窗的帮助。无需卸载、清除数据或关闭手机安全防护。也可使用「先学再开」桌面入口。");
        sheet.action("打开应用信息",()->systemPage(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+getPackageName()))),true);
        sheet.action("系统无障碍设置",this::settings,false);
        sheet.show();
    }
    private void grantBackup(String action) {
        configuringBackup=true;
        try { systemPage(new Intent(action,android.net.Uri.parse("package:"+getPackageName()))); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
            try { systemPage(new Intent(action)); }
            catch (ActivityNotFoundException | SecurityException absent) {
                configuringBackup=false;
                Toast.makeText(this,"请在系统特殊应用权限中找到「先学一下」",Toast.LENGTH_LONG).show();
            }
        }
    }
    private void backupOptions() {
        boolean usage=Backup.usage(this), overlay=Backup.overlay(this), notices=Backup.notices(this);
        boolean enabled=Store.backup(this), independent=Store.independent(this);
        boolean running=GuardStatusService.usingBackup();
        boolean ready=usage && overlay && notices;
        Sheet sheet=new Sheet("断开后继续弹题",
                "无障碍断开或关闭后，改用「使用情况访问」识别应用，用悬浮窗弹题。无障碍恢复后自动切回。"
                +"\n\n为减少后台检测中断，会启用前台服务并显示常驻通知。弹题可能稍慢且更耗电。仅在本机检测，不保存使用历史。"
                +(enabled && !independent ? "\n\n目前仅在无障碍开关仍开启时生效。" : ""));
        if (!ready) {
            requirement(sheet.body,"使用情况访问", usage);
            requirement(sheet.body,"悬浮窗", overlay);
            requirement(sheet.body,"通知权限", notices);
        }
        if (!usage) {
            sheet.action("允许使用情况访问",()->grantBackup(Settings.ACTION_USAGE_ACCESS_SETTINGS),true);
        } else if (!overlay) {
            sheet.action("允许显示悬浮窗",()->grantBackup(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),true);
        } else if (!notices) {
            sheet.action("允许通知",()->{configuringBackup=true;requestNotices();},true);
        } else if (!independent || !Store.showStatus(this) || (!GateService.connected() && !running)) {
            String action=!Store.showStatus(this) ? "开启通知并继续弹题" : independent ?
                    "重新启动检测" : enabled ? "无障碍关闭时也继续弹题" : "允许并开启";
            sheet.action(action,()->{Store.backup(this,true,true);home();},true);
        }
        if (running) {
            u.add(sheet.body,u.text(GuardStatusService.backupDetail(),14,INK,false),12);
            sheet.action("下次打开时重新出题",()->{GuardStatusService.retryBackup(this);home();},independent && ready);
        }
        if (enabled) sheet.action("关闭此功能",()->{Store.backup(this,false,false);home();},false);
        sheet.show();
    }

    private void requirement(LinearLayout box,String name,boolean granted) {
        LinearLayout line=u.add(box,u.pad(u.row(),0,8),0);
        u.flex(line,u.text(name,15,INK,true));
        u.fit(line,u.text(granted ? "已允许" : "待开启",14,granted ? GREEN : MUTED,false));
    }
    private void about() {
        Sheet sheet = new Sheet("先学一下 · StepLearn",
                "应用名单、学习进度和错题仅保存在本机。学习和自动弹题无需网络。开启「断开后继续弹题」后，无障碍未连接或关闭时会检查近期应用切换，不保存使用历史。\n\n仅在你主动检查或下载更新时，应用才会访问发布站点和备用下载源。请求不附带应用名单、学习记录和设备标识。安装前会核验安装包和签名，最后由你在系统界面确认。");
        sheet.action("打开项目主页",()->{
            try { systemPage(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(UpdateSources.home()))); }
            catch (ActivityNotFoundException ex) {
                Toast.makeText(this,"未找到浏览器",Toast.LENGTH_SHORT).show();
            }
        },true);
        sheet.action("返回",()->{},false);
        sheet.show();
    }
    private void systemPage(Intent intent) {
        openingSettings=true;
        applyRecentTaskChoice();
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void changeNotification(boolean enabled) {
        if (!enabled && Store.backup(this)) {
            home();
            Sheet sheet = new Sheet("关闭通知？","关闭后会停止前台服务。无障碍服务连接时仍能自动弹题，断开后将无法继续弹题。");
            sheet.action("关闭通知",()->{Store.showStatus(this,false);home();},true);
            sheet.action("保留通知",()->{},false);
            sheet.show();
            return;
        }
        Store.showStatus(this,enabled);
        if (enabled && !Backup.notices(this)) requestNotices();
        home();
    }
    private void requestNotices() {
        if (getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
            try {
                systemPage(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID,GuardStatusService.CHANNEL));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) { /* Use app notification settings. */ }
        }
        if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("asked",false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},17);
            return;
        }
        try {
            systemPage(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        } catch (ActivityNotFoundException | SecurityException unavailable) { appDetails(); }
    }
    private void appDetails() {
        try { systemPage(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+getPackageName()))); }
        catch (ActivityNotFoundException | SecurityException ex) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }
    private void settings() {
        try {
            Intent detail=new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME,new ComponentName(this,GateService.class).flattenToString());
            systemPage(detail);
            return;
        } catch (ActivityNotFoundException | SecurityException ignored) { }
        try { systemPage(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        catch (ActivityNotFoundException ex) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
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
    private void chooseTopic() {
        Sheet sheet=new Sheet("学习内容","每个主题单独记录进度，切换后可接着学。");
        int[] counts=new int[Store.KEYS.length];
        for (Round.Card item:Store.cards(this)) {
            int index=Arrays.asList(Store.KEYS).indexOf(item.topic);
            if (index>=0) counts[index]++;
        }
        int[] order={4,5,6,7,0,1,2,3};
        for (int id:order) {
            if (id==4 || id==0 || id==3) {
                String group=id==4 ? "口语对话" : id==0 ? "场景词汇" : "中文";
                u.add(sheet.body,u.text(group,14,MUTED,true),id==4?2:15);
            }
            boolean selected=Store.topic(this)==id;
            int n=counts[id], at=Store.position(this,Store.KEYS[id]);
            String unit=id>=4?" 组":id==3?" 个":" 条";
            String progress=at==0 ? n+unit : at>=n ? "复习中  ·  "+n+unit : "已学 "+at+" / "+n;
            LinearLayout line=u.add(sheet.body,u.pad(u.row(),14,8),6);
            u.flex(line,u.text(Store.TOPICS[id],16,selected?GREEN:INK,true));
            u.fit(line,u.text(progress,13,selected?GREEN:MUTED,false));
            u.gap(line,9);
            u.glyph(line,selected?"check":"next",selected?GREEN:0xff96a49d,17);
            line.setMinimumHeight(u.d(50));
            line.setSelected(selected);
            u.tap(line,selected?MINT:BG,15,()->{Store.set(this,"topic",id);sheet.dialog.dismiss();home();});
        }
        sheet.show();
    }
    private void chooseMode() {
        options("英语题型","看词选义考含义，填空题练习补全例句和对话。混合练习会交替出题。错题会用同一题型重考。",
                "quizMode",Store.MODES,new int[]{Round.MEANING,Round.CLOZE,Round.MIXED},Store.quizMode(this));
    }
    private void chooseCount() {
        options("每次学习","每个词都要答对，答错的题会在本轮再次出现。","count",
                new String[]{"1 个","3 个","5 个","10 个"},new int[]{1,3,5,10},Store.count(this));
    }
    private void pinShortcut() {
        Sheet sheet = new Sheet("先学再开","点「先学习」，答题通过后打开应用。\n"
                +"点「添加图标」，在桌面创建快捷方式。\n免测期内可直接打开应用。");
        for (String pkg : new TreeSet<>(Store.targets(this))) {
            LinearLayout item = u.add(sheet.body,u.pad(u.row(),10,8),8);
            item.setBackground(u.box(BG,16));
            u.add(item,u.appIcon(pkg),32,32,0,0);
            u.gap(item,8);
            String name=Store.label(this,pkg);
            u.flex(item,u.text(name,15,INK,true));
            TextView launch=u.fit(item,u.pad(u.center(u.text("先学习",14,GREEN,true)),9,10));
            launch.setMinHeight(u.d(44));
            launch.setContentDescription("先学习再打开"+name);
            u.tap(launch,Color.TRANSPARENT,14,()->{
                sheet.dialog.dismiss();
                startActivity(StudyShortcut.openIntent(this,pkg));
            });
            TextView pin=u.fit(item,u.pad(u.center(u.text("添加图标",14,GREEN,true)),10,10));
            pin.setMinHeight(u.d(44));
            pin.setContentDescription("添加"+name+"的桌面图标");
            u.tap(pin,MINT,14,()->{sheet.dialog.dismiss(); StudyShortcut.pin(this,pkg);});
        }
        sheet.show();
    }
    private void chooseMinutes() {
        options("免测时长","通过后，在这段时间内重新启动同一应用也免测。到期后，下次重新启动才出题。切回后台应用或小窗不重测。","minutes",
             new String[]{"5 分钟","15 分钟","30 分钟","60 分钟"},
             new int[]{5,15,30,60},Store.minutes(this));
    }
}
