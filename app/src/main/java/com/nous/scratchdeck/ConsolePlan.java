package com.nous.scratchdeck;

/** Window-local dp coordinates. No dependence on device model or display orientation. */
final class ConsolePlan {
    static final class Box {
        final int x,y,w,h;
        Box(int x,int y,int w,int h){ this.x=x; this.y=y; this.w=w; this.h=h; }
        int endX(){return x+w;}
        int endY(){return y+h;}
    }
    final boolean wide,large,shortDeck;
    final Box header,left,right,mixer,info,disc,wave,transport,pitch,fx,level,fader;
    final int inset, gap;
    ConsolePlan(int w,int h){
        wide=w>=400 && w>h;
        large=Math.min(w,h)>=600;
        shortDeck=wide && h<490;
        boolean tiny=!wide && h<460;
        boolean square=large && !wide && h<800;
        int margin=square?8:large?16:6;
        gap=square?8:large?16:6;
        header=new Box(margin,0,w-2*margin,square?48:large?64:shortDeck?38:46);
        int top=header.endY(), room=h-top-margin;
        int mid=wide?Math.max(136,Math.min(330,w*24/100)):0;
        int mh=wide?room:square?80:large?140:tiny?60:h<570?84:110;
        int dw=(w-2*margin-(wide?mid+2*gap:gap))/2;
        int dh=wide?room:room-mh-gap;
        left=new Box(margin,top,dw,dh);
        right=new Box(w-margin-dw,top,dw,dh);
        mixer=wide?new Box((w-mid)/2,top,mid,mh):new Box(margin,h-margin-mh,w-2*margin,mh);
        inset=large?14:dw<185?4:8;
        int body=dw-inset*2;
        // Low-height landscape uses the centre strip for the two per-deck pitch lanes and FX.
        int ih=tiny?34:square?48:large?64:shortDeck?35:44;
        int th=tiny?36:square?56:large?68:shortDeck?40:48;
        int ph=tiny?32:square?48:large?50:shortDeck?1:40;
        int fh=tiny?32:square?48:large?50:shortDeck?1:40;
        int pad=tiny?2:square?4:large?10:shortDeck?2:4;
        int avail=dh-ih-th-ph-fh-pad*4;
        int wh=Math.min(large?96:shortDeck?40:64,Math.max(shortDeck?20:32,avail/6));
        int size=Math.min(dw-2*pad,avail-wh);
        int spare=avail-wh-size;
        info=new Box(inset,pad,body,ih);
        wave=new Box(inset,info.endY()+spare/5,body,wh);
        disc=new Box((dw-size)/2,wave.endY()+pad+spare*2/5,size,size);
        transport=new Box(inset,disc.endY()+spare*2/5,body,th);
        pitch=new Box(inset,transport.endY(),body,ph);
        fx=new Box(inset,pitch.endY()+pad,body,fh);
        int side=tiny?2:square?4:large?12:6;
        int faderH=tiny?32:square?48:large?60:shortDeck?40:46;
        fader=new Box(side,mh-faderH-side,mixer.w-2*side,faderH);
        level=new Box(side,side,fader.w,fader.y-2*side);
    }
}