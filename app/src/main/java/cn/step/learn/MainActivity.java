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
        if (next==GuardState.WAITING && GuardStatusService.usingBackup())
            return GuardStatusService.backupState();
        return connection.display(next,SystemClock.elapsedRealtime(),false);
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
                !Store.targets(this).isEmpty(), GateService.connected(), GateService.authorized(this));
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
        if (practice != null) { practice.dispose(); practice = null; }
        current = which;
        if (which != Page.HOME) applyRecentTaskChoice();
        return u.mount(root);
    }
    private void home() {
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(root.getWindowToken(),0);
        LinearLayout page = page(Page.HOME);
        LinearLayout body = u.scroll(page);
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
        LinearLayout guardTitle = section(body,"应用守护");
        boolean backup = state == GuardState.BACKUP;
        boolean checking = state == GuardState.CHECKING, limited = state == GuardState.LIMITED;
        boolean paused = state == GuardState.PAUSED;
        boolean active = state == GuardState.ACTIVE || backup;
        boolean interrupted = state == GuardState.INTERRUPTED || state == GuardState.DETACHED || limited;
        int statusColor = active ? GREEN : interrupted ? RED : MUTED;
        LinearLayout status = u.fit(guardTitle,u.pad(u.row(),9,5));
        status.setBackground(u.box(active ? MINT : interrupted ? PINK : 0xffedeFE8,20));
        u.glyph(status,"dot",statusColor,11); u.gap(status,4);
        u.fit(status,u.text(state.label,12,statusColor,true));
        u.tap(status,Color.TRANSPARENT,20,backup || limited || checking ? this::backupOptions : this::permission);
        u.gap(guardTitle,9);
        Switch master = u.fit(guardTitle,new Switch(this));
        master.setMinHeight(u.d(44));
        master.setContentDescription("应用守护总开关");
        master.setChecked(Store.enabled(this));
        master.setOnCheckedChangeListener((v,on)->{
            Store.enable(this,on);
            home();
            if (on && selected.isEmpty()) picker();
            else if (on && state==GuardState.OFF) permission();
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
        u.line(a,65);
        LinearLayout auth = row(a, "shield", "无障碍服务",0xfff0eafd,0xff7759ac,this::permission);
        value(auth,paused ? (GateService.connected() ? "已连接" :
                Boolean.TRUE.equals(GateService.authorized(this)) ? "已授权" : "未开启") : state.action,
                active || paused || state==GuardState.EMPTY ? MUTED : GREEN);
        if (active || limited || checking || state==GuardState.DETACHED || state==GuardState.WAITING) {
            u.line(a,65);
            boolean ready=Store.backup(this) && Backup.ready(this);
            String label = backup ? "已检测到切换" : limited ? "点击排查" : checking ? "正在检测" : !Store.backup(this) ? "去设置" :
                    !ready ? "待完善" : active ? "已就绪" : "检查状态";
            value(row(a,"shield","备用守护",MINT,GREEN,this::backupOptions),label,
                    active && !backup && ready ? MUTED : GREEN);
            boolean notices = getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
            String detail = !Store.showStatus(this) ? "已关闭" : !notices ? "允许通知" :
                    statusRunning ? "运行中" : "检查状态";
            u.line(a,65);
            LinearLayout notice = row(a,"dot","常驻通知",MINT,GREEN,this::statusOptions);
            value(notice,detail,statusRunning && notices ? MUTED : GREEN);
            LinearLayout safety = u.add(a,u.pad(u.row(),16,12),0);
            safety.setBackground(u.box(0xffedf6ef,18));
            u.flex(safety,u.text(protectedTask() ? "防误清理已开 · 离开后不留任务卡" : "防误清理已关 · 保留最近任务卡",13,GREEN,true));
            u.glyph(safety,"next",GREEN,15);
            u.tap(safety,MINT,18,this::recentChoice);
        }
        if (interrupted || state==GuardState.WAITING || backup || paused || checking) {
            TextView tip = u.add(a,u.text(paused ? "守护已关，打开应用无需学习。名单、权限设置和学习记录会保留。" :
                    limited ? "还没检测到应用切换，备用守护可能未生效。点这里重新检测。" :
                    checking ? "无障碍暂时断开，正在检查备用守护能否识别应用切换。" :
                    backup ? GuardStatusService.backupDetail() : state == GuardState.DETACHED ?
                    "系统开关已开启，但服务已断开。可启用备用守护，或前往设置重开无障碍。" : interrupted ?
                    "系统已关闭无障碍服务。名单和规则已保留，点上方「恢复守护」即可重新授权。" :
                    "正在确认系统连接，名单和学习规则已保留。",13,MUTED,false),0);
            tip.setPadding(u.d(16),0,u.d(16),u.d(15));tip.setLineSpacing(u.d(3),1);
            if (!paused) u.tap(tip,Color.TRANSPARENT,18,backup || limited || checking ? this::backupOptions : this::permission);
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
        value(row(b,"time","重复验证",0xfffce7e4,0xffc05847,this::chooseMinutes),min==0 ? "仅重新启动" : min<0 ? "每次切回" : min+" 分钟后",MUTED);
        if (!selected.isEmpty()) {
            boolean pauseVideo = Store.pauseVideoEnabled(this);
            int videos=0;
            if (pauseVideo) for (String pkg:selected) if (Store.pauseVideo(this,pkg)) videos++;
            u.line(b,65);
            value(row(b,"pause","学习时暂停视频",0xffe3f1ff,0xff3971aa,this::videoOptions),
                    !pauseVideo ? "已关闭" : videos==0 ? "选择应用" : videos+" 个应用",pauseVideo ? GREEN : MUTED);
            u.line(b,65);
            value(row(b,"book","先学再开",MINT,GREEN,this::pinShortcut),"添加桌面入口",GREEN);
        }
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException unavailable) { version = ""; }
        LinearLayout more = card(body);
        value(row(more,"download","检查更新",MINT,GREEN,updates::check),"v"+version,GREEN);
        u.line(more,65);
        value(row(more,"info","关于先学一下",0xffe3f1ff,0xff3971aa,this::about),"项目主页",MUTED);
        LinearLayout bottom = u.footer(page);
        if (active) {
            LinearLayout actions = u.add(bottom,u.row(),0);
            TextView practice = u.fit(actions,u.pad(u.center(u.text("开始练习",16,GREEN,true)),17,14));
            practice.setMinHeight(u.d(56));
            u.tap(practice,MINT,19,()->practice(false));
            u.gap(actions,10);
            u.flex(actions,u.button("关闭页面，继续守护",this::closePage));
        } else u.add(bottom,u.button("开始练习",()->practice(false)),0);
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
            if (Store.enabled(this) && !Store.targets(this).isEmpty() && state != GuardState.ACTIVE && !GuardStatusService.usingBackup() && state != GuardState.WAITING) permission();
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
        boolean connected = GateService.connected();
        boolean waiting = !connected && Boolean.TRUE.equals(GateService.authorized(this));
        if (!Store.enabled(this)) {
            Sheet paused=new Sheet("应用守护已关闭","打开首页的应用守护总开关即可恢复拦截。你也可以单独管理系统的无障碍授权。");
            paused.action("恢复应用守护",()->{Store.enable(this,true);home();},true);
            paused.action("系统无障碍设置",this::settings,false);
            paused.action("系统拒绝授权？",this::restrictedSettings,false);
            paused.show();
            return;
        }
        if (waiting) {
            boolean backup=GuardStatusService.usingBackup();
            Sheet waitingSheet = new Sheet(backup ? "备用守护中" : "恢复应用守护",
                    backup ? "正在使用备用检测。主服务恢复连接后自动切回。点「管理备用守护」查看检测结果。" :
                    "无障碍已授权，系统还没有连接。设置备用守护后，再次打开本应用便可接替。也可以在系统设置中关闭再开启本服务。");
            waitingSheet.action(backup ? "管理备用守护" : "设置备用守护",this::backupOptions,true);
            waitingSheet.action("暂停守护",()->{ Store.enable(this,false); home(); },false);
            waitingSheet.action("系统无障碍设置",this::settings,false);
            waitingSheet.action("系统拒绝授权？",this::restrictedSettings,false);
            waitingSheet.show();
            return;
        }
        if (!connected && (state==GuardState.INTERRUPTED || state==GuardState.UNKNOWN)) {
            Sheet retry = new Sheet("恢复应用守护",
                "选中的应用和学习规则已保留。请在系统无障碍设置中检查「先学一下」的开关。服务只在本机识别前台应用，不读取屏幕内容。\n\n关闭页面时请用首页的「关闭页面，继续守护」或返回键。部分手机上划清理任务会关闭无障碍服务。");
            retry.action("前往无障碍设置",this::settings,true);
            retry.action("系统拒绝授权？",this::restrictedSettings,false);
            retry.action("查看后台运行设置",this::backgroundHelp,false);
            retry.show();
            return;
        }
        Sheet sheet = new Sheet(connected ? "管理应用守护" : "开启应用守护",
            "打开所选应用时，无障碍服务识别前台应用并显示学习卡。可随时返回桌面。不读取屏幕内容。学习和守护离线运行，仅手动更新时联网。守护时默认使用前台服务，常驻通知可单独关闭。"
            + (connected ? "\n\n暂停守护会保留学习记录。也可在系统设置里关闭服务。"
                : "\n\n在系统的无障碍设置里找到「先学一下」，打开服务开关。部分手机将它放在「已下载的应用」中。"));
        if (connected) {
            boolean on = Store.enabled(this);
            sheet.action(on?"暂停守护":"恢复守护",()->{ Store.enable(this,!on); home(); },true);
            sheet.action("查看后台运行设置",this::backgroundHelp,false);
            sheet.action("系统无障碍设置",this::settings,false);
        } else {
            sheet.action("同意并前往设置",()->{Store.enable(this,true);settings();},true);
            sheet.action("系统拒绝授权？",this::restrictedSettings,false);
            sheet.action("暂不开启",()->{},false);
        }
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
        boolean enabled=Store.backup(this);
        boolean ready=usage && overlay && notices;
        Sheet sheet=new Sheet("备用守护",
                "系统开关仍开着、无障碍却断开时，重新打开「先学一下」即可接替。主服务恢复后自动切回。"
                +"\n\n仅在接替时查看近期应用切换，不保存使用历史。备用守护会用悬浮窗显示学习页，可能稍有延迟并增加耗电。已授权悬浮窗时，主守护也会用它遮住状态栏背后的画面。若系统显示应用列表，请选择「先学一下」。"
                +"\n\n使用情况访问　"+(usage?"已允许":"待允许")
                +"\n悬浮窗　　　　　"+(overlay?"已允许":"待允许")
                +"\n常驻通知　　　　"+(notices && Store.showStatus(this)?"已开启":"待开启"));
        if (!usage) sheet.action("允许使用情况访问",()->grantBackup(Settings.ACTION_USAGE_ACCESS_SETTINGS),true);
        if (!overlay) sheet.action("允许显示在其他应用上层",()->grantBackup(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),usage);
        if (!notices) sheet.action("允许常驻通知",()->{
            configuringBackup=true;
            if (getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
                try {
                    systemPage(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                            .putExtra(Settings.EXTRA_CHANNEL_ID,GuardStatusService.CHANNEL));
                } catch (ActivityNotFoundException e) { requestNotices(); }
            } else requestNotices();
        },usage && overlay);
        if (ready && (!enabled || !Store.showStatus(this) || (!GateService.connected() && !GuardStatusService.usingBackup())))
            sheet.action(enabled && Store.showStatus(this) ? "重新启动备用守护" : "开启备用守护和常驻通知",()->{
                Store.backup(this,true);
                home();
            },true);
        if (enabled && ready && GuardStatusService.usingBackup()) {
            u.add(sheet.body,u.text(GuardStatusService.backupDetail(),14,INK,true),12);
            u.add(sheet.body,u.text("重启检测会结束本次免测。下次打开所选应用时将重新验证，学习进度和错题不变。",14,MUTED,false),6);
            sheet.action("重启检测并结束免测",()->{ GuardStatusService.retryBackup(this); home(); },true);
        }
        if (enabled) sheet.action("关闭备用守护",()->{Store.backup(this,false);home();},false);
        if (enabled && ready) sheet.action("管理系统权限",()->{
            systemPage(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+getPackageName())));
        },false);
        if (!enabled) sheet.action("暂不开启",()->{},false);
        sheet.show();
    }
    private void recentChoice() {
        Sheet sheet = new Sheet("防误清理",
                "部分手机上划任务卡会中断守护。开启后，守护期间所有页面都会从最近任务中隐藏。可从桌面或通知重新进入，未完成的练习和编辑会尽量保留。\n\n如需停止学习拦截，点「无障碍服务」里的「暂停守护」，或从通知栏暂停。");
        boolean on = Store.closeOnLeave(this);
        sheet.action(on ? "关闭防误清理，保留任务卡" : "开启防误清理",()->{
            Store.closeOnLeave(this,!on);
            home();
        },true);
        sheet.action("保持现状",()->{},false);
        sheet.show();
    }
    private void about() {
        Sheet sheet = new Sheet("先学一下 · StepLearn",
                "守护名单、学习进度和错题只保存在这台设备上。学习和守护无需网络。可选的备用守护只在无障碍已授权但未连接时检测近期前台切换，不保存使用历史。\n\n仅在你主动检查或下载更新时，应用才会访问发布站点和备用下载源。请求不附带应用名单、学习记录和设备标识。安装前会核验安装包和签名，最后由你在系统界面确认。");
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
    private void statusOptions() {
        boolean notifications = getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
        boolean enabled = Store.showStatus(this);
        Sheet sheet = new Sheet("常驻通知",
                "守护期间使用前台服务，通知栏可查看状态、暂停守护。建议在 ColorOS 上开启。关闭常驻通知也会停用备用守护。后台运行可能增加少量耗电。"
                + (notifications ? "" : "\n\n系统尚未允许通知，允许后可在通知栏查看状态。"));
        if (!notifications || !enabled || !GuardStatusService.running()) {
            sheet.action(!notifications ? "允许通知" : "开启常驻通知",()->{
                Store.showStatus(this,true);
                if (!notifications) requestNotices();
                home();
            },true);
        }
        if (enabled) sheet.action("关闭常驻通知",()->{Store.showStatus(this,false);home();},false);
        sheet.action("查看后台运行设置",this::backgroundHelp,false);
        sheet.show();
    }
    private void requestNotices() {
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
        } catch (ActivityNotFoundException unavailable) { backgroundHelp(); }
    }
    private void backgroundHelp() {
        Sheet help = new Sheet("关闭页面后继续守护","请在首页用「关闭页面，继续守护」或返回键退出。若清理后台后守护中断，可在应用详情的耗电管理中允许后台运行，或在最近任务中锁定「先学一下」。\n\n这些设置可能增加耗电。若系统开关已开但未连接，可配置备用守护。主动关闭无障碍会同时停止两种守护。");
        help.action("打开应用详情",()->{
            try { systemPage(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+getPackageName()))); }
            catch (ActivityNotFoundException ex) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        },true);
        help.show();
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
            if ("minutes".equals(key) && value==Visits.DEFAULT_RULE) {
                u.fit(option,u.text("默认",13,chosen ? GREEN : MUTED,true));
                u.gap(option,8);
            }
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
    private void videoOptions() {
        Sheet sheet = new Sheet("学习时暂停视频","学习时将勾选的应用切到后台，尝试暂停视频。通过后点「继续使用」回到原页面，是否续播由播放器决定。");
        LinearLayout control = u.add(sheet.body,u.pad(u.row(),14,12),0);
        u.flex(control,u.text("暂停视频总开关",16,INK,true));
        Switch master = u.fit(control,new Switch(this));
        master.setContentDescription("暂停视频总开关");
        master.setChecked(Store.pauseVideoEnabled(this));
        u.tap(control,MINT,16,master::toggle);
        u.add(sheet.body,u.text("关闭后，不再切后台或申请音频焦点。学习和测验照常进行，以下选择会保留。",14,MUTED,false),10);
        List<Runnable> refreshChoices = new ArrayList<>();
        for (String pkg : new TreeSet<>(Store.targets(this))) {
            String label = Store.label(this,pkg);
            LinearLayout item = u.add(sheet.body,u.pad(u.row(),14,9),8);
            u.add(item,u.appIcon(pkg),34,34,0,0);
            u.gap(item,12);
            u.flex(item,u.single(u.text(label,16,INK,true)));
            Switch toggle = u.fit(item,new Switch(this));
            toggle.setContentDescription(label);
            toggle.setChecked(Store.pauseVideo(this,pkg));
            toggle.setOnCheckedChangeListener((v,on)->Store.pauseVideo(this,pkg,on));
            u.tap(item,BG,16,toggle::toggle);
            Runnable refresh = () -> {
                boolean enabled = master.isChecked();
                item.setEnabled(enabled);
                toggle.setEnabled(enabled);
                item.setAlpha(enabled ? 1f : .55f);
            };
            refreshChoices.add(refresh);
            refresh.run();
        }
        master.setOnCheckedChangeListener((v,on)->{
            Store.pauseVideoEnabled(this,on);
            for (Runnable refresh : refreshChoices) refresh.run();
        });
        u.add(sheet.body,u.text("想避免开头的一小段声音？可用「先学再开」添加桌面入口。",14,MUTED,false),18);
        sheet.action("完成",()->{},true);
        sheet.dialog.setOnDismissListener(d->{
            if (!isFinishing() && !isDestroyed() && current==Page.HOME) home();
        });
        sheet.show();
    }
    private void pinShortcut() {
        Sheet sheet = new Sheet("先学再开","选一个应用添加桌面快捷方式。守护开启时，每次点这个入口都会先测验，答对后才启动应用。关闭守护后可直接打开应用。");
        for (String pkg : new TreeSet<>(Store.targets(this))) {
            LinearLayout item = u.add(sheet.body,u.pad(u.row(),14,10),8);
            u.add(item,u.appIcon(pkg),34,34,0,0);
            u.gap(item,12);
            u.flex(item,u.text(Store.label(this,pkg),16,INK,true));
            u.fit(item,u.text("添加",15,GREEN,true));
            u.tap(item,BG,16,()->{sheet.dialog.dismiss(); StudyShortcut.pin(this,pkg);});
        }
        sheet.show();
    }

    private void chooseMinutes() {
        options("重复验证","默认仅在识别到应用重新启动时学习。通过后切后台、换应用或切小窗都不重测。系统未报告关闭时，可能沿用上次通过状态。","minutes",
             new String[]{"仅重新启动时学习","每次切回都要学","5 分钟内免测","15 分钟内免测","30 分钟内免测","60 分钟内免测"},
             new int[]{Visits.SESSION,Visits.EVERY_ENTRY,5,15,30,60},Store.minutes(this));
    }
}
