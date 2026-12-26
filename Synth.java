package fr.dub.q88;
final class Synth {
    volatile int pitch=480, speed=36, depth=52, delay=320, feedback=44, volume=15, spring=16, tape=32, wave;
    volatile int lfoShape,press;
    private int seenPress;
    private boolean held;
    private float excursion;
    private boolean returning;
    private float startPitch,startLevel;
    private int returnPos,returnLength;
    private double returnFactor,returnStep;
    private float lastFactor=1;
    volatile float cutoff=1,highpass,resonance,echoMix=1,decay=.76f,reverbMix=1;
    private float hp,dc,q,room,regen=.76f;
    private float band,integrator,center=.06f,lastCorner=-1,cornerGoal;
    // TPT band-pass centred on the active cutoff. With both ends open,
    // emphasise the siren midrange instead of the inaudible Nyquist region.
    private void tunePeak(float lp,float high){
        float corner=lp<1?lp:high>0?high:.12f;
        if(corner==lastCorner)return;
        lastCorner=corner;
        cornerGoal=(float)Math.tan(Math.min(1.05,-.5*Math.log(1-corner)));
    }
    private boolean tankUsed;
    private float pole, gain=1;
    static final class Taps {
        final long[] times=new long[4];
        int count;
        int tap(long now){
            if(count>0 && now-times[count-1]>1500)count=0;
            if(count>0 && now-times[count-1]<160)return 0;
            if(count==4){System.arraycopy(times,1,times,0,3);count--;}
            times[count++]=now;
            return count<2?0:Math.round((now-times[0])/(float)(count-1));
        }
    }
    static int delayMs(int beat,int division){
        return division==0?beat:division==1?(beat+1)/2:division==2?(3*beat+2)/4:(beat+2)/4;
    }
    // IDs 0..8 are already stored in the eight memories. Never use grid indices here.
    static boolean envelope(int id){return (id>=5 && id<=8)||id==17||id==18;}
    static boolean cyclic(int id){return !envelope(id)&&id!=19;}
    static int duration(int speed){return Math.round(10000f/speed);}
    private static final float[] sine=new float[4096],noiseGain=new float[1024];
    private static final float[][] curves=new float[31][];
    static {
        for(int i=0;i<4096;i++)sine[i]=(float)Math.sin(i*Math.PI/2048);
        // Compensate RMS loss of a one-pole filter fed with white noise.
        for(int i=0;i<noiseGain.length;i++){
            double c=Math.max(.002,i/1024.0);
            noiseGain[i]=(float)(1.36*Math.sqrt((2-c)/c));
        }
        for(int id:new int[]{13,15,25,26,28,29,30}){
            float[] a=curves[id]=new float[1024];
            for(int i=0;i<a.length;i++){
                double t=i/1024.0;
                switch(id){
                    case 13:
                        double u=t<.32?t/.32:(1-t)/.68;
                        a[i]=(float)(1-2*(Math.exp(-4*u)-.01831564)/.98168436);break;
                    case 15:a[i]=(float)(2*Math.expm1(4*t)/Math.expm1(4)-1);break;
                    case 25:a[i]=(float)(2*Math.abs(Math.sin(5*Math.PI*t))*Math.exp(-2.6*t)-1);break;
                    case 26:a[i]=(float)(2*Math.exp(-10*t)-1);break;
                    case 28:
                        double x=(t-.16)*19,y=(t-.36)*14;
                        a[i]=(float)(2*Math.exp(-x*x)+1.4*Math.exp(-y*y)-1);break;
                    default:a[i]=(float)Math.sin(2*Math.PI*(id==29?t+3*t*t:7*t-3*t*t));
                }
            }
        }
    }
    private int seed=29381;
    private float from=-.65f,to=.74f,chaos=.37f;
    private void nextRandom(int id){
        if(id==31){chaos=3.97f*chaos*(1-chaos);return;}
        seed=1664525*seed+1013904223;
        from=to;to=seed*4.656613e-10f;
    }
    static float trap(float t){return Math.max(-1,Math.min(1,2.5f-10*Math.abs(t-.5f)));}
    static float modulation(int mode,float t){
        int i=(int)(t*1024)&1023;
        switch(mode){
            case 0:return sine[(int)(t*4096)&4095];
            case 1:return 1-4*Math.abs(t-.5f);
            case 2:return t<.5f?1:-1;
            case 3:return 2*t-1;
            case 4:return 1-2*t;
            case 9:return t<.25f?1:-1;
            case 10:return 2*Math.abs(sine[(int)(t*4096)&4095])-1;
            case 11:return t<.75f?t*(8f/3)-1:7-8*t;
            case 12:return trap(t);
            case 13:case 15:case 25:case 26:case 28:case 29:case 30:return curves[mode][i];
            case 14:return .55f*curves[13][i]+(t<.32f?.45f:-.45f);
            case 16:return curves[15][1023-i];
            case 22:return (int)(t*8)*(2f/7)-1;
            case 23:return 1-(int)(t*8)*(2f/7);
            case 24:return 1-.5f*Math.abs((int)(t*8)-4);
            case 27:return curves[26][1023-i];
            case 19:return 0;
            default:return 0;
        }
    }
    private float movement(int id,float t){
        if(id==20)return to;
        if(id==21)return from+(to-from)*t*t*(3-2*t);
        if(id==31)return chaos*2-1;
        return modulation(id,t);
    }
    // Held pad bits follow the ten LIVE controls, left to right.
    volatile int live, glide, sweepMs=700, fallMs=700, span=12, brakeMs=800, count=4;
    volatile float chopHz=6, burstHz=6, syncedLfo;
    private float sweep,octave,brake,ratio=1,chopPhase,chopLevel=1,burstPhase,cut=1;
    private int pulses;
    private short previous;
    private static float approach(float from,float to,float delta){
        return from<to?Math.min(to,from+delta):Math.max(to,from-delta);
    }
    private float pitchRatio(int keys,float seconds){
        int dir=(keys&1)-((keys>>1)&1);
        sweep=approach(sweep,dir,seconds*1000/(dir>sweep?sweepMs:fallMs));
        int oct=((keys>>3)&1)-((keys>>2)&1);
        octave=approach(octave,oct,glide==0?2:seconds*1000/glide);
        brake=approach(brake,(keys&512)!=0?1:0,seconds*1000/brakeMs);
        return (float)Math.pow(2,octave+sweep*span/12f)*(1-brake);
    }
    volatile boolean burst,bursting;
    volatile boolean gate, hold, clear, throwing, freeze;
    private int lastWave,lastMode,frozenDelay;
    private float send;
    static final class Voice {
        private float widthPhase,aux,analog,low,pinkA,pinkB,pinkC;
        private int noise=74291;
        // PolyBLEP correction at each discontinuity, with phase in cycles.
        private static float edge(float t,float dt){
            if(dt<=0)return 0;
            if(t<dt){float u=t/dt-1;return -u*u;}
            if(t>1-dt){float u=(t-1)/dt+1;return u*u;}
            return 0;
        }
        private static float pulse(float t,float dt,float width){
            float u=t-width;
            return (t<width?1:-1)+edge(t,dt)-edge(u<0?u+1:u,dt)+1-2*width;
        }
        float sample(int id,float t,float dt){
            int k=(int)(t*4096)&4095;
            switch(id){
                case 0:return sine[k];
                case 1:return 1-4*Math.abs(t-.5f);
                case 2:return .72f*pulse(t,dt,.5f);
                case 3:return 2*t-1-edge(t,dt);
                case 4:return 1-2*t+edge(t,dt);
                case 5:return .72f*pulse(t,dt,.25f);
                case 6:
                    widthPhase+=.37f/44100;if(widthPhase>=1)widthPhase--;
                    return .68f*pulse(t,dt,.48f+.27f*sine[(int)(4096*widthPhase)]);
                case 7:return .8f*trap(t);
                case 8:float a=sine[k];return 1.65f*a/(1+1.1f*Math.abs(a));
                case 9:
                    analog+=Math.min(.85f,dt*19)*(.84f*pulse(t,dt,.34f)-analog);
                    return analog;
                case 10:case 11:case 12:
                    aux+=dt*(id==10?.5f:id==11?1.5f:1.006f);if(aux>=1)aux--;
                    return .72f*sine[k]+.54f*sine[(int)(aux*4096)];
                case 13:
                    float index=1.35f/(1+dt*dt*450);
                    return .77f*sine[(k+(int)(652*index*sine[(2*k)&4095]))&4095];
                default:
                    noise=1664525*noise+1013904223;
                    float white=noise*4.656613e-10f;
                    if(id==15){
                        pinkA=.99765f*pinkA+.099046f*white;
                        pinkB=.963f*pinkB+.2965164f*white;
                        pinkC=.57f*pinkC+1.0526913f*white;
                        white=.48f*(pinkA+pinkB+pinkC+.1848f*white);
                    }
                    float coeff=Math.min(.99f,6.28f*dt);
                    low+=coeff*(white-low);
                    float v=low*(id==15?1.4f:noiseGain[(int)(1024*coeff)]);
                    return v/(1+.24f*Math.abs(v));
            }
        }
    }
    private Voice current=new Voice(),old=new Voice();
    private final float[] echo=new float[67200];
    private float phase,lfo,env,freq=480,vol,lag=14112,filtered;
    private int pos, index, tick, quiet;
    volatile boolean idle=true;
    private float dampA,dampB,dampC,flutter,dispersion;
    private final float[] tank=new float[3*4096];
    final short[] trace=new short[256];
    volatile float lamp;
    void render(short[] out){
        if(clear){
            clear=false;
            java.util.Arrays.fill(echo,0);
            java.util.Arrays.fill(tank,0);
            frozenDelay=0;dc=integrator=band=room=send=pole=env=filtered=dampA=dampB=dampC=dispersion=0;
            pulses=0;bursting=held=returning=false;excursion=0;
            sweep=octave=brake=chopPhase=0;ratio=chopLevel=cut=1;
            silence();
            if(previous!=0){
                int fade=Math.min(96,out.length);
                for(int i=0;i<fade;i++)out[i]=(short)(previous*(fade-i-1)/fade);
                java.util.Arrays.fill(out,fade,out.length,(short)0);
                previous=0;return;
            }
        }
        float target=(hold||gate)?1:0, hz=pitch, rate=speed/441000f, amount=depth*.009f;
        int keys=live;
        if(burst){burst=false;pulses=count;burstPhase=0;bursting=true;}
        float lfoHz=syncedLfo;
        if(lfoHz>0)rate=lfoHz/44100;
        float back=feedback*.01f, level=volume*.0028f, time=delay*44.1f;
        int shape=wave, mode=lfoShape; float filter=cutoff, mod=0; float mix=spring*.01f*reverbMix, color=tape*.01f;
        float hpTarget=highpass,qTarget=resonance,decayTarget=decay<=.76f?decay:.76f+.77f*(decay-.76f);
        boolean frozen=freeze;
        float injection=throwing?1:0;
        if(!frozen)frozenDelay=0;
        boolean contour=envelope(mode),releaseOnly=mode==17||mode==18;
        boolean reverse=mode==7||mode==8||releaseOnly, rise=mode==5||mode==7||mode==18;
        int travelMs=contour?duration(speed):0;
        int serial=press;
        boolean restart=contour && target>0 && (!held || serial!=seenPress || mode!=lastMode);
        boolean blend=restart && !idle && env>.001f;
        if(!reverse || target>0 || pulses>0 || mode!=lastMode)returning=false;
        else if(held){
            returning=true;
            startPitch=excursion;
            startLevel=env;
            returnPos=0;
            returnLength=Math.round(44.1f*travelMs);
            // A constant frequency ratio per sample gives a linear glide in semitones.
            returnFactor=lastFactor;
            returnStep=Math.pow((1+(rise?-amount:amount))/returnFactor,1.0/returnLength);
        }
        held=target>0;
        seenPress=serial;

        // A full pitch excursion settles to 1% and the release to -60 dB.
        float rc=contour?4.60517f/(44.1f*travelMs):0;
        float origin=rise?-1:1;
        if(restart)excursion=releaseOnly?0:origin;
        float factor=1;
        if(idle){lastWave=shape;lastMode=mode;lag=time;}
        if(idle && target==0 && injection==0 && pulses==0){
            // Keep the output stream warm and advance modulation once per block.
            lfo+=rate*out.length; lfo-=(int)lfo;
            flutter+=.000015f*out.length; flutter-=(int)flutter;
            ratio=1;sweep=octave=brake=0;cut=chopLevel=1;previous=0;
            gain=filter; pole=0; freq=hz; vol=level; lag=time;
            java.util.Arrays.fill(out,(short)0);
            return;
        }
        idle=false;
        boolean fading=target==0 && injection==0 && pulses==0;
        float nextRatio=(keys&527)==0 && ratio==1 && sweep==0 && octave==0 && brake==0
                ?1:pitchRatio(keys,out.length/44100f);
        float pitchStep=(nextRatio-ratio)/out.length;
        float glideRate=glide==0?.003f:Math.min(.1f,6.9f/(44.1f*glide));
        float burstStep=burstHz/44100, chopStep=chopHz/44100;
        boolean chopping=(keys&32)!=0;
        if(!chopping)chopPhase=0;
        float echoTarget=(keys&256)!=0?0:echoMix;
        boolean useRoom=mix>0 || room>.0001f;
        if(!useRoom && tankUsed){
            java.util.Arrays.fill(tank,0);dampA=dampB=dampC=dispersion=room=0;
        }
        tankUsed=useRoom;
        boolean extraFilter=hpTarget!=0 || hp!=0 || qTarget!=0 || q!=0;
        boolean peakOn=qTarget!=0 || q!=0;
        if(peakOn)tunePeak(filter,hpTarget);
        else integrator=band=0;
        if(!extraFilter)dc=0;
        if(shape!=lastWave){Voice swap=current;current=old;old=swap;}
        boolean random=mode==20||mode==21||mode==31;
        // Crossfade at identical phases for one audio block.
        float step=1f/out.length;
        for(int i=0;i<out.length;i++){
            float trigger=target;
            if(pulses>0){
                trigger=burstPhase<.5f?1:0;
                burstPhase+=burstStep;
                if(burstPhase>=1){burstPhase--;if(--pulses==0)bursting=false;}
            }
            if(returning){
                float t=++returnPos/(float)returnLength;
                excursion=startPitch+(origin-startPitch)*t;
                if(t>.8f){
                    float f=Math.max(0,5*(1-t));
                    env=startLevel*f*f*(3-2*f);
                }
                if(returnPos>=returnLength)returning=false;
            }else env+=(trigger-env)*(trigger>0?.006f:pulses>0?.009f:.0012f);
            if(chopping || chopLevel!=1){
                chopLevel=approach(chopLevel,chopping&&chopPhase>=.5f?0:1,.006f);
                if(chopping){chopPhase+=chopStep;if(chopPhase>=1)chopPhase--;}
            }
            ratio+=pitchStep;
            vol+=(level-vol)*.002f;
            freq+=(hz-freq)*glideRate;
            lfo+=rate;if(lfo>=1){lfo--;if(random)nextRandom(mode);}
            if(returning)mod=excursion;
            else if(contour){
                float goal=0;
                excursion+=(goal-excursion)*rc;
                if(Math.abs(goal-excursion)<.01f)excursion=goal;
                mod=excursion;
            }else mod=mode==0?sine[(int)(lfo*4096)]:movement(mode,lfo);
            if(returning){
                returnFactor*=returnStep;
                factor=(float)returnFactor;
            }else{
                factor=1+amount*mod;
                if(mode!=lastMode || blend)factor+=(lastFactor-factor)*(1-i*step);
            }
            float dt=Math.min(.32f,Math.max(0,ratio)*freq*factor/44100f);
            phase+=dt;
            if(phase>=1)phase--;
            float tone=current.sample(shape,phase,dt);
            if(shape!=lastWave)tone+=(old.sample(lastWave,phase,dt)-tone)*(1-i*step);
            flutter+=.000015f;if(flutter>=1)flutter--;
            float distance;
            if(frozen){
                // Recirculate a fixed integer period without gain or interpolation loss.
                if(frozenDelay==0)frozenDelay=Math.round(lag+color*17*sine[(int)(flutter*4096)]);
                distance=frozenDelay;
            }else{
                lag+=(time-lag)*.00025f;
                distance=lag+color*17*sine[(int)(flutter*4096)];
            }
            int at=pos-(int)distance;if(at<0)at+=echo.length;
            float fraction=distance-(int)distance;
            float wet=echo[at]*(1-fraction)+echo[at==0?echo.length-1:at-1]*fraction,dry=tone*env*chopLevel;
            if(ratio<.05f){tone*=Math.max(0,ratio*20);dry=tone*env*chopLevel;}
            filtered+=(.28f-.20f*color)*(wet-filtered);
            send+=(injection-send)*.005f;
            float drive=frozen?wet:dry+back*filtered+send*tone*.8f;
            echo[pos]=frozen?wet:Math.max(-1f,Math.min(1f,drive/(1+.38f*color*Math.abs(drive))));
            if(++pos==echo.length)pos=0;
            // Short dispersive all-pass feeding three damped reflections.
            if(cut!=echoTarget)cut=approach(cut,echoTarget,.002f);
            float input=dry+.65f*cut*(wet+color*(filtered-wet));
            float signal=input;
            if(useRoom){
                room+=(mix-room)*.003f;
                regen+=(decayTarget-regen)*.002f;
                float diff=dispersion-.55f*input;
                dispersion=input+.55f*diff;
                // Orthogonal feedback: keep the three returns independent instead of
                // averaging away their energy on every reflection.
                dampA+=.83f*(tank[(index-1301)&4095]-dampA);
                dampB+=.83f*(tank[4096+((index-1867)&4095)]-dampB);
                dampC+=.83f*(tank[8192+((index-2587)&4095)]-dampC);
                float sum=(dampA+dampB+dampC)*(2f/3);
                float excite=.31f*diff;
                tank[index]=excite+regen*(sum-dampA);
                tank[4096+index]=-excite+regen*(sum-dampB);
                tank[8192+index]=excite+regen*(sum-dampC);
                if(fading && (Math.abs(dampA)+Math.abs(dampB)+Math.abs(dampC)>1e-6f
                        || Math.abs(excite)>1e-6f))fading=false;
                index=(index+1)&4095;
                float springOut=dampA+dampB-dampC;
                signal+=room*springOut/(1+.85f*Math.abs(springOut));
            }
            if(fading && Math.abs(drive)>1e-6f)fading=false;
            if(gain!=1 || filter!=1){
                gain+=(filter-gain)*.004f;
                if(filter==1 && gain>.9999f)gain=1;
                pole+=gain*(signal-pole);
            }else pole=signal;
            float output=pole;
            if(extraFilter){
                hp+=.003f*(hpTarget-hp);q+=.003f*(qTarget-q);
                if(hpTarget==0 && hp<.00001f)hp=0;
                if(qTarget==0 && q<.00001f)q=0;
                dc+=hp*(pole-dc);
                output-=dc*Math.min(1,hp*100);
                if(peakOn){
                    center+=(cornerGoal-center)*.003f;
                    float coupled=1/(1+center*(center+.65f));
                    float bp=(band+center*(output-integrator))*coupled;
                    float lp=integrator+center*bp;
                    band=2*bp-band;
                    integrator=2*lp-integrator;
                    output+=q*bp/(1+.65f*Math.abs(bp));
                }
            }
            float sample=vol*output;
            out[i]=(short)(32767*(sample>.96f?.96f:sample<-.96f?-.96f:sample));
        }
        lastFactor=factor;previous=out[out.length-1];ratio=nextRatio;
        lastWave=shape;lastMode=mode;
        // Require a full echo buffer below threshold, including gaps between repeats.
        quiet=fading?quiet+out.length:0;
        if(quiet>=echo.length){silence();return;}
        lamp=.5f+.5f*mod;
        if(++tick>=9){
            tick=0;
            synchronized(trace){System.arraycopy(out,0,trace,0,Math.min(trace.length,out.length));}
        }
    }
    private void silence(){
        quiet=tick=0;
        synchronized(trace){java.util.Arrays.fill(trace,(short)0);}
        idle=true;
    }
}
