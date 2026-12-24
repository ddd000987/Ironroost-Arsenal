"""Ironroost-Arsenal original mono effects. No samples, external presets or recorded audio."""
from pathlib import Path
import json
import subprocess
import numpy as np

RATE = 44100


def voice(seed, laser, style, index):
    rng = np.random.default_rng(seed)
    t = np.arange(int(RATE*1.45))/RATE
    sig = np.zeros_like(t)
    ratio = [1.27, .94, 1.43, 1.12, .79, 1.03, .91, .68, .55][index%9]

    def tone(start, amp, freq, end, sweep, decay, attack=.00045, fm=0):
        u=np.maximum(t-start,0)
        phase = 2*np.pi*(end*u+(freq-end)*sweep*(1-np.exp(-u/sweep)))
        env = np.exp(-u/decay)*(1-np.exp(-u/attack))
        sig[:] += amp*env*np.sin(phase+fm*np.sin(1.43*phase)*np.exp(-u/.056))

    def air(start, amp, width, decay, attack=.0002, highpass=0):
        u=np.maximum(t-start,0)
        x=rng.normal(0,1,len(t))
        def smooth(samples):
            return np.convolve(x,np.ones(samples)/samples,"same")
        v=smooth(width)
        if highpass:
            v-=smooth(highpass)
        sig[:] += amp*v/v.std()*np.exp(-u/decay)*(1-np.exp(-u/attack))

    def metal(at, vol, key):
        air(at,.44*vol,3,.008,highpass=15)
        for factor in (1,1.56,2.69,3.22):
            f=key*factor*rng.uniform(.95,1.05)
            tone(at,.22*vol,f*1.07,f,.006,.018*factor**.5)

    compact=False
    if style in ("dry","mag-in","mag-out"):
        compact=True
        if laser:
            up=style=="mag-in"
            low,high=(335,1130) if up else (1230,290)
            if style=="dry":
                tone(0,.6,430,180,.017,.034,fm=.85)
                tone(.042,.4,280,140,.01,.029)
            else:
                tone(0,.47,low,high,.07,.09,.009,.53)
                tone(.09,.4,high*1.25,high*1.5,.024,.055)
                air(.03,.12,10,.065,.013)
        else:
            metal(0,.95,1170)
            tone(0,.58,540,181,.006,.014)
            if style!="dry":
                air(.018,.17,6,.046,.009,64)
                metal(.047,.51,1720)
                metal(.133,.91,705 if style=="mag-in" else 1110)
                tone(.133,.68,420,105,.012,.023)
                if style=="mag-in":
                    metal(.179,.53,1440)
    elif style=="pulse" or style=="support":
        for j,f in enumerate((554,830,1108) if index%2 else (698,880,1396)):
            tone(j*.043,.36,f*.9,f,.008,.095,.007,.31 if laser else .06)
        air(0,.07,13,.084,.022)
    elif style=="jet":
        air(0,.48,8,.095,.037,90)
        tone(.004,.53,180 if laser else 650,1460 if laser else 100,.06,.08,.027)
        if not laser:
            metal(0,.48,1287)
    elif laser or style=="beam":
        # A swept optical transient, resonant body and delayed, harmonically related shimmer.
        heavy=style=="blast"
        key=(185 if heavy else 435)*ratio
        dur=(.12 if heavy else .051)*ratio**-.58
        tone(0,.47,6*key,1.6*key,.014,dur*.44,.00065,1.07)
        tone(0,.85,2.42*key,.62*key,dur*.46,dur,.0008,.83)
        tone(.002,.66,key*.87,73*ratio,.029,dur*1.33,.0018)
        tone(.013,.29,key*2.1,key*(1.82 if index%2 else 1.24),.055,dur*1.46,.004,.41)
        for j in range(1+index%3):
            tone(.016+j*.022,.16,key*(4+j*.5),key*1.55,.03,dur,.002)
        air(0,.134,4,dur*.48,highpass=35)
        if heavy:
            tone(.018,.92,205,39,.039,.183,.009,.55)
            air(.025,.24,45,.14,.012)
    else:
        heavy=style=="blast" or index==8
        # Direct crack, low pressure impulse, turbulent tail and action return.
        air(0,.67,1,.0048,highpass=6)
        air(.0007,.8,5,.014/ratio,highpass=34)
        air(.0016,.69,21,.041/ratio,highpass=140)
        air(.003,.5,71,.065/ratio)
        tone(.0004,1.1,545*ratio,96*ratio,.006,.034)
        tone(.002,1.03,163*ratio,62*ratio,.019,.06/ratio,.0015)
        if heavy:
            air(.017,.72,54,.175,.009)
            air(.076,.49,108,.188,.03)
            tone(.011,.93,110,38,.064,.171,.004)
        else:
            metal(.012,.45,912*ratio)
            metal(.046/ratio,.34,720*ratio)
            if index in (4,7):
                air(.008,.42,9,.046)
                metal(.177,.29,615)
        for delay,gain,width in [(.026,.29,13),(.064,.27,22),(.126,.19,29),(.212,.11,44)]:
            air(delay/ratio,gain,width,.06/ratio,.003)
    wet = np.tanh(sig*1.13)
    for delay,vol in ((.041,.114),(.083,.096),(.153,.066),(.236,.043)):
        k=int(RATE*delay*rng.uniform(.93,1.07))
        sig[k:] += wet[:-k]*vol*(.4 if compact else 1)
    sig=np.tanh(sig*1.25)
    sig -= np.convolve(sig,np.ones(1250)/1250,"same")
    last=np.flatnonzero(np.abs(sig)>.0012)[-1]
    sig=sig[:last+1100]
    sig[-900:]*=np.linspace(1,0,900)
    sig[:12]*=np.linspace(0,1,12)
    return (.81*sig/np.abs(sig).max()).astype("<f4").tobytes()


