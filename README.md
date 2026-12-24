# ClearRec · 净声录音

**Android 8.0+ · 0.3.0 alpha · 中文界面 · 离线录音与人声增强实验**

**[下载 Android 安装包（约 28 MB）](https://github.com/Robert296204116/ClearRec/releases/download/v0.3.0-alpha/ClearRec-0.3.0-alpha.apk)** · [发布说明](https://github.com/Robert296204116/ClearRec/releases/tag/v0.3.0-alpha) · [SHA-256](https://github.com/Robert296204116/ClearRec/releases/download/v0.3.0-alpha/SHA256SUMS.txt)

Offline Android recorder with local speech enhancement, raw-audio preservation and reproducible evaluation. No network permission.

ClearRec 帮你保留手机能采集到的原声，标记明显异常，并提供两种增强副本供对照。目标是查明在什么条件下，软件还能从受干扰的录音中找回可辨识的词。麦克风采集之前已经丢失的内容无法保证恢复。

> 五组公开干扰样本中，只有一组的可懂度指标明显改善。对其余四组，新版减少了额外损失，仍未可靠恢复数字。通用模型也能在那一组识别完整数字串。尚未验证市售屏蔽盒或特定手机，重要场景请勿只依赖本应用。详见 [实验结果](docs/RESULTS.md)。

[安装包与签名校验](docs/BUILD.md) · [实验结果](docs/RESULTS.md) · [真机使用与盲听检查](docs/FIELD.md)

界面示意取自 0.2 版。0.3 增加了保存模式、通知设置及试听建议。

<img src="docs/home.png" width="210" alt="开始录音"> <img src="docs/saved.png" width="210" alt="离线处理完成"> <img src="docs/listen.png" width="210" alt="三版切换">

## 安装与使用

0.3 使用独立测试签名，应用名称为「净声录音·离线」。可与 0.2 并存。旧录音请从旧版导出再导入新版。**无需卸载旧版，卸载会删除其应用内录音。**


1. 点击上方链接下载 APK，核对签名及校验信息。首次安装时，根据系统提示允许当前文件管理器安装此应用。若系统阻止安装，请遵循设备的管理要求。
2. 打开 **试听示例 → 生成对比**。示例有明显的持续音，先把媒体音量调低。测试无需麦克风权限或联网。
3. 在录音库选择 **试听**，点播放，再点 **原声 / 滤波 / AI 人声**。三个版本保持大致相同播放位置，切换时响度可能不同。滤波适合先听持续尖音、低频轰鸣的片段。AI 人声可能同时压掉字音，尤其要核对金额、时间、否定词。
4. **开始录音** 仅在此时请求麦克风权限。录音时可锁屏，返回应用点击 **完成录音**。默认先保存原声，再依次保存滤波和 AI 副本。点击「停止处理」保留已完成的版本。下次可在试听页继续生成。
5. **导入音频** 支持 PCM16 WAV 和系统解码器能打开的音频，如部分 M4A、MP3。符合条件的 WAV 原样复制。其他支持的格式解码并混合为单声道 WAV，外部原文件保持原样，请自行保留。应用不读取整个媒体库。
6. 选好版本后点 **导出当前版本**，选择手机本地目录。重要录音请优先导出原声。应用内部文件会在卸载后丢失。删除一条录音会一并删除本机内所有版本，已导出的文件不受影响。

想连续录几段时，在 **设置 → 录音结束后仅存原声** 中开启快速保存。完成录音后即可准备下一段。在录音库点「试听 → 生成增强版」可单独处理。该开关不影响内置示例和导入文件。

Android 13 及以上可在 **设置** 中授权通知，以便从通知栏结束录音。拒绝后仍可在应用内点停止。

**设置** 中可以启用异常振动，默认关闭，以免振动被录入。手机当前的 PCM 数据出现持续尖音、异常高电平、接近满幅、强底噪或持续近静音时可能触发提醒。正常风声、音乐和安静环境也可能误报。提醒无法确定是否有超声波设备，未提醒也不代表谈话清晰。

## 实现和限制

- Android 原生 Java，使用 AudioRecord、前台服务和系统文件选择器。无广告、登录、分析 SDK 或 INTERNET 权限。模型、示例和许可离线内置，无需首次下载。导出目的地可由用户指定为第三方文件服务，请注意其自身联网策略。
- 采集优先尝试 48 kHz 单声道 PCM16，依次兼容 44.1 kHz 和 16 kHz。依据系统报告尝试 UNPROCESSED、VOICE_RECOGNITION、MIC。所谓原声是系统交给应用的音频，厂商可能已做处理。
- 原生界面和信号算法使用 Java，便于手机与桌面直接测试同一套实现，减少 JNI 调试变量。ONNX 模型可以继续移植。这个版本只含 Android 和桌面验证工具。
- 原声约 346 MB/小时，两个 16 kHz 副本合计约 230 MB/小时。录音最多三小时，尚未完成三小时真机耐久测试。通话、系统省电策略和磁盘不足均可能中断录音。约每秒修正 WAV 头、每五秒请求同步到磁盘，异常退出后下次启动尝试修复剩余 PCM。此机制不能保证断电场景不丢帧。
- 每条记录存于应用私有 noBackupFilesDir。原声、滤波、AI 分别为 original.wav、standard.wav、strong.wav。采集状态写入 capture.csv，增强统计写入 quality.json。应用未实现独立密码库或证据认证。请尊重参与者隐私，只处理有权记录的内容。
- 引擎在录音结束后运行，端侧 CPU 推理，没有生成式语音补全。实时模块只做监测。保留原声优先，始终默认选中原声。所有阈值均为初始启发式设定。
- 未实现 iOS、多麦克风独立分离、系统通话录制、实时语音转写或设备型号识别。不要将结果作为未经核实的原话。

## 自行构建

在 Linux x86-64 或 Ubuntu CI 上准备 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、Python 3、curl、openssl、zip、unzip。设置 ANDROID_HOME 为 Android SDK 根目录。

```bash
bash build.sh
python3 lab/check_apk.py
```

产物位于 build/ClearRec-0.3.0-alpha.apk。第一次构建从 Maven Central 取得 ONNX Runtime 1.22.0 AAR 并核对 SHA-256。已有缓存后构建不再下载。脚本使用 aapt2、javac、D8、zipalign、apksigner，无需 Gradle。通过 aapt 检查无 INTERNET 权限。支持 arm64-v8a、armeabi-v7a、x86_64 和 x86。CI 文件见 .github/workflows/ci.yml。

本地默认在 .cache 下生成测试签名和随机密码，仅适合本机测试。不要提交或分享该目录。持续发布时通过 CLEARREC_KEY 和 CLEARREC_PASS 提供单密钥签名库路径和口令。CI 每次生成的临时签名不能覆盖安装其他签名版本。更换签名前务必先导出全部重要原声。安装包签名密钥不随源码分发。

## 验证

```bash
bash lab/test.sh
python3.12 -m venv .venv
source .venv/bin/activate
python -m pip install -r lab/requirements.txt
OPENBLAS_NUM_THREADS=1 python lab/bench.py
# 按需拉取论文样本，仅保存到本地缓存
OPENBLAS_NUM_THREADS=1 python lab/bench.py --fetch
```

已备好外部数据时可用 `--umj /path/to/AudioData`。所有样本只读。Java CLI 也能处理自己的 16 位 PCM WAV，输出目录请选空目录。

```bash
java -cp build/lab:.cache/ort.jar org.clearrec.Render app/src/main/assets/gtcrn.onnx input.wav build/my-output
```

[实验说明与完整数值](docs/RESULTS.md) · [算法、失效情形与真机测试](docs/DESIGN.md) · [依赖及授权](NOTICE.md)

[新旧算法完整对照](docs/COMPARISON.md) · [参与测试](CONTRIBUTING.md) · [更新记录](CHANGELOG.md)

代码采用 Apache-2.0，第三方模型和运行库依各自许可。提交问题时请附机型、系统版本、输入格式、复现步骤和非敏感测试数据。请勿上传私人谈话。
