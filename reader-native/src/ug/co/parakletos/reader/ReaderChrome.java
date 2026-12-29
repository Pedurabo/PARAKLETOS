package ug.co.parakletos.reader;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Android-native presentation layer. Existing reader actions and data stay authoritative. */
final class ReaderChrome {
    private static final int NAVY=Color.rgb(16,31,54);
    private static final int GOLD=Color.rgb(212,175,85);
    private static final int HERO=Color.rgb(26,45,71);
    private static final int PAPER=Color.rgb(250,247,237);
    private static final int WHITE=Color.WHITE;
    private static final int MUTED=Color.rgb(86,100,115);
    private static final int LINE=Color.rgb(224,218,204);
    private final Activity activity;
    private final LinearLayout outer;
    private final View reader;
    private final TextView heading;
    private final Button originalSearch, originalSaved, originalSettings;
    private FrameLayout viewport;
    private ScrollView home;
    private TextView resumeTitle;
    private Button homeTab, bibleTab;

    ReaderChrome(Activity a, LinearLayout outer, View reader, TextView heading,
                         Button search, Button saved, Button settings) {
        this.activity=a; this.outer=outer; this.reader=reader; this.heading=heading;
        originalSearch=search; originalSaved=saved; originalSettings=settings;
    }

    private int dp(float n) {return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int border,float radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(color);d.setCornerRadius(dp(radius));
        if(border!=0)d.setStroke(dp(1),border); return d;
    }
    private Drawable touch(int color,int border,float radius){
        return new RippleDrawable(ColorStateList.valueOf(0x220f1f36),
            rounded(color,border,radius),rounded(WHITE,0,radius));
    }
    private LinearLayout stack(){
        LinearLayout v=new LinearLayout(activity);v.setOrientation(LinearLayout.VERTICAL);return v;
    }
    private TextView label(String text,int sp,int color,boolean strong){
        TextView t=new TextView(activity);t.setText(text);t.setTextSize(sp);t.setTextColor(color);
        if(strong)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }

    void mount(){
        // Retain the actual action buttons and their registered listeners; the new
        // navigation forwards only to these existing views, never to new data paths.
        outer.removeAllViews();
        outer.setBackgroundColor(NAVY);
        viewport=new FrameLayout(activity);
        outer.addView(viewport,new LinearLayout.LayoutParams(-1,0,1f));

        // Preserve existing Scripture display (including high-contrast/font preferences).
        FrameLayout card=new FrameLayout(activity);
        card.setBackground(rounded(PAPER,LINE,16));
        card.setClipToOutline(true);
        FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-1,-1);
        cp.setMargins(dp(8),dp(8),dp(8),dp(6));
        viewport.addView(card,cp);
        card.addView(reader,new FrameLayout.LayoutParams(-1,-1));
        styleReaderButtons(reader);

        home=makeHome();
        viewport.addView(home,new FrameLayout.LayoutParams(-1,-1));
        home.setVisibility(View.GONE);

