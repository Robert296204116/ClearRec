# ClearRec 0.2.0 alpha · 离线对照结果

2026-12-20 · 使用与应用相同的 Engine.java 和 GTCRN 权重，在 Linux x86-64、JDK 17、ONNX Runtime 1.22.0 的 CPU 上计算。处理时间不代表手机速度。

## 结论

在五段公开受干扰录音中，滤波对低频占优的一段有效，其余四段未显示恢复效果。单独使用通用模型也能在前一段读出全部数字。目前没有证据表明 ClearRec 能稳定还原商用屏蔽盒内录音，或稳定优于通用降噪。不能把程序运行成功视作抗干扰验证成功。

### 公开 UMJ 样本，STOI 越高越好

| 数据目录 | 受干扰 | ClearRec 滤波 | ClearRec AI | GTCRN 单独使用 | 作者提供 A2a | DeepFilterNet CLI |
|---|---:|---:|---:|---:|---:|---:|
| Backdoor | .492 | .448 | .399 | .409 | .493 | .468 |
| MicShield | .463 | .414 | .347 | .363 | .458 | .434 |
| Patronus | .734 | **.881** | .856 | .646 | .741 | .695 |
| SelectiveJammer | .408 | .366 | .359 | .382 | .422 | .308 |
| WearableJammer | .480 | .440 | .406 | .417 | .482 | .477 |

来源为 [UMJ 公开评估仓库](https://github.com/echo1453/Evaluation-Framework-on-UMJ/tree/038df60aca228514ff0ad321cb7c2f9600b412bd/AudioData)。15 个 WAV 的 Git 对象 ID 与指定提交一致。每组仅有 1 条约 6 秒的测试语音，内容相同，均为英文数字 0 到 9。按项目说明以 Raw 为参考、A0 为输入、A2a 为其提供的陷波结果。没有使用参考答案做推理，也没有对原作者的采集条件进行独立核验。

每组原始及受干扰文件的长度可能有几百个采样点差异。采用共同前缀计算，未做动态时间对齐。录音级别、设备时钟和不同延迟会影响结果。CSV 中的 SI-SDR 未对齐，只供查错。STOI 是客观可懂度代理指标，不等于正确识别字数或录音保真度。

### 独立离线识别复核

用 SenseVoice int8 自动语种模式处理五组数字串，无热词或已知文本提示。Patronus 输入的输出中有漏词及错词，滤波版识别出 0–9，AI 版漏掉开头 0。GTCRN 单独处理和 DeepFilterNet CLI 也识别出完整序列。另四组的两种应用增强版本都未得到可用数字转写。完整对照见 [digits.csv](digits.csv)。数字顺序高度可预测，不能据此判断逐字忠实度。

### 同一句中文合成语音的回归测试

测试文本为“今天是星期五。请确认，补贴是一千六百元，不是六百元。请在下午三点前，发送书面通知。”使用 Piper 合成，数字域叠加扰动。这里没有超声波或物理麦克风。每种条件只有一句，不能代表一般中文对话。

| 条件 | 输入 STOI | 滤波 STOI | AI STOI | 输入 CER | 滤波 CER | AI CER |
|---|---:|---:|---:|---:|---:|---:|
| 无附加干扰 | 1.000 | .996 | .996 | 2.9% | 2.9% | 2.9% |
| 固定音与嘶声 | .874 | .909 | .925 | 2.9% | 2.9% | 2.9% |
| 缓变音与底噪 | .929 | .943 | .947 | 0% | 2.9% | 0% |
| 白噪声 0 dB | .727 | .744 | .787 | 14.3% | 14.3% | 22.9% |
| 白噪声 −10 dB | .570 | .575 | .633 | 42.9% | 48.6% | 60.0% |
| 削波 | .831 | .834 | .788 | 2.9% | 2.9% | 8.6% |

CER 用字级编辑距离除以 35 个参考字，越低越好。归一化忽略标点、空格，并统一本句的阿拉伯数字表示。0 dB 白噪声条件中 AI 版的转写把“元”写成“人”，即使 STOI 提高，仍有关键字错误。不能仅凭识别结果判断实际发音。详见 [mandarin.csv](mandarin.csv)、[scores.csv](scores.csv)。

## 复现步骤

先执行根目录 README 的环境准备和 Java 回归。可选基准使用 [DeepFilterNet v0.5.6](https://github.com/Rikorose/DeepFilterNet/releases/tag/v0.5.6) Linux x86-64 musl 二进制，SHA-256 为 70775e251eee44c0f2451a1e833326cf8bcbbe304d3e7cd12851e6fce72ef7da。以 48 kHz 和统一 0.55 倍输入增益调用 -D，带延迟补偿。SenseVoice 仅作桌面评测，使用 [sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.tar.bz2) 中的 model.int8.onnx 和 tokens.txt。

```bash
export OPENBLAS_NUM_THREADS=1
python lab/bench.py --fetch --deepfilter /path/to/deep-filter
python -m pip install sherpa-onnx==1.12.35
python lab/cer.py /path/to/sensevoice-directory
python lab/digits.py /path/to/sensevoice-directory .cache/UMJ
```

结果在 build/bench。仅运行基础对照可以省略 DeepFilterNet 和 SenseVoice，App 同样不依赖这些额外文件。暂未完成 FullSubNet+、多麦克风对照、人工盲听或独立实体屏蔽盒实测。
