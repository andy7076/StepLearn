package cn.step.learn;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Window;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import static cn.step.learn.Ui.*;

/** One foreground update flow. A manual check supersedes the silent launch check. */
final class UpdateManager {
    private final Activity activity;
    private final Ui ui;
    private final UpdateClient client;
    private final UpdateReminder reminder = new UpdateReminder();
    private final SharedPreferences prompts;
    private Dialog dialog;
    private LinearLayout body;
    private ExecutorService worker;
    private boolean disposed, external, waitingPermission;
    private UpdateRelease release;
    private File apk;

    UpdateManager(Activity activity) {
        this.activity=activity;
        ui=new Ui(activity);
        client=new UpdateClient(activity);
        prompts=activity.getSharedPreferences("update_prompts",Activity.MODE_PRIVATE);
    }

    boolean isBusy() { return dialog!=null || external; }

    private boolean canPrompt(BooleanSupplier homeReady) {
        return !disposed && !isBusy() && !activity.isFinishing() && !activity.isDestroyed()
                && activity.hasWindowFocus() && homeReady.getAsBoolean();
    }

    /** Called only by MainActivity, never by a study shortcut. */
    void checkOnLaunch(BooleanSupplier homeReady) {
        if (!canPrompt(homeReady)) return;
        if (!reminder.begin()) {
            showReminder();
            return;
        }
        run(job -> {
            UpdateRelease found=client.latest();
            activity.runOnUiThread(()->{
                if (disposed || worker!=job || activity.isFinishing() || activity.isDestroyed()) return;
                reminder.receive(found,client.currentCode(),prompts.getLong("code",0),
                        prompts.getLong("time",0),System.currentTimeMillis());
                if (canPrompt(homeReady)) showReminder();
            });
        });
    }

    private void showReminder() {
        UpdateRelease found=reminder.take();
        if (found==null) return;
        try {
            openDialog();
            available(found);
        } catch (android.view.WindowManager.BadTokenException detached) {
            close();
        }
    }

    void check() {
        if (disposed || isBusy() || activity.isFinishing() || activity.isDestroyed()) return;
        reminder.cancel();
        openDialog();
        startCheck();
    }