        LinearLayout nav=new LinearLayout(activity);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(8),dp(6),dp(8),dp(6));
        nav.setBackground(rounded(NAVY,0,16));
        homeTab=tab("Home","home",()->showHome());
        bibleTab=tab("Bible","book",()->showReader());
        Button search=tab("Search","search",()->{
            if(!available())return; showReader();originalSearch.performClick();
        });
        Button saved=tab("Saved","saved",()->{
            if(!available())return; showReader();originalSaved.performClick();
        });
        for(Button b:new Button[]{homeTab,bibleTab,search,saved}){
            nav.addView(b,new LinearLayout.LayoutParams(0,-2,1f));
        }
        outer.addView(nav,new LinearLayout.LayoutParams(-1,-2));
        enabled(false);
        showHome();
    }

    private ScrollView makeHome(){
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(true);
        LinearLayout content=stack();
        content.setPadding(dp(18),dp(20),dp(18),dp(20));
        scroll.setBackgroundColor(NAVY); content.setBackgroundColor(NAVY);
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        TextView brand=label("PARAKLETOS",14,GOLD,true);brand.setLetterSpacing(.11f);
        content.addView(brand);
        TextView title=label("Walk in the Word",32,WHITE,false);
        title.setTypeface(Typeface.SERIF);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);
        tp.topMargin=dp(12);content.addView(title,tp);
        TextView description=label("World English Bible Updated  ·  Offline",15,PAPER,false);
        description.setPadding(0,dp(5),0,dp(16));content.addView(description);

        LinearLayout hero=card("book","Continue reading","Return to your current chapter",true,()->showReader());
        resumeTitle=(TextView)hero.getChildAt(2);
        resumeTitle.setTextSize(27);
        resumeTitle.setTypeface(Typeface.SERIF);
        content.addView(hero,cardParams());
        TextView library=label("Your library",19,WHITE,true);
        library.setPadding(0,dp(8),0,dp(14));
        content.addView(library);
        LinearLayout searchCard=card("search","Search","Words & passages",false,()->{
            if(!available())return; showReader();originalSearch.performClick();
        });
        LinearLayout savedCard=card("saved","Saved","Bookmarks & notes",false,()->{
            if(!available())return; showReader();originalSaved.performClick();
        });
        android.content.res.Configuration cfg=activity.getResources().getConfiguration();
        if(cfg.screenWidthDp>=360 && cfg.fontScale<=1.2f){
            LinearLayout row=new LinearLayout(activity);
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1f);
            left.rightMargin=dp(6);
            LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-2,1f);
            right.leftMargin=dp(6);
            left.height=right.height=-1;
            row.addView(searchCard,left);row.addView(savedCard,right);
            content.addView(row,cardParams());
        }else{
            content.addView(searchCard,cardParams());content.addView(savedCard,cardParams());
        }
        content.addView(card("type","Reading preferences","Text size, night mode & contrast",false,()->{
            showReader();originalSettings.performClick();
        }),cardParams());
        return scroll;
    }
    private LinearLayout.LayoutParams cardParams(){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin=dp(12);return p;
    }
    private LinearLayout card(String icon,String title,String subtitle,boolean hero,Runnable action){
        int ink=hero?WHITE:NAVY, secondary=hero?GOLD:MUTED;
        LinearLayout c=stack();c.setPadding(dp(18),dp(16),dp(18),dp(16));
        c.setMinimumHeight(dp(104));c.setBackground(touch(hero?HERO:PAPER,hero?GOLD:LINE,18));
        ImageView iv=new ImageView(activity);iv.setImageDrawable(new Icon(icon,hero?GOLD:NAVY,dp(24)));
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.addView(iv,new LinearLayout.LayoutParams(dp(24),dp(24)));
        TextView h=label(title,19,ink,true);h.setPadding(0,dp(9),0,0);c.addView(h);
        TextView sub=label(subtitle,14,secondary,false);sub.setPadding(0,dp(5),0,0);c.addView(sub);
        c.setFocusable(true);c.setClickable(true);
        c.setContentDescription(title+". "+subtitle);
        for(int i=0;i<c.getChildCount();i++)c.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.setOnClickListener(v->action.run());
        return c;
    }
    private Button tab(String title,String icon,Runnable action){
        Button b=new Button(activity);
        b.setText(title);b.setTextSize(13);b.setAllCaps(false);
        b.setTextColor(WHITE);b.setGravity(Gravity.CENTER);b.setPadding(0,dp(4),0,dp(4));
        b.setMinHeight(dp(48));b.setMinimumWidth(0);b.setMinimumHeight(dp(48));
        b.setBackground(touch(NAVY,0,12));b.setCompoundDrawablePadding(dp(4));
        b.setCompoundDrawablesWithIntrinsicBounds(null,new Icon(icon,WHITE,dp(22)),null,null);
        b.setOnClickListener(v->action.run());return b;
    }
    private boolean ready;
    void enabled(boolean value){
        ready=value;
        if(!value) reference("Preparing your Bible…");
    }
    void reference(String text){
        resumeTitle.setText(text);
        ((View)resumeTitle.getParent()).setContentDescription("Continue reading. "+text);
    }
    boolean reading(){return home.getVisibility()!=View.VISIBLE;}
    void showHome(){
        viewport.getChildAt(0).setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);select(true);
    }
    private boolean available(){
        if(!ready) Toast.makeText(activity,resumeTitle.getText(),Toast.LENGTH_SHORT).show();
        return ready;
    }
    void openSettings(){originalSettings.performClick();}
    void showReader(){
        home.setVisibility(View.GONE);
        viewport.getChildAt(0).setVisibility(View.VISIBLE);select(false);
    }
    private void select(boolean onHome){
        homeTab.setSelected(onHome);bibleTab.setSelected(!onHome);
        homeTab.setTextColor(onHome?GOLD:WHITE);
        bibleTab.setTextColor(onHome?WHITE:GOLD);
        homeTab.setBackground(touch(onHome?HERO:NAVY,0,12));
        bibleTab.setBackground(touch(onHome?NAVY:HERO,0,12));
        homeTab.setCompoundDrawablesWithIntrinsicBounds(null,new Icon("home",onHome?GOLD:WHITE,dp(22)),null,null);
        bibleTab.setCompoundDrawablesWithIntrinsicBounds(null,new Icon("book",onHome?WHITE:GOLD,dp(22)),null,null);
    }
    private void styleReaderButtons(View v){
        if(v instanceof Button){
            Button b=(Button)v; b.setAllCaps(false);b.setTextSize(14);b.setMinHeight(dp(48));
            b.setPadding(dp(6),dp(8),dp(6),dp(8)); b.setMinimumHeight(dp(48));b.setTextColor(NAVY);b.setBackground(touch(WHITE,LINE,12));
            String text=b.getText().toString();
            String icon=null;
            if(text.equals("Previous chapter"))icon="left";
            else if(text.equals("Next chapter"))icon="right";
            else if(text.equals("Book"))icon="book";
            else if(text.equals("Chapter"))icon="book";
            if(icon!=null){
                b.setCompoundDrawablePadding(dp(4));
                b.setCompoundDrawablesWithIntrinsicBounds(new Icon(icon,NAVY,dp(20)),null,null,null);
            }
        }
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)styleReaderButtons(g.getChildAt(i));
        }
    }
    private static final class Icon extends Drawable {
        final String name;final int color,size;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(String n,int c,int s){name=n;color=c;size=s;}
        @Override public int getIntrinsicWidth(){return size;}
        @Override public int getIntrinsicHeight(){return size;}
        @Override public void draw(Canvas canvas){
            Rect b=getBounds();canvas.save();canvas.translate(b.left,b.top);
            canvas.scale(b.width()/24f,b.height()/24f);
            p.setColor(color);p.setStrokeWidth(1.8f);p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            Path path=new Path();
            switch(name){
                case "home":path.moveTo(3,10);path.lineTo(12,3);path.lineTo(21,10);
                    path.lineTo(21,21);path.lineTo(14,21);path.lineTo(14,15);path.lineTo(10,15);
                    path.lineTo(10,21);path.lineTo(3,21);path.close();break;
                case "book":path.moveTo(12,5);path.cubicTo(8,3,5,3,3,4);
                    path.lineTo(3,19);path.cubicTo(7,18,10,19,12,21);
                    path.cubicTo(14,19,17,18,21,19);path.lineTo(21,4);
                    path.cubicTo(17,3,14,3,12,5);path.lineTo(12,21);break;
                case "search":canvas.drawCircle(10,10,6,p);path.moveTo(15,15);path.lineTo(21,21);break;
                case "saved":path.moveTo(6,3);path.lineTo(18,3);path.lineTo(18,21);
                    path.lineTo(12,17);path.lineTo(6,21);path.close();break;
                case "left":path.moveTo(15,5);path.lineTo(8,12);path.lineTo(15,19);break;
                case "right":path.moveTo(9,5);path.lineTo(16,12);path.lineTo(9,19);break;
                default:p.setStyle(Paint.Style.FILL);p.setTextSize(15);p.setTypeface(Typeface.DEFAULT_BOLD);
                    canvas.drawText("Aa",2,17,p);break;
            }
            canvas.drawPath(path,p);canvas.restore();
        }
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
