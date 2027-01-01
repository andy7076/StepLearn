package cn.step.learn;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

final class Ui {
    static final int BG = 0xfff6f7f2, INK = 0xff182f2a, MUTED = 0xff60716a, SOFT = 0xffe7ebe5;
    static final int GREEN = 0xff007859, MINT = 0xffdff4e9, SUN = 0xffffde79, WHITE = Color.WHITE;
    static final int RED = 0xffba412f, PINK = 0xffffebe7;
    static final int MATCH = -1, WRAP = -2;
    final Context c;
    Ui(Context c) { this.c = c; }
    int d(float n) { return Math.round(n*c.getResources().getDisplayMetrics().density); }
    private int scale(int n) { return n > 0 ? d(n) : n; }
    GradientDrawable box(int color, int radius) { return box(color,radius,0); }
    GradientDrawable box(int color, int radius, int line) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(d(radius));
        if (line != 0) g.setStroke(d(1),line);
        return g;
    }
    void tap(View v, int color, int radius, Runnable action) {
        Drawable bg = v.getBackground();
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(color == GREEN ? 0x28ffffff : 0x1510493d),
            bg == null ? box(color,radius) : bg, box(WHITE,radius)));
        v.setOnClickListener(view -> action.run());
        v.setFocusable(true);
    }
    <T extends View> T pad(T v, int x,int y) { v.setPadding(d(x), d(y), d(x), d(y)); return v; }
    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    LinearLayout col() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    <T extends View> T add(LinearLayout l, T child, int width, int height, float weight, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(scale(width),scale(height),weight);
        p.topMargin = d(top);
        l.addView(child,p); return child;
    }
    <T extends View> T add(LinearLayout l,T child,int top) { return add(l,child,MATCH,WRAP,0,top); }
    <T extends View> T fit(LinearLayout l,T child) { return add(l,child,WRAP,WRAP,0,0); }
    <T extends View> T flex(LinearLayout l,T child) { return add(l,child,0,WRAP,1,0); }
    void gap(LinearLayout l,int size) { add(l,new Space(c),size,size,0,0); }
    void line(LinearLayout l,int indent) {
        View divider = new View(c); divider.setBackgroundColor(SOFT);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH,d(.7f));
        p.leftMargin = d(indent); p.rightMargin=d(16); l.addView(divider,p);
    }
    TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP,size); t.setTextColor(color);
        t.setIncludeFontPadding(false); t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        return t;
    }
    TextView single(TextView t) { t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END); return t; }
    TextView center(TextView t) { t.setGravity(Gravity.CENTER); return t; }
    TextView chip(String s, int ink, int fill) {
        TextView t = pad(center(text(s,13,ink,true)),12,7);
        t.setBackground(box(fill,24)); return t;
    }
    TextView button(String s, Runnable click) {
        TextView t = pad(center(text(s,17,WHITE,true)),16,15);
        t.setMinHeight(d(56)); tap(t,GREEN,19,click); return t;
    }
    LinearLayout footer(LinearLayout page) {
        LinearLayout base = add(page,col(),0);
        base.setPadding(d(20),d(10),d(20),d(16)); return base;
    }
    LinearLayout scroll(LinearLayout page) {
        ScrollView sv = add(page,new ScrollView(c),MATCH,0,1,0);
        sv.setFillViewport(true); sv.setVerticalScrollBarEnabled(false);
        LinearLayout content = col();
        content.setPadding(d(20),0,d(20),d(12));
        sv.addView(content,new ScrollView.LayoutParams(MATCH,WRAP));
        return content;
    }
    ImageView appIcon(String pkg) {
        ImageView im = new ImageView(c);
        try { im.setImageDrawable(c.getPackageManager().getApplicationIcon(pkg)); }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        return im;
    }
    View mark(String name,int color) { return new Glyph(c,name,color); }
    View glyph(LinearLayout row,String name, int color,int size) {
        return add(row,mark(name,color),size,size,0,0);
    }
    View tile(String name,int ink,int fill) {
        FrameLayout f = new FrameLayout(c); f.setBackground(box(fill,13));
        f.addView(mark(name,ink),new FrameLayout.LayoutParams(d(22),d(22),Gravity.CENTER));
        return f;
    }
    // Full-width on phones, centered column on tablets and landscape.
    LinearLayout mount(FrameLayout root) {
        root.removeAllViews();
        LinearLayout page = new LinearLayout(c) {
            @Override protected void onMeasure(int width, int height) {
                int size = Math.min(MeasureSpec.getSize(width),d(590));
                super.onMeasure(MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY),height);
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page,new FrameLayout.LayoutParams(MATCH,MATCH,Gravity.CENTER));
        return page;
    }

    static final class Glyph extends View {
        final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        final String name;
        Glyph(Context c,String name,int color) {
            super(c); this.name=name;
            ink.setColor(color); ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(1.85f);
            ink.setStrokeCap(Paint.Cap.ROUND); ink.setStrokeJoin(Paint.Join.ROUND);
        }
        void lines(Canvas cv,float... pts) {
            Path p=new Path(); p.moveTo(pts[0],pts[1]);
            for(int i=2;i<pts.length;i+=2)p.lineTo(pts[i],pts[i+1]);
            cv.drawPath(p,ink);
        }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv); cv.scale(getWidth()/24f,getHeight()/24f);
            switch(name) {
                case "next": lines(cv,9,5,16,12,9,19); break;
                case "back": lines(cv,15,5,8,12,15,19); break;
                case "x": lines(cv,6,6,18,18); lines(cv,18,6,6,18); break;
                case "check": lines(cv,4.5f,12,10,17.5f,20,6.5f); break;
                case "apps":
                    for(int i=3;i<=13;i+=10) for(int j=3;j<=13;j+=10)
                        cv.drawRoundRect(i,j,i+7,j+7,2,2,ink); break;
                case "more":
                    ink.setStyle(Paint.Style.FILL);
                    for(int x=5;x<=19;x+=7) cv.drawCircle(x,12,1.8f,ink);break;
                case "home":
                    lines(cv,2,11,12,3,22,11);lines(cv,5,9,5,21,10,21,10,15,14,15,14,21,19,21,19,9);break;
                case "book":
                    lines(cv,12,6,7,4,2,4,2,18,7,18,12,20,17,18,22,18,22,4,17,4,12,6,12,20);break;
                case "cards":
                    cv.drawRoundRect(3,7,18,21,2.4f,2.4f,ink);
                    lines(cv,7,3,19,3,21,5,21,16);lines(cv,7,12,14,12);lines(cv,7,16,11,16);break;
                case "time":
                    cv.drawCircle(12,12,9,ink);lines(cv,12,7,12,12,16,14);break;
                case "notes":
                    cv.drawRoundRect(4,3,20,21,3,3,ink);lines(cv,8,3,8,21);
                    lines(cv,12,3,12,11,14.5f,9,17,11,17,3);break;
                case "search":
                    cv.drawCircle(10.5f,10.5f,7.5f,ink); lines(cv,16,16,21,21);break;
                case "audio":
                    lines(cv,3,9,7,9,12,5,12,19,7,15,3,15,3,9);
                    cv.drawArc(10,7,17,17,-56,112,false,ink);
                    cv.drawArc(8,3,21,21,-50,100,false,ink);break;
                case "plus":lines(cv,5,12,19,12);lines(cv,12,5,12,19);break;
                case "download":
                    lines(cv,12,3,12,15); lines(cv,7,10,12,15,17,10);
                    lines(cv,4,15,4,20,20,20,20,15);break;
                case "stats":
                    lines(cv,4,19,20,19); lines(cv,6,15,6,11);
                    lines(cv,12,15,12,4); lines(cv,18,15,18,8); break;
                case "info":
                    cv.drawCircle(12,12,9,ink); lines(cv,12,11,12,16);
                    cv.drawCircle(12,7.5f,.4f,ink); break;
                case "dot": ink.setStyle(Paint.Style.FILL);cv.drawCircle(12,12,7,ink);break;
            }
        }
    }
}
