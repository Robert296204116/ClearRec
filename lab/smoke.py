"""UI check for a fresh, dedicated emulator. Only the bundled demo is used."""

import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "org.clearrec.offline"


def adb(*args):
    return subprocess.check_output(["adb", "-e", *args], text=True, timeout=30)


def screen():
    adb("shell", "rm", "-f", "/sdcard/clearrec-test.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/clearrec-test.xml")
    return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/clearrec-test.xml")).iter("node"))


def find(label, seconds=65):
    deadline = time.monotonic() + seconds
    seen = []
    while time.monotonic() < deadline:
        try:
            seen = [node for node in screen() if node.get("package") == PACKAGE]
        except (ET.ParseError, subprocess.CalledProcessError):
            time.sleep(1)
            continue
        for node in seen:
            if node.get("text") == label and node.get("enabled") == "true":
                print("Found", label, flush=True)
                return node
        if label == "试听" and any(n.get("text") == "●   开始录音" for n in seen):
            adb("shell", "input", "swipe", "360", "1160", "360", "560", "350")
        time.sleep(1)
    raise RuntimeError(f"Missing {label}. Visible labels: {[n.get('text') for n in seen]}")


def tap(label, seconds=65):
    node = find(label, seconds)
    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((x + right) // 2), str((y + bottom) // 2))


if __name__ == "__main__":
    if (
        adb("shell", "getprop", "ro.kernel.qemu").strip() != "1"
        and adb("shell", "getprop", "ro.boot.qemu").strip() != "1"
    ):
        raise RuntimeError("Run on an Android emulator")
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/org.clearrec.Main")
    tap("试听示例")
    tap("生成对比")
    tap("试听", 160)
    find("原声")
    tap("滤波")
    tap("AI 人声")
    tap("播放")
    time.sleep(1)
    pkg = adb("shell", "dumpsys", "package", PACKAGE)
    assert "android.permission.RECORD_AUDIO: granted=false" in pkg
    pid = adb("shell", "pidof", PACKAGE).strip()
    assert pid
    audio = adb("shell", "dumpsys", "audio")
    assert any(
        "/" + pid in row and "state:started" in row.replace("state: ", "state:")
        for row in audio.splitlines()
    ), "AI playback did not start"
    print("PASS  emulator | bundled demo | three versions | AI playback | no microphone grant")
