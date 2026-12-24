"""Exercise real AudioRecord reads with an existing speech fixture in a throwaway emulator."""
from smoke import adb, find, tap, PACKAGE, screen
from pathlib import Path
import io, subprocess, wave, sys, time, threading, os
import grpc
import numpy as np
from scipy.signal import correlate, resample_poly
import emulator_controller_pb2 as proto
import emulator_controller_pb2_grpc as api

def shell(*args):
    return adb('shell', *args).strip()

def launch():
    shell('am', 'start', '-W', '-n', PACKAGE+'/org.clearrec.Main')

def read(f):
    with wave.open(f,'rb') as w:
        assert w.getsampwidth()==2 and w.getnchannels()==1
        return w.getframerate(), np.frombuffer(w.readframes(w.getnframes()),'<i2').astype(float)

path='/data/user/0/'+PACKAGE+'/no_backup/takes'
def fetch(name):
    return subprocess.check_output(['adb', '-e', 'exec-out', 'cat', path+'/'+name],timeout=25)

def latest():
    return shell("ls",path).splitlines()[-1]
def data(f):
    return read(io.BytesIO(fetch(f)))

def mic():
    channel=grpc.insecure_channel('127.0.0.1:8554')
    grpc.channel_ready_future(channel).result(timeout=10)
    controller=api.EmulatorControllerStub(channel)
    signal=read("lab/speech.wav")[1].astype('<i2').tobytes()
    fmt=proto.AudioFormat(samplingRate=16000,format=proto.AudioFormat.AUD_FMT_S16)
    def packets():
        for i in range(25):
            for n in range(0,len(signal),640):
                yield proto.AudioPacket(format=fmt,audio=signal[n:n+640])
    return controller.injectAudio.future(packets(),timeout=220)

def verify(f):
    sr,samples=data(f)
    print('WAV',sr,len(samples)/sr,'peak',np.max(abs(samples)))
    speech=read('lab/speech.wav')[1]
    y=resample_poly(samples,16000,sr)
    for p in range(0,len(y)-32000,32000):
        t=y[p:p+32000]
        template=np.tile(speech,2)
        score=correlate(template,t,mode='valid')
        k=np.argmax(abs(score))
        score=score[k]/max(1,np.linalg.norm(t)*np.linalg.norm(template[k:k+len(t)]))
        print('sample',p/16000,'rms',round(np.std(t),1),'correlation',round(score,3))

if __name__=='__main__':
    assert shell('getprop','ro.boot.qemu')=='1' or shell('getprop','ro.kernel.qemu')=='1'
    shell('pm','grant',PACKAGE,'android.permission.RECORD_AUDIO')
    launch()
    if os.environ['INPUT']!='grpc':
        ch=grpc.insecure_channel('127.0.0.1:8554')
        api.EmulatorControllerStub(ch).setMicrophoneState(proto.MicrophoneState(realAudioEnabled=True),timeout=5)
        stream=subprocess.Popen(['bash','-c','while true; do paplay -d fixture lab/speech.wav; done'])
    else:
        stream=mic()
    time.sleep(1)
    tap("●   开始录音")
    time.sleep(4)
    if os.environ['INPUT']!='grpc':
        print(subprocess.getoutput('pactl list short sources; pactl list short source-outputs'))
    else: print('rpc',stream.done(),stream.exception() if stream.done() else 'active')
    print('take',latest())
    shell('input','keyevent','3')
    time.sleep(3)
    shell('input','keyevent','223')
    time.sleep(9)
    shell('input','keyevent','224')
    shell('input','keyevent','82')
    launch()
    tap("■   完成录音",20)
    time.sleep(2)
    if os.environ['INPUT']!='grpc':stream.terminate()
    else:stream.cancel()
    verify(latest()+'/original.wav')
