"""Build an auditable comparison from CSVs. No threshold fitting or audio generation."""
from pathlib import Path
import csv
from statistics import fmean

DOC = Path(__file__).resolve().parents[1] / "docs"
OLD = DOC / "history/0.2"


def rows(path):
    with path.open(encoding="utf8", newline="") as f:
        return list(csv.DictReader(f))


def table(headers, values):
    print("| " + " | ".join(headers) + " |")
    print("|---" + "|---:" * (len(headers) - 1) + "|")
    for row in values:
        print("| " + " | ".join(map(str, row)) + " |")
    print()


def dev():
    def load(folder, filename, field):
        return {(r["sample"], r["method"]): float(r[field]) for r in rows(folder / filename)}
    early = load(OLD, "scores.csv", "stoi")
    latest = load(DOC, "scores.csv", "stoi")
    changes = []
    for name in ("Backdoor", "MicShield", "Patronus", "SelectiveJammer", "WearableJammer"):
        assert early[name, "input"] == latest[name, "input"]
        changes.append([name, *[f"{d[name,m]:.4f}" for d,m in [
            (latest,"input"), (early,"filter"), (latest,"filter"), (early,"voice"), (latest,"voice")
        ]]])
    print("### 开发样本的 STOI\n")
    table(["样本", "输入", "旧滤波", "新滤波", "旧 AI", "新 AI"], changes)
    early = load(OLD, "mandarin.csv", "cer")
    latest = load(DOC, "mandarin.csv", "cer")
    print("### 中文转写字错率\n")
    table(["条件", "输入", "旧滤波", "新滤波", "旧 AI", "新 AI"],
          [[name,*[f"{d[name,m]:.1%}" for d,m in [
              (latest,"input"),(early,"filter"),(latest,"filter"),(early,"voice"),(latest,"voice")
          ]]] for name in ("clean","tone_hiss","slow_tone","white_0dB","white_m10dB","clip")])


def test(index):
    data = rows(DOC / f"mix{index}.csv")
    assert len(data) == len({(r["case"], r["clip_id"], r["method"]) for r in data}) == 180
    print(["### 第一批朗读，已用于改进低频触发条件", "### 第二批朗读，未参与调整"][index] + "\n")
    output = []
    for group, cn in (("clean","干净"),("broad","宽带"),("rumble","低频")):
        rates, scores, reference = [], [], None
        for method in ("input","v2_standard","v3_standard","v2_strong","v3_strong"):
            subset = [r for r in data if r["case"] == group and r["method"] == method]
            by_id = {r["clip_id"]: int(r["ref_words"]) for r in subset}
            if reference is None:
                reference = by_id
            assert by_id == reference and len(reference) == 12
            words = sum(reference.values())
            rates.append(f"{sum(int(r['word_edits']) for r in subset)/words:.1%}")
            scores.append(f"{fmean(float(r['stoi']) for r in subset):.4f}")
        output.append([f"{cn} WER（{words} 词）",*rates])
        output.append([f"{cn} STOI", *scores])
    table(["条件", "输入", "旧滤波", "新滤波", "旧 AI", "新 AI"], output)
    return {r["clip_id"] for r in data}


if __name__ == "__main__":
    print("# 0.2 与 0.3 的同输入对照\n")
    print("STOI 越高越好，字错率和词错率 WER 越低越好。每批朗读仅一名说话者。详见 [方法与局限](RESULTS.md)。\n")
    dev()
    fold0 = test(0)
    fold1 = test(1)
    assert fold0.isdisjoint(fold1)
