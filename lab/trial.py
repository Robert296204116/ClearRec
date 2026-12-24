"""Android 15 workflow tests. Only run on a clean, disposable CI emulator."""

from smoke import adb, find, tap, PACKAGE, screen
import io
import json
import os
from pathlib import Path
import re
import subprocess
import time
import wave

import numpy as np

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


def point(node):
    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", str((x + right) // 2), str((y + bottom) // 2))


def outside(pattern, attempts=3, package=None):
    for i in range(attempts):
        nodes = screen()
        for node in nodes:
            if package and node.get("package") != package:
                continue
            if re.fullmatch(pattern, node.get("text") or "", re.IGNORECASE):
                print("Found", node.get("text"))
                point(node)
                return
        if i == 0 and package == "com.android.systemui":
            shell("input", "swipe", "360", "210", "360", "670", "450")
        time.sleep(0.6)
    raise AssertionError([node.get("text") for node in nodes if node.get("text")])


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


def notification_controls():
    shell("cmd", "statusbar", "expand-notifications")
    time.sleep(1)
    for i in range(5):
        rows = snapshot()
        positions = {txt: (x, y) for pkg, txt, desc, x, y in rows if pkg == "com.android.systemui"}
        if "标记重点" in positions and "完成录音" in positions:
            picture("notification")
            for text in ["标记重点", "完成录音"]:
                x, y = positions[text]
                shell("input", "tap", str(x), str(y))
                time.sleep(1.1)
            shell("cmd", "statusbar", "collapse")
            time.sleep(0.6)
            return
        for pkg, txt, desc, x, y in rows:
            if pkg == "com.android.systemui" and "expand" in desc.lower() and y > 220:
                shell("input", "tap", str(x), str(y))
                break
        else:
            shell("cmd", "statusbar", "expand-notifications")
        time.sleep(1)
    raise AssertionError(rows[-15:])


def record():
    launch()
    find("●   开始录音", 20)
    picture("home")
    tap("●   开始录音")
    time.sleep(2)
    d = latest()
    tap("标记重点", 15)
    time.sleep(1)
    picture("live")
    shell("am", "start", "-W", "-a", "android.settings.SETTINGS")
    time.sleep(1)
    assert "com.android.settings" in shell("dumpsys", "window", "windows")
    a = length(d)
    time.sleep(6)
    b = length(d)
    shell("input", "keyevent", "223")
    time.sleep(2)
    assert "mWakefulness=Asleep" in shell("dumpsys", "power")
    c = length(d)
    time.sleep(int(os.getenv("SLEEP_SECONDS", "32")))
    e = length(d)
    assert "mWakefulness=Asleep" in shell("dumpsys", "power")
    print("WAV checkpoints", a, b, c, e)
    shell("input", "keyevent", "224")
    shell("input", "keyevent", "82")
    time.sleep(1)
    notification_controls()
    launch()
    find("●   开始录音", 20)
    raw = fetch(d + "/original.wav")
    rate, x = read(io.BytesIO(raw))
    print("WAV duration", len(x) / rate, "rate", rate, "peak", np.max(np.abs(x)))
    assert len(raw) == 44 + 2 * len(x) and len(raw) >= e
    assert b - a >= 4 * rate * 2 and e - c >= (int(os.getenv("SLEEP_SECONDS", "32")) - 3) * rate * 2
    for stage, start, end in [("settings", a, b), ("screen off", c, e)]:
        signal = x[(start - 44) // 2 : (end - 44) // 2]
        print(
            "Stage", stage, "seconds", round(len(signal) / rate, 2), "rms", round(np.std(signal), 2)
        )
        assert np.std(signal) < 10 and ",2" in fetch(d + "/events.csv").decode()
    events = fetch(d + "/events.csv").decode().splitlines()
    print("Timeline", events[:12])
    assert sum(s.endswith(",0") for s in events) == 2
    print(
        "PASS  silent input in background and screen off | mark from app and notification | stop from notification"
    )
    tap("试听", 20)
    time.sleep(0.65)
    picture("player")
    play_button = find("播放", 14)
    tap("定位回听")
    time.sleep(0.4)
    picture("timeline")
    outside(".*重点", package=PACKAGE)
    time.sleep(0.45)
    pid = shell("pidof", PACKAGE)
    assert pid and any(
        "/" + pid in row and "state:started" in row.replace("state: ", "state:")
        for row in shell("dumpsys", "audio").splitlines()
    )

    point(play_button)  # Pause at the same button before opening the system file picker.
    time.sleep(0.4)
    tap("导出原声  ·  WAV")
    outside("Save|保存|SAVE")
    time.sleep(2)
    files = shell("find", "/sdcard/Download", "-name", "ClearRec_*original.wav").splitlines()
    assert files, "Missing exported WAV"
    result = subprocess.check_output(["adb", "-e", "exec-out", "cat", files[-1]])
    assert raw == result
    print("PASS  timestamp playback | byte-identical WAV via system picker")
    tap("生成增强版")
    find("●   开始录音", 160)
    assert fetch(d + "/original.wav") == raw
    for file in ["standard.wav", "strong.wav"]:
        f, s = read(io.BytesIO(fetch(d + "/" + file)))
        assert f == 16000 and abs(len(s) / f - len(x) / rate) < 0.1
    print("PASS  offline enhancement | original unchanged | both enhanced durations")


def recovery():
    launch()
    tap("●   开始录音")
    time.sleep(3)
    d = latest()
    tap("标记重点", 12)
    time.sleep(2)
    before = length(d)
    shell("am", "force-stop", PACKAGE)
    pending = fetch(d + "/capture.part")
    assert len(pending) >= before
    launch()
    find("录音曾中断 · 请核对结尾", 18)
    raw = fetch(d + "/original.wav")
    rate, x = read(io.BytesIO(raw))
    assert len(x) * 2 == len(raw) - 44 and raw[44:] == pending[44:]
    assert ",0" in fetch(d + "/events.csv").decode()
    print("PASS  force-stop | restart | preserved PCM and marker | seconds", len(x) / rate)


def trial():
    launch()
    tap("试录 5 秒")
    find("播放", 20)
    d = latest()
    rate, x = read(io.BytesIO(fetch(d + "/original.wav")))
    print("Trial amplitude", int(np.max(np.abs(x))), round(np.std(x), 3))
    assert len(x) == rate * 5
    events = fetch(d + "/events.csv").decode()
    print("Silent test events", events[:110])
    assert ",2" in events or ",1" in events
    tap("定位回听")
    outside(".*(接近无声|系统静音)", package=PACKAGE)
    shell("input", "keyevent", "4")
    print("PASS  trial exactly 5 seconds | silent-input warning | seek")


if __name__ == "__main__":
    assert shell("getprop", "ro.boot.qemu") == "1" or shell("getprop", "ro.kernel.qemu") == "1"
    assert shell("id", "-u") == "0"
    shell("pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    if int(shell("getprop", "ro.build.version.sdk")) >= 33:
        shell("pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    record()
    recovery()
    trial()
