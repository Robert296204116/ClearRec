"""Test reference speech from an isolated virtual sound source. Only run on a clean, disposable CI emulator."""

from smoke import adb, PACKAGE
import io
import json
from pathlib import Path
import re
import subprocess
import time
import wave

import numpy as np
from scipy.signal import correlate, resample_poly

BASE = "/data/user/0/" + PACKAGE + "/no_backup/takes"


def shell(*args):
    return adb("shell", *args).strip()


def launch():
    shell("am", "start", "-W", "-n", PACKAGE + "/org.clearrec.Main")


def read(f):
    with wave.open(f, "rb") as w:
        assert w.getsampwidth() == 2 and w.getnchannels() == 1
        return w.getframerate(), np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(float)


def fetch(name):
    return subprocess.check_output(["adb", "-e", "exec-out", "cat", BASE + "/" + name], timeout=25)


def latest():
    s = shell("ls", BASE).splitlines()[-1]
    assert re.fullmatch(r"[0-9]{8}-[0-9]{6}-[0-9]{3}", s)
    return s


def length(d):
    return int(shell("stat", "-c", "%s", BASE + "/" + d + "/capture.part"))


def match(audio):
    # Best normalized match against the supplied Mandarin utterance, including a wrap boundary.
    speech = read("lab/speech.wav")[1]
    template = np.tile(speech, 2)
    scores = []
    for p in range(0, len(audio) - 6400, 6400):
        t = audio[p : p + 6400]
        result = correlate(template, t, mode="valid")
        k = np.argmax(abs(result))
        score = result[k] / max(1, np.linalg.norm(t) * np.linalg.norm(template[k : k + len(t)]))
        scores.append(round(float(abs(score)), 3))
    return scores


def picture(name):
    directory = Path("build/screens")
    directory.mkdir(parents=True, exist_ok=True)
    (directory / (name + ".png")).write_bytes(
        subprocess.check_output(["adb", "-e", "exec-out", "screencap", "-p"])
    )


def snapshot():
    msg = shell("am", "instrument", "-w", "-r", "org.clearrec.uitest/.Screen")
    for line in msg.splitlines():
        if "RESULT: nodes=" in line:
            return json.loads(line.split("RESULT: nodes=", 1)[1])
    raise AssertionError(msg[:300])


def touch(label):
    for i in range(8):
        nodes = snapshot()
        for pkg, txt, _, x, y in nodes:
            if (
                pkg == "android"
                and txt == "Close app"
                and any("Launcher isn" in str(v) for v in nodes)
            ):
                shell("input", "tap", str(x), str(y))
                time.sleep(1)
                launch()
                break
            if pkg == PACKAGE and label in txt:
                shell("input", "tap", str(x), str(y))
                return
        time.sleep(1)
    picture("failed")
    raise AssertionError(nodes[:10])


if __name__ == "__main__":
    assert shell("getprop", "ro.boot.qemu") == "1" or shell("getprop", "ro.kernel.qemu") == "1"
    assert shell("id", "-u") == "0"
    assert (
        subprocess.check_output(["pactl", "get-default-source"], text=True).strip()
        == "fixture.monitor"
    )
    shell("pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    with wave.open("lab/speech.wav", "rb") as src, wave.open("build/loop.wav", "wb") as dst:
        dst.setparams(src.getparams())
        dst.writeframes(src.readframes(src.getnframes()) * 32)
    stream = subprocess.Popen(["paplay", "--device=fixture", "build/loop.wav"])
    time.sleep(2)
    launch()
    time.sleep(1)
    touch("开始录音")
    time.sleep(5)
    picture("live")
    d = latest()
    a = length(d)
    shell("input", "keyevent", "3")
    time.sleep(6)
    b = length(d)
    shell("input", "keyevent", "223")
    time.sleep(2)
    assert "mWakefulness=Asleep" in shell("dumpsys", "power")
    c = length(d)
    time.sleep(35)
    e = length(d)
    assert "mWakefulness=Asleep" in shell("dumpsys", "power")
    shell("input", "keyevent", "224")
    shell("input", "keyevent", "82")
    launch()
    time.sleep(2)
    picture("end")
    touch("完成录音")
    time.sleep(2)
    raw = fetch(d + "/original.wav")
    rate, x = read(io.BytesIO(raw))
    stream.terminate()
    print(
        "Audio",
        rate,
        len(x) / rate,
        "per second rms",
        [int(np.std(x[p : p + rate])) for p in range(0, len(x), rate)],
    )
    print(
        "Audio HAL",
        "\n".join(
            x
            for x in shell("logcat", "-t", "1800", "-d").splitlines()
            if "pcm_read" in x or "underrun" in x or "audio_hw" in x
        )[-1200:],
    )
    confirmed = []
    for label, start, end in [("foreground", 44, a), ("home screen", a, b), ("display off", c, e)]:
        y = resample_poly(x[(start - 44) // 2 : (end - 44) // 2], 16000, rate)
        scores = match(y)
        print("Match", label, round(len(y) / 16000, 1), max(scores), np.median(scores), scores[:12])
        confirmed.append(max(scores) > 0.5 and np.median(scores) > 0.12)
    assert (e - c) / (rate * 2) > 32, "missing samples while display was off"
    assert all(confirmed), "Could not verify speech in all intervals"
    print("PASS  Mandarin reference identified in foreground, background and display off")
