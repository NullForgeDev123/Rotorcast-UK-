package uk.rotorcast.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

abstract class Screen extends Activity {
    static final int INK=0xff112c49, MUTED=0xff50677e, BLUE=0xff075bda, PALE=0xffecf4ff,
            LINE=0xffd6e1ed, WHITE=Color.WHITE, AMBER=0xff96420d, PEACH=0xfffff1df,
            GREEN=0xff086245, MINT=0xffdff7ed;
    ScrollView scroll;
    LinearLayout page,body;
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    LinearLayout.LayoutParams size(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    void top(View v,int margin){((LinearLayout.LayoutParams)v.getLayoutParams()).topMargin=dp(margin);}
    void weight(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));}
    GradientDrawable surface(int color,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke);
        return d;
    }
    void pad(View v,int x,int y){v.setPaddingRelative(dp(x),dp(y),dp(x),dp(y));}
    LinearLayout box(LinearLayout parent,boolean row){
        LinearLayout v=new LinearLayout(this);v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)v.setGravity(Gravity.CENTER_VERTICAL);
        if(parent!=null)parent.addView(v,size(MATCH_PARENT,WRAP_CONTENT));
        return v;
    }
    TextView label(LinearLayout parent,String text,int sp,int col,boolean bold){
        TextView v=new TextView(this);
        v.setText(text);v.setTextColor(col);v.setTextSize(sp);v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        if(sp>=22)v.setLetterSpacing(-.035f);
        v.setLineSpacing(0,1.09f);
        parent.addView(v,size(parent.getOrientation()==LinearLayout.HORIZONTAL?WRAP_CONTENT:MATCH_PARENT,WRAP_CONTENT));
        return v;
    }
    void icon(TextView v,int id,int col,boolean end){
        Drawable d=getDrawable(id).mutate();d.setTint(col);d.setBounds(0,0,dp(20),dp(20));
        Drawable[] ds=v.getCompoundDrawablesRelative();ds[end?2:0]=d;
        v.setCompoundDrawablesRelative(ds[0],null,ds[2],null);v.setCompoundDrawablePadding(dp(9));
    }
    TextView action(LinearLayout parent,String text,int fg,int bg,int sp,Runnable onClick){
        TextView v=label(parent,text,sp,fg,true);
        v.setGravity(Gravity.CENTER);v.setMinHeight(dp(48));pad(v,12,10);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x250966d3),
                surface(bg,15,bg==WHITE?LINE:0),surface(WHITE,15,0)));
        v.setOnClickListener(b->onClick.run());v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            public void onInitializeAccessibilityNodeInfo(View view,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(view,info);info.setClassName(Button.class.getName());
            }
        });
        return v;
    }
    TextView selector(LinearLayout parent,String text,int symbol,Runnable onClick){
        TextView v=action(parent,text,INK,WHITE,16,onClick);
        v.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);v.setMinHeight(dp(54));top(v,10);
        icon(v,symbol,BLUE,false);icon(v,R.drawable.down,MUTED,true);return v;
    }
    void setScreen(){
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setBackgroundColor(WHITE);
        page=box(null,false);page.setBackgroundColor(WHITE);
        scroll.addView(page,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        if(Build.VERSION.SDK_INT>=35){
            scroll.setOnApplyWindowInsetsListener((v,w)->{
                Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom);return w;
            });
        }
        setContentView(scroll);
    }
    void layout(boolean start,Runnable checks){
        page.removeAllViews();
        FrameLayout hero=new FrameLayout(this);
        int height=dp(start?254:179);
        page.addView(hero,size(MATCH_PARENT,height));
        ImageView image=new ImageView(this){
            @Override protected void onSizeChanged(int w,int h,int ow,int oh){
                super.onSizeChanged(w,h,ow,oh);
                Drawable d=getDrawable();
                float scale=Math.max((float)w/d.getIntrinsicWidth(),(float)h/d.getIntrinsicHeight());
                Matrix m=new Matrix();m.setScale(scale,scale);
                m.postTranslate((w-d.getIntrinsicWidth()*scale)*.96f,(h-d.getIntrinsicHeight()*scale)*.33f);
                setImageMatrix(m);
            }
        };
        image.setScaleType(ImageView.ScaleType.MATRIX);image.setImageResource(R.drawable.lakes);
        hero.addView(image,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout nav=box(null,true);pad(nav,17,10);
        hero.addView(nav,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.ic_rotor);
        nav.addView(mark,size(dp(31),dp(31)));
        TextView brand=label(nav,"Rotorcast",22,INK,true);pad(brand,8,0);weight(brand);
        TextView safety=action(nav,"UK checks",INK,0xf4ffffff,14,checks);safety.setMinHeight(dp(44));
        body=box(page,false);body.setBackground(surface(WHITE,25,0));top(body,-22);
        int horizontal=Math.max(18,(getResources().getConfiguration().screenWidthDp-540)/2);
        pad(body,horizontal,22);scroll.scrollTo(0,0);
    }
    void link(String url){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(ActivityNotFoundException e){Toast.makeText(this,"No browser installed.",Toast.LENGTH_SHORT).show();}
    }
}