    private void openDialog() {
        dialog=new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(activity);
        body=ui.pad(ui.col(),22,20);
        scroll.setBackground(ui.box(WHITE,24));
        scroll.addView(body);
        dialog.setContentView(scroll);
        dialog.setOnCancelListener(d -> { if (d==dialog) close(); });
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setGravity(Gravity.BOTTOM);
        dialog.show();
        w.setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels-ui.d(16),ui.d(550)),WRAP);
        android.view.WindowManager.LayoutParams params = w.getAttributes();
        params.y=ui.d(10);
        w.setAttributes(params);
    }

    void onResume() {
        external=false;
        if (waitingPermission && dialog!=null) {
            waitingPermission=false;
            ready(true);
        }
    }

    void dispose() {
        disposed=true;
        reminder.cancel();
        close();
    }

    private void close() {
        if (worker!=null) worker.shutdownNow();
        worker=null;
        if (dialog!=null) dialog.dismiss();
        dialog=null;
        waitingPermission=false;
        release=null;
        apk=null;
    }

    private void page(String title, String detail) {
        body.removeAllViews();
        ui.fit(body,ui.chip("当前版本  "+client.currentVersion(),GREEN,MINT));
        ui.add(body,ui.text(title,22,INK,true),16);
        ui.add(body,ui.text(detail,15,MUTED,false),9).setLineSpacing(ui.d(4),1);
        ui.gap(body,8);
    }

    private void action(String name, Runnable click, boolean primary) {
        TextView button=primary ? ui.button(name,click) : ui.pad(ui.center(ui.text(name,16,GREEN,true)),12,14);
        if (!primary) ui.tap(button,MINT,18,click);
        ui.add(body,button,9);
    }

    private ProgressBar pending(String title,String text,boolean determinate) {
        page(title,text);
        ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(!determinate);
        bar.setMax(100);
        ui.add(body,bar,MATCH,14,0,10);
        if (!determinate) action("取消",this::close,false);
        return bar;
    }

    private interface Work { void run(ExecutorService job) throws Exception; }

    private void run(Work work) {
        if (worker!=null) worker.shutdownNow();
        ExecutorService job=Executors.newSingleThreadExecutor();
        worker=job;
        job.execute(()->{
            try { work.run(job); }
            // post() delivers errors only to an open manual dialog, never during silent checks.
            catch (Exception failure) { post(job,()->error(failure)); }
            finally { job.shutdown(); }
        });
    }

    private void post(ExecutorService job, Runnable update) {
        activity.runOnUiThread(()->{
            if (!disposed && worker==job && dialog!=null && dialog.isShowing()
                    && !activity.isFinishing() && !activity.isDestroyed()) update.run();
        });
    }

    private void startCheck() {
        release=null;
        apk=null;
        pending("正在检查更新","正在查询最新版本。不会上传应用名单或学习记录。",false);
        run(job -> {
            UpdateRelease found=client.latest();
            post(job,()->{
                if (found.code<=client.currentCode()) {
                    page("暂无新版本","已检查可用的更新源，当前没有可安装的更新。");
                    action("知道了",this::close,true);
                    return;
                }
                available(found);
            });
        });
    }

    private void available(UpdateRelease found) {
        release=found;
        page("发现新版本 "+found.version,found.notes.isEmpty() ? "新版本已可下载。" : found.notes);
        String size = found.size<1024*1024 ? ((found.size+1023)/1024)+" KB"
                : String.format(Locale.ROOT,"%.1f MB",found.size/1048576.0);
        action("下载更新  ·  "+size,this::download,true);
        action("稍后再说",this::close,false);
        prompts.edit().putLong("code",found.code).putLong("time",System.currentTimeMillis()).apply();
    }

    private void download() {
        UpdateRelease item=release;
        ProgressBar bar=pending("正在下载 "+item.version,"下载完成后会核对文件、应用包名、版本和签名。",true);
        TextView percent=ui.add(body,ui.center(ui.text("0%",14,GREEN,true)),5);
        action("取消下载",this::close,false);
        run(job->{
            File file=client.download(item,value->post(job,()->{
                bar.setProgress(value);
                percent.setText(value==100 ? "正在校验安装包…" : value+"%");
            }));
            post(job,()->{ apk=file; ready(false); });
        });
    }

    private boolean mayInstall() {
        try { return activity.getPackageManager().canRequestPackageInstalls(); }
        catch (SecurityException unavailable) { return false; }
    }

    private void ready(boolean returned) {
        if (mayInstall()) {
            page("安装包已校验","即将打开系统安装器，将「先学一下」更新至 "+release.version+"。可在系统确认页取消。");
            action("打开安装器",this::install,true);
        } else {
            page(returned ? "尚未获得安装权限" : "安装包已校验",
                    "如需继续，请在系统设置中允许「先学一下」安装应用。返回后点击「打开安装器」，安装完成后可关闭此权限。");
            action("前往安装权限设置",this::permission,true);
        }
        action("取消",this::close,false);
    }

    private void permission() {
        try {
            external=true;
            waitingPermission=true;
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:"+activity.getPackageName())));
        } catch (RuntimeException unavailable) {
            external=waitingPermission=false;
            installerError();
        }
    }

    private void install() {
        if (!mayInstall()) { ready(true); return; }
        UpdateRelease item=release;
        File file=apk;
        pending("正在确认安装包","再次检查本地文件和应用签名。",false);
        run(job->{
            client.verify(file,item);
            post(job,()->{
                if (!dialog.getWindow().getDecorView().hasWindowFocus()) { ready(false); return; }
                Uri uri=UpdateProvider.uri(file);
                Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,UpdateProvider.MIME)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("StepLearn",uri));
                try {
                    external=true;
                    activity.startActivity(intent);
                    close();
                } catch (RuntimeException unavailable) {
                    external=false;
                    installerError();
                }
            });
        });
    }

    private void error(Exception failure) {
        if (failure instanceof UpdateClient.InvalidApk) {
            page("安装包未通过校验","文件与发布信息或当前应用的签名不匹配。已停止更新，请勿卸载原应用。");
        } else if (release!=null) {
            page("下载未完成","请检查网络连接和可用存储空间后再试。");
        } else {
            page("暂时无法检查更新","未获取到有效的版本信息。请检查网络连接或稍后重试。");
        }
        action("重新检查",this::startCheck,true);
        action("查看项目主页",this::homepage,false);
        action("关闭",this::close,false);
    }

    private void installerError() {
        page("无法打开系统安装器","请检查手机是否允许安装应用，或前往项目主页查看安装说明。");
        action("查看项目主页",this::homepage,true);
        action("关闭",this::close,false);
    }

    private void homepage() {
        try {
            Uri homepage=Uri.parse(UpdateRelease.endpoint(UpdateSources.home()).toString());
            external=true;
            activity.startActivity(new Intent(Intent.ACTION_VIEW,homepage));
            close();
        } catch (IOException | RuntimeException unavailable) {
            external=false;
            Toast.makeText(activity,"未找到可用的浏览器",Toast.LENGTH_SHORT).show();
        }
    }
}
