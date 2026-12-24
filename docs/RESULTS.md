# 人声增强评测记录 · 0.3 与 0.4

2026-12-25 · [全部汇总表](COMPARISON.md) · [0.2 记录](history/0.2/RESULTS.md)

0.4 保留了 0.3 的增强模型和滤波实现，重新运行五组公开样本和六组中文条件后，scores.csv 与 0.3 一致。历史转写结果沿用 0.3。现场提醒单独评估，见[收音检查](CAPTURE.md)。

## 实际能说明什么

五组公开数据各有一段相同内容的英语数字录音。Patronus 一组的原始 STOI 为 0.7339，滤波为 0.8807，AI 为 0.8819。两种增强版都让离线识别器读出从 0 到 9 的完整序列。单独的 GTCRN 也能做到，数字内容有很强的可预测性。其余四组的两种增强版依然没有恢复可用数字串。

这四组的 AI 指标更接近输入，主要因为新算法保留了更多输入信号，不能把它解释成找回了更多词。真实麦克风在前端发生严重限幅或声学遮蔽时，软件没有足够的信息保证还原。当前产品仍默认选中原声。

中文回归只有一段 35 字合成句。−10 dB 白噪声条件下，AI 的字错率由 60.0% 降至 37.1%，但新 AI 的 STOI 从 0.6325 降到 0.5812。缓变音条件新 AI 多错了一个字。0 dB 白噪声下，识别器仍将“元”写成“人”。不要只凭降噪听感、STOI 或转写判断原话。

### 换一批人声后

在第二批未参与调参的 12 段英语朗读中，宽带混合条件下的原声出现 109 次词编辑错误，旧 AI 有 127 次，新 AI 有 103 次。对应 WER 为 65.3%、76.0%、61.7%。新 AI 较旧 AI 明显少错，但相对原声只少了 6 次，仍有大量漏词和误识。低频条件下分别为 16、33、15 次，相对原声仅少一次。第一批低频的新版 AI 仍比输入多错 6 次。全部来自一个说话人，不能把差异当作一般使用的成功率。

## 方法及局限

1. **公开 UMJ 开发集**。使用 [固定提交的 AudioData](https://github.com/echo1453/Evaluation-Framework-on-UMJ/tree/038df60aca228514ff0ad321cb7c2f9600b412bd/AudioData)。按清单核验 15 个 WAV 的 Git 对象 ID。Raw 为参考，A0 为输入，A2a 为作者提供的对照。部分文件长度有差异，截到共同前缀计算，未做动态时间对齐。SI-SDR 仅用于查错。数字识别使用 SenseVoice 自动语种，无热词提示。已用这些样本选择参数。
2. **中文开发集**。同一句 Piper 合成语音，数字域加入持续音、缓变音、白噪声或限幅。中文识别使用 SenseVoice 中文模式，统一数字及标点后计算字符编辑距离。此处没有真实麦克风或超声波。
3. **扩展朗读对照**。取自 [LibriSpeech 小型验证集](https://huggingface.co/datasets/hf-internal-testing/librispeech_asr_dummy/tree/5be91486e11a2d616f4ec5db8d3fd248585ac07a)，同一英语说话人 1272。第一批取索引 0、6、…、66，用于改进低频支路开关。第二批取 1、7、…、67，在参数确定后单独测试，未参与调整。每批 12 段，每段分别测试干净输入、宽带干扰和低频干扰。宽带组将四组非 Patronus 的 A0 依次轮换，以 −10 dB 混合。低频组用 Patronus A0，以 −30 dB 混合。信号按标准差缩放，干扰不足时循环，混合后峰值归一至 0.9。A0 可能残留数字语音，且同一批干扰被重复使用。这只能检验更换目标句子的影响，无法检验新干扰源、新说话人或新手机。
4. **指标**。STOI 为短时客观可懂度，先逐句计算再取平均。WER 为词编辑距离总和除以参考词总数。SenseVoice 英语模式关闭 ITN，统一大小写并按字母数字拆词。两项指标都不代表人工盲听。桌面用同一 Java 代码、同一 GTCRN 权重和 CPU 推理。手机分两次顺序处理，测试校验了内置示例的两次输出与单次对照的字节一致性。

## 数据表

- [开发集评分](scores.csv) · [中文识别](mandarin.csv) · [英文数字识别](digits.csv)
- [第一批朗读](mix0.csv) · [第二批朗读](mix1.csv) · [新旧对照](COMPARISON.md)

## 复现

先运行[开发与回归](BUILD.md)里的 Java 和 Python 准备步骤。对照用的旧版 Engine 与 Wav 保存在 lab/baseline，仅供桌面复测。另需 ffmpeg、[SenseVoice int8 模型](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.tar.bz2) 中的 model.int8.onnx 与 tokens.txt，放入 .cache/asr。下列命令会下载公开测试数据，请先了解上游使用条款。所有外部录音和识别模型只用于评估，不放进 APK 或源码包。

```bash
export OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
python -m pip install sherpa-onnx==1.12.35 pyarrow
python lab/bench.py --compiled --fetch
python lab/cer.py .cache/asr
python lab/digits.py .cache/asr .cache/UMJ
curl -fL https://huggingface.co/datasets/hf-internal-testing/librispeech_asr_dummy/resolve/5be91486e11a2d616f4ec5db8d3fd248585ac07a/clean/validation-00000-of-00001.parquet -o .cache/test.parquet
for fold in 0 1
do
  python lab/holdout.py --dataset .cache/test.parquet --umj .cache/UMJ --asr .cache/asr --previous lab/baseline --fold "$fold"
done
```

开发集结果在 build/bench，扩展测试在 build/holdout/0 和 build/holdout/1。运行 `python lab/summary.py` 可从本次签入的 docs 数据表生成汇总。不同处理器和依赖版本可能造成小幅浮点或转写差异。
