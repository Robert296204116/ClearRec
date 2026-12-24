"""Optional, local-only Mandarin regression check with external SenseVoice int8 assets."""
from pathlib import Path
import sys,csv,re
import sherpa_onnx
from bench import read,OUT

reference="今天是星期五请确认补贴是一千六百元不是六百元请在下午三点前发送书面通知"

def errors(a,b):
    x=list(range(len(a)+1))
    for j,y in enumerate(b):
        p=[j+1]
        for i,c in enumerate(a):
            p.append(min(x[i+1]+1,p[-1]+1,x[i]+int(c!=y)))
        x=p
    return x[-1]

def normalize(t):
    t=re.sub(r'<\|.*?\|>','',t)
    t=re.sub(r'[^\u4e00-\u9fff0-9a-zA-Z]','',t)
    return t.replace('1600','一千六百').replace('600','六百').replace('3','三').replace('5','五')

if __name__=='__main__':
    model=Path(sys.argv[1])
    recognizer=sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(model/'model.int8.onnx'),tokens=str(model/'tokens.txt'),
        num_threads=2,language='zh',use_itn=False,debug=False)
    with (OUT/'mandarin.csv').open('w',encoding='utf-8',newline='') as f:
        out=csv.writer(f)
        out.writerow(['sample','method','cer','normalized_transcript'])
        for d in sorted((OUT/'sim').iterdir()):
            for name,a in [('input',d/'A0.wav'),('filter',OUT/'renders'/d.name/'standard.wav'),
                           ('voice',OUT/'renders'/d.name/'strong.wav'),('gtcrn',OUT/'renders'/d.name/'gtcrn.wav'),
                           ('df',OUT/'renders'/d.name/'df'/'df.wav')]:
                if not a.exists():continue
                st=recognizer.create_stream()
                st.accept_waveform(16000,read(a).astype('float32'))
                recognizer.decode_stream(st)
                hyp=normalize(st.result.text)
                row=[d.name,name,round(errors(reference,hyp)/len(reference),4),hyp]
                print(*row,flush=True)
                out.writerow(row)
