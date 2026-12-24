"""Recheck the five digit utterances locally, without hints or forced decoding."""
import csv, sys
from pathlib import Path
import sherpa_onnx
from bench import OUT, verify, read
models=Path(sys.argv[1]); source=Path(sys.argv[2])
rec=sherpa_onnx.OfflineRecognizer.from_sense_voice(model=str(models/'model.int8.onnx'),
    tokens=str(models/'tokens.txt'),language='auto',num_threads=2,use_itn=False,debug=False)
with (OUT/'digits.csv').open('w',newline='',encoding='utf-8') as f:
    out=csv.writer(f);out.writerow(['case','version','hypothesis'])
    for label in verify(source,False):
        for tag in ('Raw','A0','standard','strong','gtcrn','df'):
            d=source/label if tag in ('Raw','A0') else OUT/'renders'/label
            file=(d/'df'/'df.wav') if tag=='df' else d/(tag+'.wav')
            if not file.exists():continue
            stream=rec.create_stream()
            stream.accept_waveform(16000,read(file).astype('float32'))
            rec.decode_stream(stream)
            out.writerow([label,tag,stream.result.text])
