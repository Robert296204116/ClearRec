"""Check the release payload and permissions on a development machine with SDK 35."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
apk = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/ClearRec-0.3.0-alpha.apk"
required = {
    "RECORD_AUDIO", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE",
    "FOREGROUND_SERVICE_MEDIA_PROCESSING", "FOREGROUND_SERVICE_DATA_SYNC",
    "WAKE_LOCK", "VIBRATE", "POST_NOTIFICATIONS",
}
subprocess.run([TOOLS / "apksigner", "verify", "--print-certs", apk], check=True)
permissions = subprocess.check_output(
    [TOOLS / "aapt", "dump", "permissions", apk], text=True
)
if "package: org.clearrec.offline" not in permissions:
    raise ValueError("Wrong package for the side-by-side test build")
names = set(re.findall(r"uses-permission[^:]*: name='([^']+)'", permissions))
if names != {"android.permission." + name for name in required}:
    raise ValueError(f"Check permission changes: {names}")
with ZipFile(apk) as archive:
    payload = archive.namelist()
    if len(set(payload)) != len(payload) or archive.testzip():
        raise ValueError("Duplicate entries or invalid ZIP CRC")
    for entry in payload:
        if entry.endswith((".pass", ".jks", ".keystore", ".pem", ".p12", ".key")):
            raise ValueError("Unexpected signing material")
    for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
        for lib in ("onnxruntime", "onnxruntime4j_jni"):
            if f"lib/{abi}/lib{lib}.so" not in payload:
                raise ValueError(f"Missing {lib} for {abi}")
    assets = ROOT / "app/src/main/assets"
    entries = {f.relative_to(assets.parent).as_posix(): f for f in assets.rglob("*") if f.is_file()}
    if set(entries) != {entry for entry in payload if entry.startswith("assets/")}:
        raise ValueError("APK and source assets differ")
    for entry, path in entries.items():
        if archive.read(entry) != path.read_bytes():
            raise ValueError(f"Data mismatch for {entry}")
print("PASS  signature | permissions | assets and credits | 4 ABIs | ZIP integrity")
print(hashlib.sha256(apk.read_bytes()).hexdigest(), apk.name)