def soundbank(folder: Path, laser, guns, tools, towers, drones):
    clips=folder/"sounds"
    clips.mkdir(parents=True,exist_ok=True)
    table={}

    def make(key, kind, index=0):
        data=voice(503+sum((i+1)*ord(c) for i,c in enumerate(key))+laser*1031,laser,kind,index)
        subprocess.run(["ffmpeg","-v","error","-y","-f","f32le","-ar",str(RATE),"-ac","1","-i","-",
                        "-map_metadata","-1","-c:a","libvorbis","-q:a","5","-fflags","+bitexact",
                        "-flags:a","+bitexact",str(clips/(key+".ogg"))],input=data,check=True)

    def event(key, clip, gain, pitch=1, varied=False):
        table[key]={"sounds":[dict(type="file",name="ironroost:"+clip,volume=gain,pitch=round(pitch*r,3))
                              for r in ((.968,1,1.032) if varied else (1,))]}

    for clip,style in [("mag-in","mag-in"),("mag-out","mag-out"),("dry","dry"),("thump","blast"),
                       ("jet","jet"),("pulse","pulse"),("beam","beam")]:
        make(clip,style)
    for n,gun in enumerate(guns):
        make(gun,"shot",n)
        base="gun."+gun+"."
        event(base+"shoot",gun,[.73,.79,.57,.68,.86,.61,.76,.88,.77][n],1,True)
        for fx,clip in [("empty","dry"),("reload-start","mag-out"),("reload-finish","mag-in")]:
            event(base+fx,clip,.37 if fx=="empty" else .47,1.17-.05*n)
    for n,name in enumerate(tools[:-1]+["rocket-launcher"]):
        if n<4:
            event("gun."+name+".throw","jet",.61,.9+.08*n)
        event("gun."+name+".explode","beam" if name=="flashbang" else "thump",.78,[1,.92,1.37,.71,.82][n],True)
    for n,name in enumerate(dict.fromkeys(towers+drones)):
        for fx in (["shoot"] if name in ("machine_gun","shield_generator") else ["shoot","hit"]):
            clip="unit-"+name+"-"+fx
            kind=("support" if name in ("healing","shield_generator") else
                  "beam" if name in ("slowness","laser") else "blast" if fx=="hit" else "shot")
            make(clip,kind,[3,2,7,3,5,1,8,4,6][n]+(9 if fx=="hit" else 0))
            event("unit."+name+"."+fx,clip,.48 if name in ("machine_gun","healing") else .63,
                  .82 if fx=="hit" else 1,True)
    for key,clip,pitch in [("feedback.hit","dry",1.32),("feedback.headshot","mag-in",1.49),
                           ("feedback.kill","pulse",1.6),("mechanism.equip","mag-in",1.21),
                           ("mechanism.open","mag-out",.78),("mechanism.close","mag-in",.9)]:
        event(key,clip,.58,pitch)
    (folder/"sounds.json").write_bytes((json.dumps(table,indent=2)+"\n").encode())

