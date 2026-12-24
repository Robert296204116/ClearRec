# 来源及授权

ClearRec 自编源码采用 Apache License 2.0，全文见 LICENSE。项目中没有复制其他 App 的界面或业务源码。

| 内容 | 来源与范围 |
|---|---|
| GTCRN | [Xiaobin-Rong/gtcrn](https://github.com/Xiaobin-Rong/gtcrn)，MIT，© 2024 Rong Xiaobin。使用上游 [gtcrn_simple.onnx](https://github.com/Xiaobin-Rong/gtcrn/blob/main/stream/onnx_models/gtcrn_simple.onnx) 原始权重，SHA-256 为 b4718df6228e7bdf1a8a435cf98f838636eb2fd331acabf86ba87c5192ebcb87。参考其流式推理的张量与缓存接口，另行实现 Java 频谱处理。|
| ONNX Runtime | [Microsoft v1.22.0](https://github.com/microsoft/onnxruntime/tree/v1.22.0)，MIT。构建过程取用 Maven Central 的 Android AAR 和桌面 JAR。源码与 APK 均含原许可及上游第三方声明，详见 app/src/main/assets/notices。|
| 验证方法 | [Evaluation-Framework-on-UMJ](https://github.com/echo1453/Evaluation-Framework-on-UMJ) 的文件约定及固定提交。只分发取数清单、作者链接及自算指标，不打包外部录音或其增强版。相关许可请直接向原作者确认。|
| 设计参考 | [DeepDenoiser](https://github.com/sayampy/deepdenoiser) 的端侧与文件处理设计、[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 的模型元信息。未将这些仓库的应用源码并入本项目。|
| 中文示例 | 自拟测试句，由 [Piper huayan medium](https://huggingface.co/rhasspy/piper-voices/tree/main/zh/zh_CN/huayan/medium) 离线合成后以 16 kHz 保存。示例仅为测试音频，不是真实对话。lab/demo.py 生成带噪版。未打包合成器或合成模型。|
| 桌面评测 | 可选运行 [DeepFilterNet CLI](https://github.com/Rikorose/DeepFilterNet/releases/tag/v0.5.6) 和 [sherpa-onnx SenseVoice](https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models)。二者均未打包进 APK。STOI 使用 [pystoi](https://github.com/mpariente/pystoi) 计算。|

预置的第三方许可在应用的设置页可以离线查看。发布衍生项目时请保留这些许可，并另行核对新增数据和模型的使用条款。
