package cn.step.learn;

import android.content.*;
import android.content.pm.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.text.Collator;
import java.util.*;

import static cn.step.learn.Ui.*;

final class AppPicker {
    private final Ui u;
    private final Set<String> selected;
    private final List<Entry> all = new ArrayList<>(), visible = new ArrayList<>();
    private final TextView save, empty;
    private final EditText search;
    private final Adapter adapter = new Adapter();
    private static final class Entry {
        final String pkg, label;
        Entry(String pkg, String label) { this.pkg=pkg; this.label=label; }
    }
    AppPicker(Ui u, LinearLayout page, Runnable done) {
        this.u = u;
        selected = Store.targets(u.c);
        LinearLayout middle = u.add(page,u.col(),MATCH,0,1,0);
        middle.setPadding(u.d(20),0,u.d(20),0);
        LinearLayout bar = u.add(middle,u.pad(u.row(),16,3),10);
        bar.setBackground(u.box(WHITE,16));
        u.glyph(bar,"search",MUTED,21); u.gap(bar,10);
        search = u.flex(bar,new EditText(u.c)); search.setSingleLine();
        search.setHint("搜索应用名称"); search.setTextSize(16);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE);
        search.setTextColor(INK); search.setHintTextColor(MUTED);
        search.setBackground(null); search.setMinHeight(u.d(45));
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.addTextChangedListener(new TextWatcher(){
            public void onTextChanged(CharSequence s,int a,int b,int c) { filter(); }
            public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            public void afterTextChanged(Editable e) {}
        });
        u.add(middle,u.text("打开勾选的应用前，需要先通过测验。",14,MUTED,false),16);
        ListView list = u.add(middle,new ListView(u.c),MATCH,0,1,14);
        list.setDivider(null); list.setBackground(u.box(WHITE,20));
        list.setClipToOutline(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->{
            String pkg = visible.get(i).pkg;
            if (!selected.remove(pkg)) selected.add(pkg);
            update();
        });
        empty = u.add(middle,u.center(u.text("正在读取应用…",16,MUTED,false)),MATCH,0,1,0);
        list.setEmptyView(empty);
        save = u.add(u.footer(page),u.button("请稍候",()->{
            Store.select(u.c,selected); done.run();
        }),0);
        save.setEnabled(false);
        new Thread(()->{
            List<Entry> found = new ArrayList<>();
            PackageManager pm = u.c.getPackageManager();
            Set<String> seen = Store.exclusions(u.c);
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            Set<String> available = new HashSet<>();
            for (ResolveInfo info : pm.queryIntentActivities(launcher,0)) {
                String pkg = info.activityInfo.packageName;
                if (seen.add(pkg)) {
                    found.add(new Entry(pkg,info.loadLabel(pm).toString()));
                    available.add(pkg);
                }
            }
            Collator collator = Collator.getInstance(Locale.CHINA);
            found.sort((a,b)->{
                int cmp = Boolean.compare(selected.contains(b.pkg),selected.contains(a.pkg));
                return cmp!=0 ? cmp : collator.compare(a.label,b.label);
            });
            page.post(()->{
                if (!page.isAttachedToWindow()) return;
                selected.retainAll(available);
                all.addAll(found); filter(); update();
                save.setEnabled(true);
            });
        },"InstalledApps").start();
    }
    private void update() {
        save.setText(selected.isEmpty() ? "保存选择" : "保存选择  ·  "+selected.size()+" 个应用");
        adapter.notifyDataSetChanged();
    }
    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        for (Entry a : all)
            if (a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.toLowerCase(Locale.ROOT).contains(q)) visible.add(a);
        empty.setText(all.isEmpty() ? "没有可选择的应用" : "没有找到匹配的应用");
        adapter.notifyDataSetChanged();
    }
    private final class Adapter extends BaseAdapter {
        public int getCount() { return visible.size(); }
        public Entry getItem(int i) { return visible.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i,View convert,ViewGroup parent) {
            Entry a = getItem(i);
            LinearLayout row = u.pad(u.row(),16,12);
            u.add(row,u.appIcon(a.pkg),39,39,0,0); u.gap(row,14);
            u.flex(row,u.single(u.text(a.label,16,INK,true)));u.gap(row,8);
            boolean chosen = selected.contains(a.pkg);
            FrameLayout f = u.add(row,new FrameLayout(u.c),26,26,0,0);
            f.setBackground(u.box(chosen ? GREEN : WHITE,14,chosen ? GREEN : 0xffb6c4bc));
            if (chosen) f.addView(u.mark("check",WHITE), new FrameLayout.LayoutParams(u.d(18),u.d(18),Gravity.CENTER));
            row.setContentDescription(a.label+(chosen ? "，已勾选" : "，未勾选"));
            return row;
        }
    }
}
