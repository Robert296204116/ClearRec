"""Compare the exact Android enhancement code on public test pairs and a synthetic regression set."""
from pathlib import Path
import argparse, csv, hashlib, json, subprocess, urllib.request, os, tempfile
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from pystoi import stoi
from demo import make

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build/bench"
ASSETS=ROOT/"app/src/main/assets"
def read(f):
    sr,x=wavfile.read(f)
    assert x.dtype==np.int16 and x.ndim==1
    x=x.astype(np.float64)/32768
    return resample_poly(x,16000,sr) if sr!=16000 else x

def save(f,x,rate=16000):
    wavfile.write(f,rate,np.rint(np.clip(x,-.999,.999)*32767).astype("<i2"))

def verify(directory, fetch):
    index=json.loads((ROOT/"lab/umj.json").read_text())
    cases=set()
    for r in index["entries"]:
        _,folder,name=r['path'].split('/')
        cases.add(folder)
        dest=directory/folder/name
        if not dest.exists() and fetch:
            url="https://raw.githubusercontent.com/echo1453/Evaluation-Framework-on-UMJ/"+index['commit']+'/'+r['path']
            dest.parent.mkdir(parents=True,exist_ok=True)
            with urllib.request.urlopen(url,timeout=45) as response:
                payload=response.read(500000)
        else:
            payload=dest.read_bytes()
        # Git's object identifier verifies that the bench used the specified data revision.
        digest=hashlib.sha1(b"blob %d\0"%len(payload)+payload).hexdigest()
        if digest!=r["sha"]: raise ValueError("Reference data mismatch: "+str(dest))
        if not dest.exists():dest.write_bytes(payload)
    return sorted(cases)

def synthetic():
    speech=read(ROOT/"lab/speech.wav")
    t=np.arange(len(speech))/16000
    rng=np.random.default_rng(27)
    for name,x in [
        ("clean",speech),
        ("tone_hiss",make().astype(float)/32768),
        ("slow_tone",speech*.53+.18*np.sin(2*np.pi*(890*t+3*np.sin(3*t)))+.012*rng.normal(size=t.size)),
        ("white_0dB",.65*(speech+speech.std()*rng.normal(size=t.size))),
        ("white_m10dB",.38*(speech+np.sqrt(10)*speech.std()*rng.normal(size=t.size))),
        ("clip",np.clip(.8*speech+.37*np.sin(2*np.pi*2420*t),-.30,.30)*3.3)]:
        case=OUT/"sim"/name
        case.mkdir(exist_ok=True,parents=True)
        save(case/"Raw.wav",speech)
        save(case/"A0.wav",x)
        yield "sim",name,case

def score(r,y):
    n=min(len(r),len(y))
    if abs(len(r)-len(y))>2000: raise ValueError("duration mismatch")
    a=r[:n]; b=y[:n]
    z=a*np.dot(a,b)/(np.dot(a,a)+1e-12)
    return (round(float(stoi(a,b,16000)),4),
            round(float(10*np.log10((np.dot(z,z)+1e-14)/(np.dot(b-z,b-z)+1e-14))),2),
            round(float(10*np.log10(np.mean(b*b)+1e-14)),2),int(n))

def run(args):
    os.chdir(ROOT)
    OUT.mkdir(parents=True,exist_ok=True)
    if not args.compiled:subprocess.run(["bash","lab/test.sh"],check=True)
    tests=list(synthetic())
    if args.umj or args.fetch:
        d=args.umj or ROOT/".cache/UMJ"
        tests.extend(("umj",name,d/name) for name in verify(d,args.fetch))
    rows=[]
    for category,name,folder in tests:
        ref=read(folder/"Raw.wav")
        work=OUT/"renders"/name
        work.mkdir(parents=True,exist_ok=True)
        cmd=["java","-cp","build/lab:.cache/ort.jar","org.clearrec.Render",ASSETS/"gtcrn.onnx",folder/"A0.wav",work]
        for options in ([],["--plain"]):
            info=subprocess.check_output(cmd+options,text=True)
            if not options:(work/"quality.json").write_text(info)
        methods={"input":folder/"A0.wav","filter":work/"standard.wav","voice":work/"strong.wav","gtcrn":work/"gtcrn.wav"}
        if category=="umj":methods["paper_notch"]=folder/"A2a.wav"
        x=read(methods["input"])
        if args.deepfilter:
            tmp=work/"df";tmp.mkdir(exist_ok=True)
            save(work/"df.wav",resample_poly(x,3,1)*.55,48000)
            subprocess.run([str(args.deepfilter),"-D","-o",str(tmp),str(work/"df.wav")],check=True)
            methods["df_0.5.6"]=tmp/"df.wav"
        print(category,name,end=" ")
        for method,f in methods.items():
            y=read(f)
            if method in ["filter","voice","gtcrn"]:assert len(x)==len(y)
            st,si,db,n=score(ref,y)
            print(method,st,end=" ")
            rows.append([category,name,method,st,si,db,n])
        print(flush=True)
    with (OUT/"scores.csv").open("w",encoding="utf-8",newline="") as f:
        w=csv.writer(f);w.writerow(["set","sample","method","stoi","si_sdr_db_unaligned","rms_dbfs","frames_used"]);w.writerows(rows)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--umj",type=lambda s:Path(s).resolve(),help="path to UMJ AudioData")
    p.add_argument("--fetch",action="store_true",help="download only publicly available test data into local cache")
    p.add_argument("--deepfilter",type=lambda s:Path(s).resolve(),help="path to upstream deep-filter v0.5.6 CLI")
    p.add_argument("--compiled",action="store_true",help="reuse JVM classes after test.sh")
    run(p.parse_args())
