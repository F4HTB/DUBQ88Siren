package fr.dub.q88;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.content.*;
import android.media.*;
import android.view.*;
import android.widget.Toast;
import android.graphics.*;

public class Main extends Activity {
    private final Synth synth=new Synth();
    private volatile Thread active;
    private Panel panel;
    private SharedPreferences prefs;
    public static class Boot extends BroadcastReceiver {
        public void onReceive(Context c,Intent intent) {
            if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) &&
               c.getSharedPreferences("q88",0).getBoolean("auto",false))
                c.startActivity(new Intent(c,Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
    protected void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        prefs=getSharedPreferences("q88",0);
        panel=new Panel();
        android.widget.FrameLayout layout=new android.widget.FrameLayout(this);
        layout.addView(panel);
        layout.addView(panel.display);
        if(!started && b==null){
            started=true;
            layout.addView(new Intro());
        }
        setContentView(layout);
    }
    private static boolean started;
    final class Intro extends View {
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final RectF area=new RectF();
        Bitmap logo;
        long first=-1;
        Intro(){
            super(Main.this);
            setClickable(true);
            new Thread(()->{
                BitmapFactory.Options opts=new BitmapFactory.Options();
                opts.inSampleSize=2;
                Bitmap image=BitmapFactory.decodeResource(getResources(),
                    getResources().getIdentifier("willshare","drawable",getPackageName()),opts);
                runOnUiThread(()->{
                    if(isDestroyedForIntro())return;
                    logo=image;
                    if(image==null)finishIntro();else invalidate();
                });
            },"Logo").start();
        }
        boolean isDestroyedForIntro(){return isFinishing() || getParent()==null;}
        void finishIntro(){
            logo=null;
            setVisibility(GONE);
            post(()->{if(getParent()!=null)((ViewGroup)getParent()).removeView(this);});
        }
        protected void onDraw(Canvas c){
            c.drawColor(Color.BLACK);
            if(logo==null)return;
            long now=android.os.SystemClock.uptimeMillis();
            if(first<0)first=now;
            long t=now-first;
            if(t>=4000){android.util.Log.i("DubQ88","WillShare "+t+" ms");finishIntro();return;}
            float scale=.8f*Math.min(getWidth()/(float)logo.getWidth(),getHeight()/(float)logo.getHeight());
            float w=logo.getWidth()*scale,h=logo.getHeight()*scale;
            area.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
            paint.setAlpha((int)Math.min(255,Math.min(t,4000-t)*255/400));
            c.drawBitmap(logo,null,area,paint);
            if(t>=400 && t<3600)postInvalidateDelayed(3600-t);else postInvalidateOnAnimation();
        }
    }
    public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused && panel!=null)applyScreen();
        else if(!focused && panel!=null)stopTone();
    }
    private static final boolean DMX_Q88=Build.VERSION.SDK_INT==17 && "DMX-Q88".equals(Build.MODEL)
            && "rk2928sdk".equals(Build.BOARD) && "rockchip".equalsIgnoreCase(Build.MANUFACTURER);
    private void applyScreen(){
        int flags=View.SYSTEM_UI_FLAG_VISIBLE;
        if(panel.full){
            // Rockchip TabletStatusBar uses bit 3 independently of hide-navigation.
            flags=View.SYSTEM_UI_FLAG_FULLSCREEN | (DMX_Q88?0x08:View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
            if(android.os.Build.VERSION.SDK_INT>=19)flags|=View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }
    public void onBackPressed(){
        if(panel.picker!=0){panel.picker=0;panel.refresh();}
        else if(panel.menu || panel.help)panel.closeMenu();
        else super.onBackPressed();
    }
    private void quit(){
        stopPlayback();
        finish();
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void stopTone(){
        synth.live=0;synth.burst=false;synth.bursting=false;synth.gate=false;synth.hold=false;synth.throwing=false;synth.freeze=false;synth.clear=true;panel.display.invalidate();panel.resetTouches();panel.invalidate();
    }
    final class Panel extends View {
        boolean high;
        int cream,red,yellow,green,muted,background;
        void theme(boolean enabled){
            high=enabled;
            cream=high?Color.WHITE:0xfff6e5bb;
            red=high?0xffff9585:0xffed5744;
            yellow=high?0xffffe554:0xfff5bc50;
            green=high?0xff72ffad:0xff69c784;
            muted=high?Color.WHITE:0xffb3ac98;
            background=high?Color.BLACK:0xff191a18;
            p.setFakeBoldText(high);
        }
        final Paint p=new Paint(1);
        final RectF rect=new RectF();
        final Path path=new Path();
        final short[] points=new short[256];
        final String[] numbers={"01","02","03","04","05","06","07","08"};
        final String[] names={"FRÉQUENCE","VITESSE LFO","PROFONDEUR","VOLUME","DÉLAI","RÉPÉTITIONS","BANDE","RESSORT"};
        final Path[] curves=new Path[48];
        final int[] min={80,1,0,0,80,0,0,0},max={1200,120,100,100,1500,85,100,100};
        final int[] v={480,36,52,15,320,44,32,16};
        final int[][] bank={{480,36,52,320,44,32,16,0},{300,19,78,420,58,66,21,1},
          {760,68,34,205,51,52,27,2},{210,12,56,570,62,70,43,0},
          {950,85,24,128,47,18,8,1},{365,48,84,300,65,56,48,2},
          {625,9,65,690,45,81,62,0},{150,58,40,230,41,38,22,1}};
        final String[] values=new String[8];
        final int[] touch=new int[32],start=new int[32];
        final float[] initialY=new float[32];
        boolean dirty;
        final Runnable saveMemory=()->flushMemory(this.selected);
        final Typeface bold=Typeface.create("sans-serif",Typeface.BOLD);
        final int[] oscIds={0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15};
        final String[] oscNames={"Sinus","Triangle","Carré","Dent de scie","Scie inversée","Pulse","PWM","Trapèze","Soft Square","NJD Vintage","Sub Oscillator","Double OSC","Detuned","FM","Bruit blanc","Bruit rose"};
        final int[] lfoIds={0,1,2,9,3,4,10,11,12,13,14,15,16,5,6,7,8,17,18,20,21,22,23,24,25,26,27,28,29,30,31,19};
        final String[] lfoNames={"Sinus","Triangle","Carré","Pulse","Saw Up","Saw Down","Sinus redressé","Triangle asymétrique","Trapèze","NJD Classic","NJD Mix","Exp Rise","Exp Fall","Rise","Dive","Rise & Fall","Fall & Rise","Release Up","Release Down","Sample & Hold","Random Smooth","Step Up","Step Down","Step Up & Down","Bounce","Laser","Reverse Laser","Heartbeat","Accelerate","Decelerate","Chaos","OFF"};
        final String[] divisions={"1/4","1/8","1/8.","1/16"};
        final String[] filters=new String[101];
        final String[] tabs={"SIRÈNE","EFFETS","LIVE"};
        final String[] pads={"RISE","DIVE","OCT −","OCT +","BURST","CHOP","THROW","FREEZE","ECHO CUT","TAPE STOP"};
        int page;
        void navigation(){
            label("DUB Q88",78,35,25,cream);
            for(int i=0;i<3;i++){
                int x=155+i*123;
                box(x,7,118,41,page==i?yellow:0xff383a33,7);
                label(tabs[i],x+59,33,18,page==i?Color.BLACK:cream);
                if(page==i)box(x+38,40,42,3,Color.BLACK,1);
            }
            if(!high)label("LFO",588,31,16,muted);
        }
        void line(float x,float y,float a,float b){canvas.drawLine(x,y,a,b,p);}
        void pictogram(int i,int color){
            p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(high?5:3);
            if(i<4){
                int d=(i==0||i==3)?-1:1;
                for(int n=0;n<(i<2?1:2);n++){
                    int y=n*12-6;
                    if(i<2){
                        line(-18,-12*d,16,12*d);line(16,12*d,0,12*d);line(16,12*d,16,-3*d);
                    }else{line(-17,y-5*d,0,y+6*d);line(0,y+6*d,17,y-5*d);}
                }
            }else if(i==4||i==5){
                for(int j=0;j<4;j++){
                    int x=j*14-26,h=i==4?16-j*3:13;
                    line(x,h,x,-h);line(x,-h,x+6,-h);line(x+6,-h,x+6,h);
                }
            }else if(i==6 || i==8){
                for(int j=0;j<3;j++){
                    rect.set(-26,-8-j*4,-4+j*14,8+j*4);
                    canvas.drawArc(rect,-60,120,false,p);
                }
                if(i==8)line(-15,16,24,-16);
                else{line(-29,0,-12,0);line(-20,-7,-12,0);line(-20,7,-12,0);}
            }else if(i==7){
                for(int j=0;j<6;j++){
                    line(0,0,0,18);line(-6,8,0,14);line(6,8,0,14);canvas.rotate(60);
                }
            }else{
                canvas.drawCircle(-14,0,13,p);canvas.drawCircle(-14,0,4,p);
                canvas.drawRect(7,-10,27,10,p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        void livePage(){
            int mask=synth.live;
            for(int i=0;i<10;i++){
                int w=i<8?106:220,x=14+(i<8?i%4*114:(i-8)*228),y=55+i/4*98;
                boolean on=(mask&(1<<i))!=0 || (i==4&&synth.bursting) || (i==7&&synth.freeze);
                int accent=i<4?green:i<6?yellow:high?0xffffba75:0xffffa061;
                int ink=on?Color.BLACK:accent;
                box(x,y,w,91,0xff080907,11);
                y+=on?6:0;
                box(x,y,w,85,on?accent:0xff383a33,10);
                canvas.save();canvas.translate(x+w/2,y+29);roundScale();pictogram(i,ink);canvas.restore();roundContext=false;
                // Corner marks distinguish a latch, a one-shot and held controls.
                if(i==7){
                    dot(x+14,y+14,6,ink);
                    if(!on)dot(x+14,y+14,3,high?Color.BLACK:0xff383a33);
                }else if(i==4){
                    path.reset();path.moveTo(x+10,y+8);path.lineTo(x+20,y+14);
                    path.lineTo(x+10,y+20);path.close();p.setColor(ink);canvas.drawPath(path,p);
                }else box(x+9,y+12,13,4,ink,2);
                fitted(pads[i],x+w/2,y+69,18,on?Color.BLACK:cream,w-8);
                if(on)box(x+w/2-21,y+76,42,4,ink,2);
            }
        }
        void liveState(){
            int mask=0;
            for(int k:touch)if(k==35)mask|=64;else if(k>=40&&k<50&&k!=47)mask|=1<<(k-40);
            synth.live=mask;
            synth.throwing=(mask&64)!=0;
        }
        void changePage(int next){
            if(next==page)return;
            for(int i=0;i<touch.length;i++)if(touch[i]!=10)touch[i]=-1;
            liveState();page=next;
        }
        boolean roundContext;
        void roundScale(){roundContext=true;canvas.scale(1,getWidth()*432f/(800*getHeight()));}

        int selected=0, beat=320, division, filter=100;
        final Synth.Taps taps=new Synth.Taps();
        boolean sync;
        int manual=320,picker;
        String tempo="";
        boolean menu,full=prefs.getBoolean("full",false);
        boolean auto=prefs.getBoolean("auto",false);
        final int[] formatted=v.clone();
        Panel(){
            super(Main.this);durationText=Synth.duration(v[1])+" ms";resetTouches();theme(prefs.getBoolean("high",false));
            for(int i=0;i<curves.length;i++)curves[i]=curve(i);
            for(int i=0;i<100;i++)filters[i]=frequency(i)+" Hz";
            filters[100]="OFF";
            for(int i=0;i<8;i++)values[i]=format(i);
            selected=prefs.getInt("activeMemory",0);
            recall(selected);
        }
        void resetTouches(){java.util.Arrays.fill(touch,-1);}
        void changed(){
            dirty=true;
            removeCallbacks(saveMemory);
            postDelayed(saveMemory,500);
        }
        void flushMemory(int next){
            if(!dirty && next==selected)return;
            removeCallbacks(saveMemory);
            SharedPreferences.Editor ed=prefs.edit();
            if(dirty){
                // Keep the original eight slots, skipping master volume (v[3]).
                for(int k=0;k<7;k++)ed.putInt("p"+selected+"_"+k,v[k<3?k:k+1]);
                ed.putInt("p"+selected+"_7",synth.wave);
                String key="music"+selected;
                ed.putInt(key+"mode",synth.lfoShape).putInt(key+"beat",beat)
                        .putInt(key+"division",division).putInt(key+"filter",filter)
                        .putBoolean(key+"sync",sync).putInt(key+"manual",manual);
                for(int i=0;i<fx.length;i++)ed.putInt(key+"fx"+i,fx[i]);
                dirty=false;
            }
            ed.putInt("activeMemory",next).apply();
        }
        void recall(int j){
            flushMemory(j);
            selected=j;
            for(int k=0;k<7;k++)v[k<3?k:k+1]=prefs.getInt("p"+j+"_"+k,bank[j][k]);
            synth.wave=prefs.getInt("p"+j+"_7",bank[j][7]);
            String key="music"+j;
            synth.lfoShape=prefs.getInt(key+"mode",0);
            beat=prefs.getInt(key+"beat",v[4]);
            division=prefs.getInt(key+"division",0);
            filter=prefs.getInt(key+"filter",100);
            manual=prefs.getInt(key+"manual",v[4]);
            sync=prefs.getBoolean(key+"sync",division!=0);
            for(int i=0;i<fx.length;i++){
                fx[i]=prefs.getInt(key+"fx"+i,i==16?fx[7]:defaults[i]);readout[i]=fxText(i);
            }
            taps.count=0;updateTempo();applyValues();applyFx();
        }
        int frequency(int n){return (int)Math.round(80*Math.pow(225,n/100.0));}
        void setFilter(int n){
            filter=n;
            synth.cutoff=fx[3]==0||n==100?1:(float)(1-Math.exp(-2*Math.PI*frequency(n)/44100));
        }
        void updateTempo(){
            tempo=Math.round(60000f/beat)+" BPM   •   "+v[4]+" ms";
        }
        void syncDelay(){
            v[4]=sync?Synth.delayMs(beat,division):manual;
            updateTempo();applyValues();applyFx();changed();
        }
        void effect(int x,int y,int w,int h,String name,boolean active){
            box(x,y,w,h,active?green:0xff383a33,8);
            int ink=active?0xff141913:cream;
            label(name,x+w/2,y+h/2+7,w<=106?21:19,ink);
            if(active && w<=106)box(x+w/2-21,y+h-8,42,4,ink,2);
        }
        final String[] families={"TEMPO","ÉCHO","FILTRE","RÉVERB","HAUTEUR","RYTHME"};
        final String[] rhythms={"LIBRE","1/4","1/8","1/16","1/32"};
        // Stable parameter indices, appended to the legacy memory keys.
        final String[] fxNames={"Mix écho","Passe-haut","Résonance","Filtre","Déclin","Mix réverb",
                "Glide","Montée","Amplitude","Tape stop","LFO","Vitesse chop","Chop","Impulsions","Vitesse burst","Burst","Descente"};
        final int[] defaults={100,0,0,1,76,100,0,700,12,800,0,60,0,4,60,0,700};
        final int[] fx=defaults.clone();
        final int[] lower={0,0,0,0,0,0,0,80,1,100,0,5,0,2,5,0,80};
        final int[] upper={100,100,100,1,100,100,2000,10000,24,4000,4,200,4,16,200,4,10000};
        final String[] readout=new String[defaults.length];
        // 0..7 are original knobs, 18 is low pass, 70+ are new controls.
        final int[][] groups={{},{4,5,6,70},{73,18,71,72},{7,74,75},{76,77,78,79,80},{82,81,85,84,83}};
        int family;
        boolean switchFx(int i){return i==3||i==10||i==12||i==15;}
        String fxText(int i){
            int n=fx[i];
            if(i==3)return n==0?"OFF":"ON";
            if(switchFx(i))return rhythms[n];
            if(i==1)return n==0?"OFF":frequency(n)+" Hz";
            if(i==8)return n+" demi-tons";
            if(i==13)return Integer.toString(n);
            if(i==11||i==14)return n/10+","+(n%10)+" Hz";
            return n+(i>=6?" ms":" %");
        }
        float clockHz(int mode){return mode==0?0:1000f*(1<<(mode-1))/beat;}
        void applyFx(){
            synth.echoMix=fx[0]*.01f;
            synth.highpass=fx[3]==0||fx[1]==0?0:(float)(1-Math.exp(-2*Math.PI*frequency(fx[1])/44100));
            synth.resonance=fx[3]==0?0:fx[2]*.01f;
            setFilter(filter);
            synth.decay=fx[4]*.01f;synth.reverbMix=fx[5]*.01f;
            synth.glide=fx[6];synth.sweepMs=fx[7];synth.fallMs=fx[16];synth.span=fx[8];synth.brakeMs=fx[9];
            synth.syncedLfo=clockHz(fx[10]);
            synth.chopHz=fx[12]==0?fx[11]*.1f:clockHz(fx[12]);
            synth.count=fx[13];synth.burstHz=fx[15]==0?fx[14]*.1f:clockHz(fx[15]);
        }
        void editFx(int i,int n){
            if(fx[i]==n)return;
            fx[i]=n;readout[i]=fxText(i);
            if(i==11||i==14){fx[i+1]=0;readout[i+1]=rhythms[0];}
            applyFx();changed();
        }
        void musicPage(){
            for(int j=0;j<6;j++){
                int y=54+j*49;
                box(10,y,126,45,j==family?yellow:0xff383a33,6);
                fitted(families[j],73,y+29,17,j==family?Color.BLACK:cream,110);
                if(family==j)box(53,y+38,40,3,Color.BLACK,1);
            }
            if(family==0){
                label(tempo,304,80,21,cream);
                box(146,94,172,66,yellow,9);
                label("TAP TEMPO",232,134,20,Color.BLACK);
                effect(325,94,139,66,sync?"SYNC ON":"SYNC OFF",sync);
                for(int j=0;j<4;j++)effect(146+81*j,169,75,52,divisions[j],division==j);
                label("1/8. = croche pointée",305,249,17,muted);
                for(int j=0;j<2;j++){
                    boolean on=j==0?synth.throwing:synth.freeze;
                    int x=146+j*162;
                    box(x,267,156,76,on?green:0xff383a33,8);
                    label(j==0?"DUB THROW":"FREEZE",x+78,297,18,on?Color.BLACK:cream);
                    label(on?"●  ON":"○  OFF",x+78,326,16,on?Color.BLACK:yellow);
                }
                return;
            }
            int[] group=groups[family];
            int h=294/group.length;
            for(int j=0;j<group.length;j++){
                int k=group[j],i=k-70,y=54+j*h;
                if(i==7){
                    sweepSlider(7,146,y);sweepSlider(16,308,y);
                    continue;
                }
                boolean toggle=i>=0&&switchFx(i);
                String title=k<8?names[k]:k==18?"Passe-bas":fxNames[i];
                String text=i==10&&!Synth.cyclic(synth.lfoShape)?(synth.lfoShape==19?"OFF":"ENVELOPPE"):k<8?values[k]:k==18?filters[filter]:readout[i];
                float f=k<8?(v[k]-min[k])/(float)(max[k]-min[k]):k==18?filter*.01f:
                        (fx[i]-lower[i])/(float)(upper[i]-lower[i]);
                box(146,y,318,h-5,0xff343632,7);
                int base=y+h/2+(toggle?5:-3);
                fitted(title,230,base,18,cream,152);
                fitted(text,385,base,18,toggle?yellow:green,138);
                if(toggle)label("›",313,base,22,yellow);
                else{
                    int bar=y+h-17;
                    box(161,bar,287,4,0xff98988c,2);
                    box(161,bar,287*f,4,green,2);
                    dot(161+287*f,bar+2,7,yellow);
                }
            }
        }
        void sweepSlider(int i,int x,int y){
            float f=(fx[i]-lower[i])/(float)(upper[i]-lower[i]);
            box(x,y,156,53,0xff343632,7);
            fitted(fxNames[i],x+40,y+23,16,cream,72);
            fitted(readout[i],x+116,y+23,16,green,72);
            box(x+14,y+38,128,4,0xff98988c,2);
            box(x+14,y+38,128*f,4,green,2);
            dot(x+14+128*f,y+40,7,yellow);
        }
        String durationText;
        void applyValues(){
            synth.pitch=v[0];synth.speed=v[1];synth.depth=v[2];synth.volume=v[3];
            synth.delay=v[4];synth.feedback=v[5];synth.tape=v[6];synth.spring=v[7];
            for(int i=0;i<8;i++)if(formatted[i]!=v[i]){
                formatted[i]=v[i];values[i]=format(i);
                if(i==1)durationText=Synth.duration(v[i])+" ms";
            }
        }
        String format(int i){
            int n=v[i];return i==0?n+" Hz":i==1?n/10+","+(n%10)+" Hz":i==4?n+" ms":n+" %";
        }
        void box(float x,float y,float w,float h,int c,float r){
            if(high && (c==0xff383a33 || c==0xff343632 || c==0xff34352f ||
                    c==0xff423e34 || c==0xff203b2e)){
                p.setColor(0xffc7c7c7);rect.set(x,y,x+w,y+h);canvas.drawRoundRect(rect,r,r,p);
                x+=2;y+=2;w-=4;h-=4;c=Color.BLACK;
            }
            p.setColor(c);rect.set(x,y,x+w,y+h);canvas.drawRoundRect(rect,r,r,p);
        }
        Canvas canvas;
        void label(String s,float x,float y,int size,int c){
            fitted(s,x,y,size,c,0);
        }
        void fitted(String s,float x,float y,int size,int c,int width){
            p.setColor(c);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(bold);
            p.setTextSize(high?size+2:size);
            if(width>0)p.setTextScaleX(Math.min(1f,width/p.measureText(s)));
            canvas.drawText(s,x,y,p);
            if(width>0)p.setTextScaleX(1);
        }
        void dot(float x,float y,float r,int c){
            p.setColor(c);
            if(getHeight()==432 || roundContext)canvas.drawCircle(x,y,r,p);
            else{
                float ry=r*getWidth()*432f/(800*getHeight());
                rect.set(x-r,y-ry,x+r,y+ry);canvas.drawOval(rect,p);
            }
        }
        void knob(int i){
            int x=70+(i%4)*115,y=i<4?121:267;
            int color=i==3?red:i<4?yellow:green;
            float f=(v[i]-min[i])/(float)(max[i]-min[i]);
            fitted(names[i],x,y-51,16,cream,108);
            canvas.save();canvas.translate(x,y);roundScale();canvas.translate(-x,-y);
            canvas.save();canvas.rotate(-135,x,y);
            for(int j=0;j<=20;j++){
                int width=high?4:3;
                box(x-width*.5f,y-44,width,j%5==0?10:6,j<=f*20?color:high?0xffdedede:0xff989588,1);
                canvas.rotate(13.5f,x,y);
            }
            canvas.restore();
            dot(x,y+3,33,0xff080907);dot(x,y,32,0xff787568);dot(x,y,30,0xff161716);dot(x,y-1,24,0xff343431);
            canvas.save();canvas.rotate(-135+270*f,x,y);box(x-2,y-29,4,19,color,2);canvas.restore();
            canvas.restore();roundContext=false;label(i==1&&Synth.envelope(synth.lfoShape)?durationText:i==1&&Synth.cyclic(synth.lfoShape)&&fx[10]!=0?readout[10]:values[i],x,y+60,19,color);
        }
        Path curve(int key){
            Path line=new Path();
            boolean osc=key<16;
            int id=osc?key:key-16;
            Synth.Voice preview=osc?new Synth.Voice():null;
            float[] levels={-.7f,.55f,-.2f,.9f,.1f,-.88f,.28f,.8f,-.6f};
            float chaos=.37f;
            for(int x=0;x<=112;x++){
                float t=x/112f,v;
                if(osc){
                    float phase=t*(id==6?4:2);phase-=(int)phase;
                    v=preview.sample(id,phase,1f/56);
                    if(id>=10 && id<=12)v*=.79f;
                    if(id==12){
                        // Compress the beat period to show the two slightly detuned voices.
                        v=(float)(Math.sin(12*Math.PI*t)*(.52+.48*Math.cos(2*Math.PI*t)));
                    }
                    if(id==6)v=phase<(x<28?.25f:x<56?.45f:x<84?.7f:.5f)?.84f:-.84f;
                }else if(Synth.envelope(id)){
                    float sign=id==5||id==7||id==18?-1:1;
                    float a=id>=17?0:(float)Math.exp(-12*t);
                    if(id>=7 && t>.62f)a=(t-.62f)/.38f;
                    v=sign*(2*a-1);
                }else if(id==20||id==21||id==31){
                    int j=Math.min(7,x/14);float u=(x-j*14)/14f;
                    if(x%14==0&&x<112)chaos=3.97f*chaos*(1-chaos);
                    v=id==31?chaos*2-1:id==20?levels[j]:levels[j]+(levels[j+1]-levels[j])*u*u*(3-2*u);
                }else{
                    float phase=id<=4||id==9?t*2:t;
                    v=Synth.modulation(id,phase-(int)phase);
                }
                float y=-12*Math.max(-1,Math.min(1,v));
                if(x==0)line.moveTo(x,y);else line.lineTo(x,y);
            }
            return line;
        }
        void waveButton(int x,int shape,int bg,int ink){
            box(x,179,148,49,bg,7);
            label(x==481?"OSC":"LFO",x+74,197,16,ink);
            canvas.save();canvas.translate(x+18,213);canvas.scale(1,.78f);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(high?5:3);p.setColor(ink);
            canvas.drawPath(curves[x==481?shape:16+shape],p);
            p.setStyle(Paint.Style.FILL);canvas.restore();
        }
        void lockButton(boolean locked){
            int bg=locked?green:0xff383a33,ink=locked?0xff132b1c:cream;
            box(625,237,69,104,bg,10);
            int x=locked?660:650;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(4);p.setColor(ink);
            rect.set(x-10,258,x+10,278);canvas.drawArc(rect,180,180,false,p);
            canvas.drawLine(x-10,268,x-10,locked?279:272,p);
            canvas.drawLine(x+10,268,x+10,279,p);
            p.setStyle(Paint.Style.FILL);
            box(644,277,32,24,ink,4);dot(660,287,3.5f,bg);box(658,287,4,9,bg,1);
            label("LOCK",660,324,16,ink);
        }
        void scope(){
            box(481,52,304,119,0xff585848,9);box(483,54,300,115,high?Color.BLACK:0xff0a1a14,8);
            for(int j=0;j<=10;j++)box(493+j*28,62,1,98,0xff204033,0);
            for(int j=0;j<=6;j++)box(493,63+j*16,280,1,0xff204033,0);
            synchronized(synth.trace){System.arraycopy(synth.trace,0,points,0,256);}
            int peak=700,first=0;
            for(int j=0;j<256;j++)peak=Math.max(peak,Math.abs((int)points[j]));
            for(int j=1;j<=64;j++)if(points[j-1]<=0&&points[j]>0){first=j;break;}
            path.reset();path.moveTo(493,111-42f*points[first]/peak);
            for(int j=1;j<192;j++)path.lineTo(493+280f*j/191,111-42f*points[first+j]/peak);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(high?4:2);p.setColor(high?Color.WHITE:0xff84ffa4);
            canvas.drawPath(path,p);p.setStyle(Paint.Style.FILL);
        }
        protected void onDraw(Canvas c){
            canvas=c;c.save();c.scale(getWidth()/800f,getHeight()/432f);c.drawColor(background);
            box(0,0,267,5,green,0);box(267,0,266,5,yellow,0);box(533,0,267,5,red,0);
            navigation();
            canvas.save();canvas.translate(684,26);roundScale();canvas.translate(-684,-26);
            dot(684,26,18,yellow);dot(684,26,15,background);
            label("?",684,34,23,yellow);
            canvas.restore();roundContext=false;gear(755,26);
            if(page==2)livePage();else if(page==1)musicPage();
            else{
                box(14,195,443,1,0xff494638,0);
                for(int j=0;j<8;j++)knob(j);
            }
            waveButton(481,synth.wave,yellow,0xff201c16);
            waveButton(637,synth.lfoShape,0xff203b2e,green);
            boolean on=synth.gate||synth.hold;
            box(481,237,137,104,0xff661e19,18);box(481,on?243:237,137,98,on?red:0xffbf3026,18);
            label("SIRÈNE",550,on?294:295,24,on?Color.BLACK:Color.WHITE);
            if(on)box(518,307,64,5,Color.BLACK,2);
            lockButton(synth.hold);
            box(701,237,84,104,0xff423e34,10);label("STOP",743,287,19,cream);label("+ ÉCHO",743,309,16,yellow);
            box(0,353,800,79,high?Color.BLACK:0xff10110f,0);label("MÉMOIRES",74,386,16,cream);
            for(int j=0;j<8;j++){
                int x=148+80*j;
                box(x,365,73,55,j==selected?yellow:0xff34352f,6);
                if(j==selected)box(x+19,410,35,4,Color.BLACK,2);
                label(numbers[j],x+36,400,21,j==selected?0xff171712:cream);
            }
            c.restore();canvas=null;
        }
        void gear(int x,int y){
            canvas.save();canvas.translate(x,y);roundScale();canvas.translate(-x,-y);
            box(x-30,y-18,60,37,0xff383a33,7);
            canvas.save();
            for(int i=0;i<8;i++){
                box(x-2.5f,y-14,5,7,yellow,1);
                canvas.rotate(45,x,y);
            }
            canvas.restore();
            dot(x,y,11,yellow);dot(x,y,5,0xff191a18);canvas.restore();roundContext=false;
        }
        void toggle(String title,int y,boolean on){
            box(190,y-28,420,56,0xff343632,8);
            fitted(title,329,y+7,19,cream,260);
            box(479,y-20,113,40,on?green:0xff191a18,20);
            dot(on?571:500,y,15,on?0xff193321:muted);
            label(on?"ON":"OFF",on?518:552,y+6,17,on?0xff142317:cream);
        }
        int scroll,downScroll,pointer=-1,pressedCell;
        float downX,downY;
        boolean dragged;
        int[] ids(){return picker==8?oscIds:lfoIds;}
        void openPicker(int kind){
            picker=kind;scroll=0;pointer=-1;
            if(kind==9)for(int i=0;i<32;i++)if(lfoIds[i]==synth.lfoShape)
                scroll=Math.min(344,Math.max(0,(i/4-1)*86));
        }
        int cell(float x,float y){
            if(x<34||x>=766||y<8||y>=424)return -2;
            if(x<48||x>=752||y<60||y>=404)return -1;
            int dx=(int)x-48,dy=(int)y-60+scroll;
            return dx%176>=170||dy%86>=80?-1:dy/86*4+dx/176;
        }
        void pickerTouch(int action,int id,float x,float y){
            if(action==0||action==MotionEvent.ACTION_POINTER_DOWN){
                if(pointer!=-1){dragged=true;return;}
                pointer=id;downX=x;downY=y;downScroll=scroll;
                pressedCell=cell(x,y);dragged=false;return;
            }
            if(id!=pointer)return;
            if(Math.abs(x-downX)>7||Math.abs(y-downY)>7)dragged=true;
            // API 17 may report the initial coordinates again on ACTION_UP.
            if(dragged && picker==9 && action==MotionEvent.ACTION_MOVE)scroll=Math.max(0,Math.min(344,Math.round(downScroll+downY-y)));
            if(action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_POINTER_UP)return;
            pointer=-1;
            if(dragged || pressedCell==-1 || pressedCell!=cell(x,y))return;
            if(pressedCell>=0){
                int shape=ids()[pressedCell];
                if(shape!=(picker==8?synth.wave:synth.lfoShape)){
                    if(picker==8)synth.wave=shape;else synth.lfoShape=shape;
                    changed();
                }
            }
            picker=0;
        }
        void drawPicker(){
            boolean osc=picker==8;
            int accent=osc?yellow:green;
            canvas.drawColor(0xb0000000);
            box(34,8,732,416,high?Color.WHITE:0xff70694e,16);
            box(36,10,728,412,high?Color.BLACK:0xff201f1a,14);
            box(122,32,104,4,green,2);box(574,32,104,4,red,2);
            label(osc?"OSCILLATEUR":"FORME LFO",400,42,23,yellow);
            canvas.save();canvas.clipRect(48,60,752,404);
            for(int i=0;i<ids().length;i++){
                int x=48+176*(i%4),y=60+86*(i/4)-scroll;
                if(y+80<=60||y>=404)continue;
                int shape=ids()[i];
                boolean active=shape==(osc?synth.wave:synth.lfoShape);
                int ink=active?0xff191a18:accent;
                box(x,y,170,80,active?accent:0xff343632,8);
                canvas.save();canvas.translate(x+29,y+26);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(high?4:3);p.setColor(ink);
                canvas.drawPath(curves[osc?shape:16+shape],p);
                p.setStyle(Paint.Style.FILL);canvas.restore();
                if(active)box(x+60,y+72,50,4,ink,2);
                fitted((osc?oscNames:lfoNames)[i],x+85,y+62,17,active?ink:cream,160);
            }
            canvas.restore();
            if(!osc){
                box(752,60,6,338,0xff70694e,3);
                box(751,60+scroll*169f/344,8,169,green,4);
            }
        }
        boolean help;
        float offset,dragStart;
        final String[] guide={
            "#JOUER DE LA SIRÈNE",
            "Maintenez SIRÈNE pour jouer. Relâchez pour laisser sonner l’écho.",
            "LOCK maintient le son sans garder le doigt sur la touche.",
            "STOP coupe la sirène, les effets, LOCK, FREEZE et THROW.",
            "Glissez vers le haut ou le bas sur un bouton pour le régler.",
            "#SON ET MODULATION",
            "Fréquence règle la hauteur du son. Volume règle le niveau général.",
            "Touchez OSC pour choisir la forme du son, du sinus doux",
            "au carré plus incisif. Touchez à côté pour annuler.",
            "Le LFO fait varier la hauteur. Vitesse LFO règle le rythme",
            "des variations et Profondeur règle leur amplitude.",
            "Glissez dans la grille LFO pour voir les autres formes.",
            "Pour Rise, Dive et les retours, Vitesse règle la durée en ms.",
            "Plus la vitesse augmente, plus le trajet est court.",
            "Les enveloppes et OFF ignorent la synchro.",
            "#OSC",
            "Sinus • Son pur et rond.",
            "Triangle • Son doux, légèrement boisé.",
            "Carré • Alternance franche à parts égales.",
            "Dent de scie • Rampe montante riche en harmoniques.",
            "Scie inversée • Rampe descendante de polarité opposée.",
            "Pulse • Impulsion courte sur un quart du cycle.",
            "PWM • La largeur des impulsions varie lentement.",
            "Trapèze • Pentes droites et sommets plats.",
            "Soft Square • Carré aux angles arrondis.",
            "NJD Vintage • Impulsion asymétrique filtrée.",
            "Sub Oscillator • Renfort une octave en dessous.",
            "Double OSC • Deux voix espacées d’une quinte.",
            "Detuned • Deux voix proches créent un battement.",
            "FM • Modulation à l’octave pour un son métallique.",
            "Bruit blanc • Souffle clair filtré par Fréquence.",
            "Bruit rose • Souffle plus grave filtré par Fréquence.",
            "#LFO",
            "Sinus • Ondulation douce et régulière.",
            "Triangle • Allers-retours à pente constante.",
            "Carré • Alterne entre grave et aigu.",
            "Pulse • Bref passage dans l’aigu à chaque cycle.",
            "Saw Up • Monte en ligne droite puis repart du grave.",
            "Saw Down • Descend puis repart de l’aigu.",
            "Sinus redressé • Deux arches par cycle.",
            "Triangle asymétrique • Montée lente et descente rapide.",
            "Trapèze • Paliers reliés par des pentes.",
            "NJD Classic • Charge et décharge asymétriques.",
            "NJD Mix • Mélange de carré et de courbes analogiques.",
            "Exp Rise • Montée cyclique de plus en plus rapide.",
            "Exp Fall • Descente rapide qui ralentit.",
            "Rise • Part du grave et tient la note cible.",
            "Dive • Part de l’aigu et tient la note cible.",
            "Rise & Fall • Monte puis redescend au relâchement.",
            "Fall & Rise • Descend puis remonte au relâchement.",
            "Release Up • Monte seulement au relâchement.",
            "Release Down • Descend seulement au relâchement.",
            "Sample & Hold • Tire une valeur et la garde un cycle.",
            "Random Smooth • Glisse entre des valeurs aléatoires.",
            "Step Up • Monte en huit marches.",
            "Step Down • Descend en huit marches.",
            "Step Up & Down • Monte et descend par paliers.",
            "Bounce • Rebonds de plus en plus faibles.",
            "Laser • Chute très rapide de la hauteur.",
            "Reverse Laser • Montée très rapide en fin de cycle.",
            "Heartbeat • Deux battements rapprochés.",
            "Accelerate • Ondulations de plus en plus rapides.",
            "Decelerate • Ondulations de plus en plus lentes.",
            "Chaos • Suite irrégulière de hauteurs bornées.",
            "OFF • Hauteur fixe sans modulation LFO.",
            "Chaque appui sur SIRÈNE relance le trajet, même avec LOCK.",
            "#ÉCHO ET ESPACE",
            "Délai règle le temps entre deux échos en millisecondes.",
            "Répétitions règle la part de l’écho renvoyée dans le délai.",
            "Bande colore les répétitions comme une bande magnétique.",
            "Ressort ajoute une réverbération courte et métallique.",
            "#EFFETS ET TEMPO",
            "Tapez sur TAP TEMPO à chaque temps. Les quatre dernières",
            "frappes donnent le tempo en battements par minute (BPM).",
            "SYNC ON cale le délai sur le tempo. SYNC OFF rétablit",
            "le délai manuel. Tourner Délai désactive aussi la synchro.",
            "1/4 vaut un temps, 1/8 un demi-temps et 1/16 un quart.",
            "1/8. est la croche pointée, soit trois quarts de temps.",
            "Dans EFFETS, choisissez une famille à gauche. Faites glisser",
            "les curseurs horizontalement. Touchez les modes pour les changer.",
            "ÉCHO • Mix écho règle les répétitions sans toucher au son direct.",
            "FILTRE • OFF contourne les deux filtres et la résonance.",
            "Le passe-haut enlève les graves. Résonance souligne la coupure.",
            "Glissez le filtre passe-bas à gauche pour adoucir les aigus.",
            "Tout à droite, le filtre est désactivé.",
            "RÉVERB • Ressort dose la réverbération, Déclin sa durée",
            "et Mix réverb son niveau de sortie.",
            "#LIVE  /  HAUTEUR",
            "Maintenez une touche avec un trait pour agir temporairement.",
            "RISE monte et DIVE descend. Ensemble, ils se neutralisent.",
            "Dans EFFETS › HAUTEUR, Montée règle le temps vers les aigus",
            "et Descente vers les graves, retour compris, en LIVE.",
            "Amplitude règle l’étendue des touches RISE et DIVE en LIVE.",
            "OCT − et OCT + transposent d’une octave pendant l’appui.",
            "Glide adoucit les changements de note. À zéro, il est coupé.",
            "Touchez LFO pour choisir LIBRE ou une division du tempo.",
            "Changer Vitesse LFO sur SIRÈNE rétablit le mode libre.",
            "#LIVE  /  RYTHME ET ÉCHO",
            "BURST (triangle) lance une rafale. Retouchez pour la relancer.",
            "CHOP découpe le son pendant l’appui et laisse résonner l’écho.",
            "Dans RYTHME, réglez les impulsions et les vitesses libres",
            "ou choisissez une division du tempo pour CHOP et BURST.",
            "ECHO CUT masque les échos tant que vous gardez le doigt posé.",
            "TAPE STOP ralentit le son. Réglez sa durée dans HAUTEUR.",
            "Maintenez DUB THROW pour envoyer du son dans l’écho.",
            "FREEZE (cercle) boucle les répétitions en cours sans les amplifier.",
            "Retouchez FREEZE pour laisser les échos s’éteindre.",
            "#MÉMOIRES ET PARAMÈTRES",
            "Touchez une des huit mémoires pour rappeler ses réglages.",
            "Vos changements sont enregistrés automatiquement dans",
            "la mémoire soulignée. La dernière utilisée revient au lancement.",
            "Volume, LOCK, FREEZE et THROW restent hors des mémoires.",
            "La roue dentée ouvre les paramètres. Plein écran masque",
            "les barres système. Haute visibilité renforce les contrastes.",
            "Démarrage automatique lance la sirène à l’allumage, sans son.",
            "Quitter la sirène sauvegarde les réglages et revient au bureau.",
            "#TROIS IDÉES À ESSAYER",
            "Écho reggae • Tapez quatre temps, activez SYNC et choisissez",
            "1/8. Jouez une note courte entre deux temps.",
            "Montée • Choisissez la scie montante du LFO, réduisez",
            "sa vitesse et augmentez la profondeur en jouant.",
            "Avec LOCK, combinez RISE et CHOP pour une montée hachée.",
            "Maintenez DIVE et THROW, puis coupez le son avec STOP.",
            "Boucle dub • Maintenez THROW pendant un temps, relâchez",
            "puis activez FREEZE. Jouez par-dessus et terminez avec STOP."
        };
        float helpLimit(){return guide.length*30-258;}
        void drawHelp(){
            canvas.drawColor(0xb0000000);
            box(40,12,720,408,high?Color.WHITE:0xff70694e,17);
            box(42,14,716,404,high?Color.BLACK:0xff201f1a,15);
            label("AIDE   /   DUB Q88",400,54,24,yellow);
            box(66,69,666,2,muted,1);
            canvas.save();canvas.clipRect(66,79,720,343);
            p.setTypeface(bold);p.setTextAlign(Paint.Align.LEFT);
            int first=(int)(offset/30);
            for(int i=first;i<guide.length && i<=first+9;i++){
                String line=guide[i];
                boolean heading=line.charAt(0)=='#';
                int start=heading?1:0;
                p.setTextSize((heading?20:18)+(high?2:0));
                p.setColor(heading?green:cream);
                p.setTextScaleX(Math.min(1f,648/p.measureText(line,start,line.length())));
                canvas.drawText(line,start,line.length(),66,102+i*30-offset,p);
                p.setTextScaleX(1);
            }
            canvas.restore();
            box(730,79,6,264,0xff70694e,3);
            box(728,79+212*offset/helpLimit(),10,52,yellow,5);
            label("Glisser pour défiler",178,389,17,muted);
            box(305,354,190,52,yellow,9);
            label("FERMER",400,387,20,0xff201c16);
        }
        void settings(){
            canvas.drawColor(0xb0000000);
            box(161,31,478,380,0xff090908,17);
            box(161,24,478,380,high?Color.WHITE:0xff70694e,17);
            box(163,26,474,376,high?Color.BLACK:0xff201f1a,15);
            box(190,55,69,4,green,2);box(541,55,69,4,red,2);
            label("PARAMÈTRES",400,65,25,yellow);
            toggle("Plein écran",113,full);
            toggle("Démarrage automatique",180,auto);
            toggle("Haute visibilité",247,high);
            if(Build.VERSION.SDK_INT<19 && !DMX_Q88)
                label("La barre système peut revenir au toucher.",400,305,16,muted);
            box(190,324,247,55,0xffbf3026,9);
            label("Quitter la sirène",314,359,21,Color.WHITE);
            box(448,324,162,55,yellow,9);
            label("FERMER",529,359,21,0xff201c16);
        }
        void closeMenu(){
            help=menu=false;refresh();applyScreen();
        }
        boolean lastBurst;
        final View display=new View(Main.this){
            protected void onDraw(Canvas c){
                boolean burstActive=synth.bursting;
                if(page==2 && lastBurst!=burstActive){lastBurst=burstActive;Panel.this.invalidate();}
                boolean running=synth.burst || synth.bursting || synth.throwing || !synth.idle || synth.gate || synth.hold;
                canvas=c;c.save();c.scale(getWidth()/800f,getHeight()/432f);
                if(!high){dot(552,25,7,0xff060b06);dot(552,25,5,Color.rgb(40,(int)(70+180*synth.lamp),64));}
                scope();
                if(help)drawHelp();else if(menu)settings();else if(picker!=0)drawPicker();
                c.restore();canvas=null;
                if(!help && !menu && picker==0 && running && isShown())postInvalidateDelayed(53);
            }
        };
        void refresh(){
            display.invalidate();
            invalidate();
        }
        int hit(float x,float y){
            if(y>=358&&x>=148&&x<788)return 20+(int)((x-148)/80);
            if(y<49&&x>=655&&x<715)return 37;
            if(y<49&&x>=715)return 12;
            if(y<51&&x>=155&&x<524)return 50+(int)((x-155)/123);
            if(page==2&&x<473){
                if(x<10||x>=466||y<52||y>=346)return -1;
                return y>=248?48+(int)((x-10)/228):40+4*(int)((y-52)/98)+(int)((x-10)/114);
            }
            if(page==1&&x<473){
                if(x<8||x>467||y<54||y>=348)return -1;
                if(x<141)return 60+(int)((y-54)/49);
                if(family!=0){
                    int[] group=groups[family];
                    int control=group[Math.min(group.length-1,(int)((y-54)/(294/group.length)))];
                    return control==77 && x>=305?86:control;
                }
                if(y>=94&&y<164)return x<322?14:30;
                if(y>=165&&y<=225)return 31+(int)((x-146)/81);
                if(y>=264)return x<305?35:36;
                return -1;
            }
            if(x<473&&y>=48&&y<352)return Math.max(0,Math.min(3,(int)(x/117)))+(y<196?0:4);
            if(x<481||x>785)return -1;
            if(y>=176&&y<232)return x<633?8:9;
            if(y>=235&&y<347)return x<622?10:x<698?19:11;
            return -1;
        }
        public boolean onTouchEvent(MotionEvent e){
            int a=e.getActionMasked(),idx=e.getActionIndex();
            if(a==MotionEvent.ACTION_CANCEL){pointer=-1;stopTone();return true;}
            if(help){
                float x=e.getX()*800/getWidth(),y=e.getY()*432/getHeight();
                if(a==MotionEvent.ACTION_DOWN){
                    dragStart=offset+y;
                    if(x>=305&&x<=495&&y>=354&&y<=406)closeMenu();
                }else if(a==MotionEvent.ACTION_MOVE){
                    offset=Math.max(0,Math.min(helpLimit(),dragStart-y));
                    display.invalidate();
                }
                return true;
            }
            if(menu){
                if(a==MotionEvent.ACTION_DOWN){
                    float x=e.getX()*800/getWidth(),y=e.getY()*432/getHeight();
                    if(x>=190&&x<=610&&y>=85&&y<=141){
                        full=!full;prefs.edit().putBoolean("full",full).apply();applyScreen();
                    }else if(x>=190&&x<=610&&y>=152&&y<=208){
                        auto=!auto;prefs.edit().putBoolean("auto",auto).apply();
                    }else if(x>=190&&x<=610&&y>=219&&y<=275){
                        theme(!high);prefs.edit().putBoolean("high",high).apply();invalidate();
                    }else if(y>=324&&y<=379){
                        if(x>=190&&x<=437)quit();
                        else if(x>=448&&x<=610)closeMenu();
                    }
                    display.invalidate();
                }
                return true;
            }
            for(int j=0;j<e.getPointerCount();j++){
                int id=e.getPointerId(j);if(id<0||id>=32)continue;
                float x=e.getX(j)*800/getWidth(),y=e.getY(j)*432/getHeight();
                if(picker!=0 && (id==pointer || (j==idx && (a==0||a==MotionEvent.ACTION_POINTER_DOWN)))){
                    pickerTouch(a==MotionEvent.ACTION_MOVE||j==idx?a:-1,id,x,y);
                    touch[id]=-1;continue;
                }
                if(j==idx&&(a==0||a==MotionEvent.ACTION_POINTER_DOWN)){
                    int k=touch[id]=hit(x,y);initialY[id]=y;
                    if(k>=0&&k<8)start[id]=v[k];
                    if(k==8||k==9)openPicker(k);
                    if(k==19)synth.hold=!synth.hold;
                    if(k==10){synth.gate=true;synth.press++;}
                    if(k==11){stopTone();return true;}
                    if(k>=50&&k<=52)changePage(k-50);
                    if(k>=40&&k<=49){
                        if(k==44)synth.burst=true;
                        if(k==47)synth.freeze=!synth.freeze;
                        liveState();
                    }
                    if(k>=60&&k<66){
                        family=k-60;
                        for(int t=0;t<touch.length;t++)if(touch[t]!=10)touch[t]=-1;
                        liveState();
                    }
                    if(k>=70&&switchFx(k-70)&&!(k==80&&!Synth.cyclic(synth.lfoShape)))editFx(k-70,(fx[k-70]+1)%(upper[k-70]+1));
                    if(k==14){
                        int interval=taps.tap(e.getEventTime());
                        if(interval>0&&interval!=beat){beat=interval;syncDelay();}
                    }
                    if(k==30){sync=!sync;syncDelay();}
                    if(k>=31&&k<=34&&division!=k-31){division=k-31;syncDelay();}
                    if(k==35)liveState();
                    if(k==36)synth.freeze=!synth.freeze;
                    if(k==37 && a==MotionEvent.ACTION_DOWN){resetTouches();help=true;offset=0;}
                    if(k==12 && a==MotionEvent.ACTION_DOWN){resetTouches();menu=true;}
                }else if(a==MotionEvent.ACTION_MOVE){
                    int k=touch[id];
                    if(page==0&&k>=0&&k<8){
                        int n=Math.round(start[id]+(initialY[id]-y)*(max[k]-min[k])/165f);
                        n=Math.max(min[k],Math.min(max[k],n));
                        if(n==v[k])continue;
                        v[k]=n;
                        if(k==4){sync=false;manual=v[4];updateTempo();}
                        if(k==1&&Synth.cyclic(synth.lfoShape)&&fx[10]!=0)editFx(10,0);
                        if(k!=3)changed();
                        applyValues();
                    }
                }else if(j==idx&&(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_POINTER_UP)){
                    int k=touch[id];touch[id]=-1;
                    if((k>=40&&k<50)||k==35)liveState();
                    if(k==10){synth.gate=false;for(int other:touch)if(other==10)synth.gate=true;}
                    if(k>=20&&k<28&&hit(x,y)==k)recall(k-20);
                }
                int control=touch[id];
                if(page==1 && (a==MotionEvent.ACTION_MOVE || (j==idx && (a==0 || a==MotionEvent.ACTION_POINTER_DOWN)))){
                    float f=Math.max(0,Math.min(1,(x-161)/287));
                    if(control==18){
                        int n=Math.round(f*100);
                        if(n!=filter){setFilter(n);changed();}
                    }else if(control>=70&&!switchFx(control-70)){
                        int i=control-70;
                        if(i==7||i==16)f=Math.max(0,Math.min(1,(x-(i==7?160:322))/128));
                        editFx(i,Math.round(lower[i]+f*(upper[i]-lower[i])));
                    }else if(control>=4&&control<=7){
                        int n=Math.round(min[control]+f*(max[control]-min[control]));
                        if(n!=v[control]){
                            v[control]=n;
                            if(control==4){sync=false;manual=n;updateTempo();}
                            applyValues();changed();
                        }
                    }
                }
            }
            if(picker!=0 && a==MotionEvent.ACTION_MOVE)display.invalidate();else refresh();return true;
        }
    }
    protected void onResume(){
        super.onResume();Thread t=new Thread(this::play,"DubQ88");active=t;t.start();
    }
    private void stopPlayback(){active=null;panel.flushMemory(panel.selected);stopTone();}
    protected void onPause(){stopPlayback();super.onPause();}
    // Activity.finish() must never contend with the playback loop.
    private final Object playbackLock=new Object();
    private void play(){synchronized(playbackLock){playStream();}}
    private void playStream(){
        Thread me=Thread.currentThread();if(active!=me)return;
        AudioTrack track=null;
        try{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            int ch=AudioFormat.CHANNEL_OUT_MONO, pcm=AudioFormat.ENCODING_PCM_16BIT;
            int min=AudioTrack.getMinBufferSize(44100,ch,pcm);
            if(min<=0)throw new IllegalStateException("44,1 kHz indisponible");
            track=new AudioTrack(AudioManager.STREAM_MUSIC,44100,ch,pcm,Math.max(min,4096),AudioTrack.MODE_STREAM);
            short[] data=new short[256];track.play();
            while(active==me){
                synth.render(data);
                for(int off=0;off<data.length && active==me;){
                    int w=track.write(data,off,data.length-off);
                    if(w<=0)throw new IllegalStateException("AudioTrack "+w);
                    off+=w;
                }
            }
        }catch(RuntimeException ex){
            android.util.Log.e("DubQ88","Audio",ex);
            runOnUiThread(()->Toast.makeText(this,"Sortie audio indisponible",Toast.LENGTH_LONG).show());
        }finally{if(track!=null)track.release();}
    }
}
