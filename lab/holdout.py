"""Separate source clips, digitally mixed with the five dev recordings. Nothing is uploaded."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import re
import subprocess
from collections import defaultdict
import numpy as np
import pyarrow.parquet as pq
import sherpa_onnx
from bench import ROOT, ASSETS, read, save, score, verify
from cer import errors

OUT = ROOT / "build" / "holdout"
SHA = "4e69a06fa5edc90921e5e7e39a7084881f8b3ed9c805c574f4f39c6fde27c603"


def load_cases(dataset, umj, fold):
    if hashlib.sha256(dataset.read_bytes()).hexdigest() != SHA:
        raise ValueError("Unexpected validation corpus")
    verify(umj, False)
    table = pq.read_table(dataset)
    labels = ["Backdoor", "MicShield", "SelectiveJammer", "WearableJammer"]
    cases = []
    for ix in range(fold, 72, 6):
        clip = table["id"][ix].as_py()
        payload = table["audio"][ix].as_py()["bytes"]
        samples = subprocess.check_output(
            ["ffmpeg", "-loglevel", "error", "-i", "pipe:0", "-ac", "1", "-ar", "16000",
             "-f", "s16le", "pipe:1"], input=payload)
        clean = np.frombuffer(samples, dtype="<i2").astype(float) / 32768
        clean /= np.std(clean)
        for group, label, ratio in [("clean", "none", None), ("broad", labels[(ix//6)%4], -10),
                                    ("rumble", "Patronus", -30)]:
            audio = clean.copy()
            if ratio is not None:
                other = read(umj / label / "A0.wav")
                audio += np.resize(other / np.std(other), len(clean)) * 10**(-ratio/20)
            dst = OUT / group / clip
            dst.mkdir(parents=True, exist_ok=True)
            save(dst / "input.wav", audio * (.90 / max(abs(audio))))
            cases.append((dst, group, label, clip, clean, table["text"][ix].as_py()))
    return cases


def render(project, key, listing):
    cache = ROOT / ".cache/ort.jar"
    work = OUT / ("java-" + key)
    work.mkdir(parents=True, exist_ok=True)
    files = project / "app/src/main/java/org/clearrec"
    code = [files / f for f in ["Wav.java", "Engine.java", "Condition.java", "Stereo.java"] if (files/f).exists()]
    subprocess.run(["javac", "--release", "11", "-cp", cache, "-d", work,
                    *code, ROOT/"lab/Batch.java"], check=True)
    subprocess.run(["java", "-cp", f"{work}:{cache}", "org.clearrec.Batch",
                    ASSETS/"gtcrn.onnx", listing, key], check=True)


def words(s):
    return re.findall("[A-Z0-9]+", re.sub(r"<\|.*?\|>", "", s).upper().replace("'", ""))


def run():
    global OUT
    p = argparse.ArgumentParser()
    p.add_argument("--fold", choices=(0,1), type=int, default=0)
    for option in ("dataset", "umj", "asr"):
        p.add_argument("--"+option, required=True, type=Path)
    p.add_argument("--previous", type=Path)
    a = p.parse_args()
    OUT=OUT/str(a.fold)
    cases = load_cases(a.dataset, a.umj, a.fold)
    listing = OUT / "cases.txt"
    listing.write_text("".join(str(c[0]/"input.wav")+"\n" for c in cases))
    projects = {"v3": ROOT}
    if a.previous:
        projects["v2"] = a.previous
    for key, project in projects.items():
        render(project, key, listing)
    rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(a.asr/"model.int8.onnx"), tokens=str(a.asr/"tokens.txt"),
        language="en", use_itn=False, num_threads=2, debug=False)
    totals = defaultdict(lambda: np.zeros(4))
    with (OUT/"holdout.csv").open("w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["case", "noise_source", "clip_id", "method", "stoi", "word_edits", "ref_words"])
        for dst, group, noise, clip, clean, text in cases:
            methods = {"input": dst/"input.wav"}
            for key in projects:
                for variant in ("standard", "strong"):
                    methods[key+"_"+variant] = dst/key/(variant+".wav")
            for name, file in methods.items():
                data = read(file)
                assert len(data) == len(clean)
                st = score(clean, data)[0]
                stream = rec.create_stream()
                stream.accept_waveform(16000, data.astype(np.float32))
                rec.decode_stream(stream)
                ref = words(text)
                dist = errors(ref, words(stream.result.text))
                w.writerow([group, noise, clip, name, st, dist, len(ref)])
                totals[group, name] += [1, st, dist, len(ref)]
            f.flush()
    for k, (n, st, edits, length) in sorted(totals.items()):
        print(*k, "STOI", round(st/n, 4), "WER", round(edits/length, 4), int(edits), int(length))


if __name__ == "__main__":
    run()
