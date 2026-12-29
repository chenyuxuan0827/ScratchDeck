package com.nous.scratchdeck;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.*;
import android.widget.*;
import static com.nous.scratchdeck.ConsolePlan.Box;

/** Reflow existing views on window resize, including split-screen, without replacing either deck. */
public final class ConsoleView extends FrameLayout {
    static final int PINK=0xffff438d, CYAN=0xff3bdfef, WHITE=0xfff7f6fa, DIM=0xffaaaaba;
    final float density;
    final TextView brand,library,mixTitle,readout,cutA,cutB,center;
    final SeekBar cross;
    final View panel;
    final Channel[] channels=new Channel[2];
    final Blend blend;
    int lastW,lastH;
    MainActivity host;
    int px(int n){return Math.round(n*density);}
    <T extends View> T mount(T v){addView(v,new LayoutParams(1,1));return v;}
    TextView text(String title,int color){
        TextView v=mount(new TextView(getContext()));v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        v.setText(title);v.setTextColor(color);v.setGravity(Gravity.CENTER);v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;
    }
    void bg(View v,int fill,int border,int rad){
        GradientDrawable g=new GradientDrawable();g.setColor(fill);g.setCornerRadius(px(rad));g.setStroke(px(1),border);v.setBackground(g);
    }
    TextView key(String s,int color){ TextView v=text(s,color);bg(v,0xff21212e,0xff343442,12);return v; }
    ImageButton icon(String desc,int id){
        ImageButton b=mount(new ImageButton(getContext()));b.setContentDescription(desc);b.setImageResource(id);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);b.setBackgroundResource(R.drawable.bg_circle_ghost);return b;
    }
    SeekBar slider(int color,int max,int value,String name){
        SeekBar v=mount(new SeekBar(getContext()));v.setMax(max);v.setProgress(value);v.setContentDescription(name);
        v.setThumbTintList(ColorStateList.valueOf(color));v.setProgressTintList(ColorStateList.valueOf(color));
        v.setProgressBackgroundTintList(ColorStateList.valueOf(0xff414151));v.setPadding(px(12),0,px(12),0);return v;
    }
    public ConsoleView(Context context,AttributeSet attrs){
        super(context,attrs);setLayoutDirection(LAYOUT_DIRECTION_LTR);density=getResources().getDisplayMetrics().density;setMotionEventSplittingEnabled(true);
        brand=text("SCRATCH  DECK",WHITE);brand.setTypeface(Typeface.DEFAULT_BOLD);brand.setLetterSpacing(.12f);brand.setGravity(Gravity.CENTER_VERTICAL);
        library=key("＋  曲库",WHITE);library.setId(R.id.btnLibrary);
        panel=mount(new View(context));bg(panel,0xff181823,0xff303041,18);
        mixTitle=text("MIXER",WHITE);mixTitle.setLetterSpacing(.2f);
        blend=mount(new Blend(context));readout=text("",WHITE);readout.setTypeface(Typeface.MONOSPACE);
        center=key("推子回中",DIM);cutA=key("A",PINK);cutB=key("B",CYAN);
        cross=slider(CYAN,100,50,"交叉推子");
        for(int i=0;i<2;i++) channels[i]=new Channel(i);
    }
    void connect(MainActivity a){
        host=a;
        cutA.setOnClickListener(v->cross.setProgress(0));cutB.setOnClickListener(v->cross.setProgress(100));
        center.setOnClickListener(v->cross.setProgress(50));
        for(View v:new View[]{cutA,cutB})v.setOnLongClickListener(t->{cross.setProgress(50);return true;});
        cross.setOnSeekBarChangeListener(new Change(){public void change(int n){host.fade(n);showBlend(n);}});
        showBlend(cross.getProgress());
    }
    void showBlend(int n){
        blend.amount=n;blend.invalidate();readout.setText(n==50?"A  ·  B":n<50?"◀ A  "+(50-n):"B  "+(n-50)+" ▶");
    }
    abstract static class Change implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar v){} public void onStopTrackingTouch(SeekBar v){}
        public void onProgressChanged(SeekBar v,int n,boolean user){change(n);} abstract void change(int value);
    }
    final class Channel {
        final View card=mount(new View(getContext()));
        final Turntable disc=mount(new Turntable(getContext(),null));
        final WaveformView wave=mount(new WaveformView(getContext(),null));
        final int id,color;final String name;
        final TextView tag,title,time,rate,brake,spin,loop;
        final ImageButton prev,play,next;
        final SeekBar pitch;
        boolean paused=true;
        Channel(int d){
            id=d;color=d==0?PINK:CYAN;name=d==0?"A":"B";
            disc.setDeckLabel(name);disc.setContentDescription(name+" 盘搓碟");wave.setContentDescription(name+" 盘波形定位");wave.setTint(color);
            tag=text(name,color);title=text("未载入",WHITE);time=text("—",DIM);time.setTypeface(Typeface.MONOSPACE);
            for(TextView v:new TextView[]{title,time})v.setGravity(Gravity.CENTER_VERTICAL);
            for(View v:new View[]{tag,title,time})v.setOnClickListener(t->host.select(d));
            tag.setOnLongClickListener(t->{host.select(d);library.performClick();return true;});
            loop=key("↻",color);loop.setOnClickListener(v->host.repeat(d));
            prev=icon(name+" 上一首",R.drawable.ic_skip_prev);play=icon(name+" 播放",R.drawable.ic_play_arrow);next=icon(name+" 下一首",R.drawable.ic_skip_next);
            bg(play,color,color,60);play.setColorFilter(0xff110f18);
            prev.setOnClickListener(v->host.skip(d,-1));play.setOnClickListener(v->host.toggle(d));next.setOnClickListener(v->host.skip(d,1));
            rate=text("+0%",color);rate.setOnClickListener(v->pitchReset());
            pitch=slider(color,50,25,name+" 盘变调");pitch.setOnSeekBarChangeListener(new Change(){public void change(int n){host.pitch(d,n);}});
            brake=key("刹车",WHITE);spin=key("倒带",WHITE);
            brake.setOnClickListener(v->host.effect(d,true));spin.setOnClickListener(v->host.effect(d,false));
        }
        void pitchReset(){pitch.setProgress(25);}
        void active(boolean yes){
            bg(card,yes?0xff15151f:0xff11111a,yes?color:0xff2b2b37,18);
            bg(tag,yes?color:0xff232332,yes?color:0xff393948,12);tag.setTextColor(yes?0xff110f18:color);disc.setActiveDeck(yes);
        }
        void transport(boolean playing){
            if(paused==!playing)return;paused=!playing;play.setImageResource(playing?R.drawable.ic_pause:R.drawable.ic_play_arrow);
            play.setContentDescription(name+(playing?" 暂停":" 播放"));
        }
        void arrange(Box area,ConsolePlan p){
            place(card,area);int x=area.x,y=area.y;
            Box t=p.info;int a=x+t.x,b=y+t.y,w=t.w,h=t.h;
            int k=Math.min(w/5,Math.min(h,p.large?48:36));
            put(tag,a,b+(h-k)/2,k,k);put(loop,a+w-k,b+(h-k)/2,k,k);
            int tw=w-2*k-10;
            put(title,a+k+5,b,tw,h/2);put(time,a+k+5,b+h/2,tw,h-h/2);
            title.setTextSize(p.large?17:tw<110?11:13);time.setTextSize(p.large?13:tw<100?9:11);
            loop.setTextSize(p.large?16:13);tag.setTextSize(p.large?18:14);
            within(wave,area,p.wave);within(disc,area,p.disc);
            t=p.transport;int side=Math.min(t.w/3,t.h);int jump=Math.min(side,p.large?50:40);
            int cx=x+area.w/2,cy=y+t.y+t.h/2,off=Math.min((t.w-jump)/2,side+6);
            button(prev,cx-off,cy,jump);button(play,cx,cy,side);button(next,cx+off,cy,jump);
            if(p.shortDeck){
                Box l=p.level;int row=Math.min(52,(l.h-4)/4);
                a=p.mixer.x+l.x;b=p.mixer.y+l.y+(l.h-4-4*row)/2+id*(2*row+4);w=l.w;
                put(rate,a,b,48,row);put(pitch,a+48,b,w-48,row);
                effects(a,b+row,w,row-2,false);rate.setTextSize(10);
            }else{
                t=p.pitch;int label=p.large?100:Math.min(t.w/3,66);
                put(rate,x+t.x,y+t.y,label,t.h);put(pitch,x+t.x+label,y+t.y,t.w-label,t.h);
                effects(x+p.fx.x,y+p.fx.y,p.fx.w,p.fx.h,p.fx.w>=290);rate.setTextSize(p.large?14:11);
            }
        }
        void effects(int x,int y,int w,int h,boolean longForm){
            put(brake,x,y,w/2-3,h);put(spin,x+w/2+3,y,w/2-3,h);
            brake.setText(longForm?"刹车  BRAKE":"刹车");spin.setText(longForm?"倒带  BACKSPIN":"倒带");
            brake.setTextSize(longForm?14:12);spin.setTextSize(longForm?14:12);
        }
    }
    void put(View v,int x,int y,int w,int h){
        LayoutParams lp=(LayoutParams)v.getLayoutParams();lp.leftMargin=px(x);lp.topMargin=px(y);
        lp.width=Math.max(0,px(x+w)-lp.leftMargin);lp.height=Math.max(0,px(y+h)-lp.topMargin);
    }
    void button(ImageButton b,int cx,int cy,int size){put(b,cx-size/2,cy-size/2,size,size);int k=px(size/4);b.setPadding(k,k,k,k);}
    void place(View v,Box a){put(v,a.x,a.y,a.w,a.h);}
    void within(View v,Box parent,Box a){put(v,parent.x+a.x,parent.y+a.y,a.w,a.h);}
    @Override protected void onMeasure(int ws,int hs){
        int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
        if(w!=lastW || h!=lastH){
            lastW=w;lastH=h;
            ConsolePlan p=new ConsolePlan(Math.round(w/density),Math.round(h/density));
            Box hd=p.header;int key=p.large?108:82;
            put(brand,hd.x+4,0,hd.w-key-8,hd.h);brand.setTextSize(p.large?20:15);
            put(library,hd.endX()-key,4,key,hd.h-8);library.setTextSize(p.large?16:13);
            channels[0].arrange(p.left,p);channels[1].arrange(p.right,p);place(panel,p.mixer);
            Box f=p.fader,l=p.level;int x=p.mixer.x+f.x,y=p.mixer.y+f.y,k=Math.min(f.h,Math.min(f.w/4,p.large?48:38));
            put(cutA,x,y+(f.h-k)/2,k,k);put(cutB,x+f.w-k,y+(f.h-k)/2,k,k);
            put(cross,x+k,y,f.w-2*k,f.h);
            int top=p.mixer.y+l.y;
            boolean tall=p.wide && !p.shortDeck;
            mixTitle.setVisibility(tall?VISIBLE:GONE);blend.setVisibility(tall?VISIBLE:GONE);
            center.setVisibility(p.shortDeck?GONE:VISIBLE);readout.setVisibility(p.shortDeck?GONE:VISIBLE);
            if(tall){
                put(mixTitle,x,top+8,l.w,40);mixTitle.setTextSize(p.large?18:13);
                put(blend,x,top+54,l.w,l.h-175);
                put(readout,x,top+l.h-112,l.w,42);
                put(center,x+8,top+l.h-62,l.w-16,48);
            }else if(!p.shortDeck){
                put(readout,x,top,l.w/2,l.h);put(center,x+l.w/2,top,l.w/2,l.h);
            }
            center.setTextSize(p.large?14:11);readout.setTextSize(p.large?16:12);
            android.util.Log.i("ScratchDeck","window="+w+"x"+h+" wide="+p.wide+" tablet="+p.large);
        }
        super.onMeasure(ws,hs);
    }
    /** The bars show crossfader coefficients, not a synthetic VU reading. */
    final class Blend extends View {
        final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);int amount;
        Blend(Context c){super(c);}
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();ink.setTextAlign(Paint.Align.CENTER);ink.setTextSize(px(12));
            float[] gains=new float[2];com.nous.scratchdeck.audio.MixGains.equalPower(amount/100f,gains);
            for(int i=0;i<2;i++){
                float cx=w*(i==0?.32f:.68f),bar=w*.095f,dy=(h-px(52))/32f;
                int color=i==0?PINK:CYAN;ink.setColor(color);c.drawText(i==0?"A":"B",cx,px(16),ink);
                c.drawText(Math.round(gains[i]*100)+"%",cx,h-px(6),ink);
                for(int k=0;k<32;k++){
                    ink.setColor(k<Math.round(gains[i]*32)?color:0xff30303e);
                    float y=h-px(27)-(k+1)*dy;c.drawRoundRect(cx-bar,y,cx+bar,y+.73f*dy,2,2,ink);
                }
            }
        }
    }
}