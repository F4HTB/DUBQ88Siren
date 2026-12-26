package fr.dub.q88;
public class Test {
 public static void main(String[] args){
  short[] samples=new short[256];
  for(int wave=0;wave<4;wave++){
   Synth s=new Synth();s.wave=wave;s.render(samples);check(samples,false);
   s.gate=true;s.render(samples);check(samples,true);
   s.spring=100;s.tape=100;s.volume=100;s.delay=80;s.feedback=85;s.speed=120;s.depth=100;s.pitch=1200;
   for(int n=0;n<2000;n++){s.render(samples);check(samples,true);}
   boolean visible=false;for(short v:s.trace)if(v!=0)visible=true;if(!visible)throw new AssertionError("Oscilloscope");
   s.gate=false;for(int n=0;n<20;n++)s.render(samples);check(samples,true);
   s.clear=true;s.render(samples);s.render(samples);check(samples,false);
  }
  Synth.Taps taps=new Synth.Taps();
  taps.tap(0);taps.tap(400);taps.tap(900);
  if(taps.tap(1500)!=500 || taps.tap(2200)!=600 || taps.tap(5000)!=0)throw new AssertionError("Moyenne");
  Synth fx=new Synth();fx.delay=80;fx.tape=0;fx.spring=0;fx.throwing=true;
  for(int n=0;n<10;n++){fx.render(samples);check(samples,false);}
  fx.throwing=false;
  for(int n=0;n<6;n++)fx.render(samples);
  check(samples,true);
  fx.freeze=true;
  short[] period=new short[3528],next=new short[3528];
  for(int n=0;n<10;n++)fx.render(period);
  check(period,true);
  for(int n=0;n<100;n++)fx.render(next);
  if(!java.util.Arrays.equals(period,next))throw new AssertionError("Freeze");
  fx.freeze=false;fx.clear=true;fx.render(samples);fx.render(samples);check(samples,false);
  for(int n=1;n<5;n++){
   Synth switched=new Synth(),reference=new Synth();
   switched.gate=reference.gate=true;
   short[] original=new short[256];
   for(int j=0;j<20;j++){switched.render(samples);reference.render(original);}
   switched.wave=n%4;switched.lfoShape=n;
   switched.render(samples);reference.render(original);
   if(samples[0]!=original[0])throw new AssertionError("Transition");
  }
  int[] times={500,250,375,125};
  for(int i=0;i<4;i++)if(Synth.delayMs(500,i)!=times[i])throw new AssertionError("Tempo");
  float[] expected={1,0,1,-.5f,.5f};
  for(int mode=0;mode<5;mode++){
   Synth s=new Synth();s.lfoShape=mode;s.delay=1500;s.gate=true;
   if(s.modulation(mode,.25f)!=expected[mode])throw new AssertionError("LFO");
   for(int i=0;i<300;i++)s.render(samples);
   check(samples,true);
  }
  Synth raw=new Synth(), smooth=new Synth();
  raw.pitch=smooth.pitch=1200;raw.depth=smooth.depth=0;
  raw.gate=smooth.gate=true;smooth.cutoff=.011f;
  for(int i=0;i<30;i++){raw.render(samples);smooth.render(samples);}
  raw.render(samples);int peak=peak(samples);
  smooth.render(samples);check(samples,true);
  if(peak(samples)>=peak/4)throw new AssertionError("Passe-bas");
  Synth tail=new Synth();
  tail.delay=900;tail.gate=true;
  for(int n=0;n<200;n++)tail.render(samples);
  tail.gate=false;
  for(int n=0;n<200;n++){tail.render(samples);if(tail.idle)throw new AssertionError("Écho coupé");}
  check(samples,true);
  for(int n=0;n<4000 && !tail.idle;n++)tail.render(samples);
  if(!tail.idle)throw new AssertionError("Repos");
  tail.render(samples);check(samples,false);
  tail.gate=true;tail.render(samples);check(samples,true);
  Synth live=new Synth();live.burst=true;live.render(samples);check(samples,true);
  for(int n=0;n<150;n++)live.render(samples);
  if(live.bursting||live.hold)throw new AssertionError("Burst");
  live.gate=true;
  for(int mask=0;mask<1024;mask++){live.live=mask;live.render(samples);if(peak(samples)>31000)throw new AssertionError("Live");}
  if(live.pitch!=480)throw new AssertionError("Transposition");
  if(Math.abs(crossings(8)-96)>1||Math.abs(crossings(4)-24)>1
     ||crossings(15)!=crossings(0)||crossings(1)<=crossings(0)||crossings(2)>=crossings(0))
      throw new AssertionError("Hauteur LIVE");
  Synth loop=new Synth();loop.spring=0;loop.delay=80;loop.tape=0;loop.gate=true;
  for(int n=0;n<40;n++)loop.render(samples);
  loop.freeze=true;loop.gate=false;loop.live=256;
  for(int n=0;n<100;n++)loop.render(samples);
  check(samples,false);
  loop.live=0;for(int n=0;n<5;n++)loop.render(samples);check(samples,true);
  loop.echoMix=0;for(int n=0;n<5;n++)loop.render(samples);check(samples,false);
  loop.gate=true;loop.live=512;loop.brakeMs=100;
  for(int n=0;n<40;n++)loop.render(samples);
  check(samples,false);
  loop.live=0;for(int n=0;n<40;n++)loop.render(samples);check(samples,true);
  loop.highpass=.95f;loop.resonance=1;loop.cutoff=.02f;loop.volume=100;
  loop.decay=.92f;loop.spring=100;loop.feedback=85;
  for(int n=0;n<500;n++){loop.render(samples);if(peak(samples)>31500)throw new AssertionError("Crête");}
  loop.gate=loop.freeze=false;loop.clear=true;loop.render(samples);loop.render(samples);
  check(samples,false);if(!loop.idle)throw new AssertionError("Stop");
  int dry=tailBlocks(0,.76f,1);
  int normal=tailBlocks(100,.76f,1);
  if(dry!=tailBlocks(100,.76f,0) || normal<70 ||
      tailBlocks(100,0,1)>=normal || tailBlocks(100,1,1)<300)
      throw new AssertionError("Durée du ressort");
  combinations();
  for(int mode:new int[]{5,6,7,8,17,18}){
   Synth e=new Synth();e.lfoShape=mode;e.gate=true;e.speed=20;e.depth=80;
   e.echoMix=0;e.spring=0;e.syncedLfo=8;
   short[] block=new short[2205];
   int dir=mode==5||mode==7||mode==18?-1:1;
   e.render(block);
   if(mode<17 && (cycles(block)-24)*dir<5)throw new AssertionError("Attaque "+mode);
   if(mode>=17 && Math.abs(cycles(block)-24)>1)throw new AssertionError("Release anticipé");
   for(int i=1;i<=10;i++)e.render(block);
   if(Math.abs(cycles(block)-24)>1 || e.lamp!=.5f)throw new AssertionError("Plateau");
   e.press++;e.render(block);
   if(mode<17 && (cycles(block)-24)*dir<5)throw new AssertionError("Redéclenchement");
   for(int i=0;i<11;i++)e.render(block);
   e.gate=false;
   for(int i=0;i<7;i++)e.render(block);
   if(mode>=7 && ((cycles(block)-24)*dir<5||peak(block)<1200))throw new AssertionError("Retour "+mode);
   if(mode<7)check(block,false);
   for(int i=0;i<4;i++)e.render(block);
   check(block,false);
  }
  for(int speed:new int[]{1,10,120}){
   Synth e=new Synth();e.lfoShape=5;e.speed=speed;e.gate=true;
   int n=0;
   do{e.render(samples);n+=256;}while(e.lamp!=.5f&&n<500000);
   if(Math.abs(n/44.1-Synth.duration(speed))>7)throw new AssertionError("Durée "+speed);
  }
  System.out.println("Synth OK");
 }
 static int cycles(short[] data){
  int n=0;for(int i=1;i<data.length;i++)if(data[i]>0 && data[i-1]<=0)n++;
  return n;
 }
 static void combinations(){
  java.util.HashSet<Long> signals=new java.util.HashSet<>();
  short[] a=new short[256];
  for(int w=0;w<16;w++)for(int id=0;id<32;id++){
   Synth s=new Synth();s.wave=w;s.lfoShape=id;s.depth=100;s.speed=60;s.pitch=880;
   s.volume=60;s.echoMix=s.spring=s.feedback=0;
   s.render(a);check(a,false);s.gate=true;
   long hash=1,power=0;
   for(int n=0;n<128;n++){
    if(n==88)s.gate=false;
    s.render(a);
    if(peak(a)>=31456)throw new AssertionError("Écrêtage "+w+"/"+id);
    for(short v:a){hash=31*hash+v;if(n<88)power+=v*v;}
   }
   if(power<1000000000L||!signals.add(hash))throw new AssertionError("Faible ou identique "+w+"/"+id);
   check(a,false);
   s.hold=true;s.press++;s.render(a);check(a,true);
   s.hold=false;s.clear=true;s.render(a);s.render(a);check(a,false);
   if(!s.idle)throw new AssertionError("STOP");
  }
  System.out.println(signals.size()+" signaux PCM distincts");
 }
 static int tailBlocks(int spring,float decay,float mix){
  Synth s=new Synth();s.echoMix=0;s.feedback=0;s.spring=spring;s.decay=decay;s.reverbMix=mix;
  short[] a=new short[256];s.gate=true;
  for(int n=0;n<52;n++)s.render(a);
  s.gate=false;int last=0;
  for(int n=0;n<3000&&!s.idle;n++){
   s.render(a);if(peak(a)>46)last=n;
  }
  if(!s.idle)throw new AssertionError("Retour au repos");
  return last;
 }
 static int crossings(int keys){
  Synth s=new Synth();s.gate=true;s.depth=s.spring=0;s.echoMix=0;s.live=keys;s.sweepMs=80;
  short[] a=new short[4410];for(int i=0;i<4;i++)s.render(a);
  int n=0;for(int i=1;i<a.length;i++)if(a[i]>0 && a[i-1]<=0)n++;
  return n;
 }
 static int peak(short[] a){int max=0;for(short v:a)max=Math.max(max,Math.abs((int)v));return max;}
 static void check(short[] a,boolean sound){int max=peak(a);if((max>0)!=sound||max>19950)throw new AssertionError(max);}
}
