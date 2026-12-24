"""Recreate synthetic in-band interference. No ultrasound output."""
from pathlib import Path
import numpy as np
from scipy.io import wavfile
HERE = Path(__file__).resolve().parent
def make():
    sr, speech = wavfile.read(HERE / 'speech.wav')
    x = speech / 32768.
    t = np.arange(x.size) / sr
    y = .59*x + .148*np.sin(2*np.pi*1820*t) + .034*np.random.default_rng(2026).normal(size=len(t))
    return np.round(np.clip(y, -.999, .999)*32767).astype('<i2')
if __name__ == '__main__':
    wavfile.write(HERE.parent / 'app/src/main/assets/demo.wav', 16000, make())
