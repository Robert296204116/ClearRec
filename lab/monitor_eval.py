"""Run the recorder's monitor on the public pairs and optional saved speech mixtures."""

from pathlib import Path
import csv
import io
import subprocess
import argparse
from bench import ROOT, verify


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--umj", type=Path, default=ROOT / ".cache/UMJ")
    parser.add_argument("--mixtures", action="store_true")
    args = parser.parse_args()
    pairs = verify(args.umj, False)
    sources = [args.umj / name / w for w in ["Raw.wav", "A0.wav"] for name in pairs]
    sources.extend([ROOT / "lab/speech.wav", ROOT / "app/src/main/assets/demo.wav"])
    if args.mixtures:
        for fold in [0, 1]:
            for kind in ("clean", "broad", "rumble"):
                entries = sorted((ROOT / f"build/holdout/{fold}/{kind}").glob("*/input.wav"))
                if len(entries) != 12:
                    raise ValueError("Run both folds of holdout.py first")
                sources.extend(entries)
    raw = subprocess.check_output(
        [
            "java",
            "-cp",
            "build/lab:.cache/ort.jar",
            "org.clearrec.FieldCheck",
            *(p.resolve() for p in sources),
        ],
        cwd=ROOT,
        text=True,
    )
    rows = list(csv.reader(io.StringIO(raw)))
    if len(rows) != 1 + 3 * len(sources):
        raise AssertionError("missing results")
    for i, path in enumerate(sources):
        if path.name == "input.wav":
            for row in rows[1 + 3 * i : 4 + 3 * i]:
                row[0] = "/".join(path.parts[-4:])
    output = ROOT / "build/monitor.csv"
    with output.open("w", newline="") as f:
        csv.writer(f, lineterminator="\n").writerows(rows)
    print(output)


if __name__ == "__main__":
    main()
