package com.nous.scratchdeck;
import java.util.*;
public class LayoutTest {
 public static void main(String[] args) {
    int count=0;
    for(int[] dim:new int[][]{{460,310},{420,360},{320,400},{320,480},{360,640},{412,892},{600,960},{768,1024},{800,1280},{1024,1366},{480,320},{568,270},{640,320},{780,360},{915,412},{1024,600},{1024,768},{1280,800},{1366,1024},{1600,900},{900,580},{600,600},{960,540}}) {
      int w=dim[0],h=dim[1];
      if(!java.nio.file.Files.exists(java.nio.file.Paths.get("app/src/main/java/com/nous/scratchdeck/ConsolePlan.java"))) throw new AssertionError("No responsive two-deck plan");
      ConsolePlan p=new ConsolePlan(w,h);
      assert p.wide==(w>=400 && w>h);
      assert p.disc.w==p.disc.h && p.disc.w>=Math.min(90,h/4):w+"x"+h+" disc="+p.disc.w;
      assert p.left.w==p.right.w;
      if(p.wide) assert p.left.endX()<=p.mixer.x && p.mixer.endX()<=p.right.x;
      else assert p.left.endY()<=p.mixer.y;
      for(ConsolePlan.Box b:new ConsolePlan.Box[]{p.left,p.right,p.mixer,p.header}) {
         assert b.w>0 && b.h>0 && b.x>=0 && b.y>=0 && b.endX()<=w && b.endY()<=h: w+"x"+h;
      }
      int y=0;
      for(ConsolePlan.Box b:new ConsolePlan.Box[]{p.info,p.wave,p.disc,p.transport,p.pitch,p.fx}){
         assert b.y>=y && b.x>=0 && b.endX()<=p.left.w && b.endY()<=p.left.h && b.h>0:w+"x"+h+" deck clipping";
         y=b.endY();
      }
      assert p.level.h>=20;
      assert p.fader.endY()<=p.mixer.h && p.level.endY()<=p.fader.y;
      if(Math.min(w,h)>=600){
         assert p.fx.h>=48 && p.transport.h>=56 && p.pitch.h>=48 && p.fader.h>=48;
         assert p.disc.w>=Math.min(w,h)*.32:w+"x"+h+" small disc";
      }
      count++;
    }
    System.out.println("PASS adaptive geometry: "+count+" window sizes");
 }
}