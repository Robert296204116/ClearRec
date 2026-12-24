# Android 0.2.0 alpha 验证记录

这份 APK 采用本地测试签名，仅供试用。应用 ID 为 org.clearrec，最低 API 26，目标 API 35。不要把测试签名当作长期更新密钥。日后若更换签名，先导出已有文件，避免卸载时丢失录音。

| 项目 | 记录 |
|---|---|
| APK | ClearRec-0.2.0-alpha.apk，28,813,076 字节 |
| APK SHA-256 | `a832f07fe73f2cd7573ec79c7114ad6853d0057d847a644a5c0af7a7690ccf94` |
| 签名证书 SHA-256 | `9797645b6dbc8d93dc74bc345447a0add3b4fb1501225b1fd4d3d66089a38fd5` |
| APK 签名 | apksigner 验证 v2 和 v3 通过 |
| 平台 | Android 11 API 30 x86_64 软件模拟器，720 × 1480 |
| 安装 | 安装后设备内 base.apk 的 SHA-256 与上表相同 |
| 权限 | 通过 aapt 枚举权限，无联网或全盘文件访问权限，详见 [permissions.txt](permissions.txt) |
| 资源及依赖 | 已对照权重、示例和第三方声明的原始字节，检查四组 ABI 的动态库，详见 [apk-check.txt](apk-check.txt) |
| 桌面 | 对照 [checks.txt](checks.txt) 与 [实验结果](RESULTS.md) |

## 模拟器检查

从主界面点击“试听示例”，弹窗确认后启动本地处理。已核实此时麦克风权限为未授予。进度到达 100% 后，界面提示“已保存原声、滤波与 AI 人声”，录音库出现一条时长显示为 7 秒的示例。截图来自运行中的 APK，模拟环境的速度不代表真实手机。

<img src="../../home.png" width="225" alt="首页"> <img src="../../sample.png" width="225" alt="示例确认"> <img src="../../processing.png" width="225" alt="处理中">

点击录音库中的“试听”后，播放器显示三个版本，并默认选中原声。

<img src="../../saved.png" width="225" alt="已保存"> <img src="../../listen.png" width="225" alt="三版对照">

## 本地检查

在工程根目录按照 README 准备 SDK 和 JDK，运行以下命令。最后一个命令也可以将已有 APK 的路径作为参数。

```bash
bash lab/test.sh
bash build.sh
python3 lab/check_apk.py
```

重新构建时会使用自己的签名和本地时间戳，整个 APK 的哈希会变化。检查工具会验证签名有效性、权限白名单、模型和示例是否逐字节一致以及各 ABI 的推理库是否齐全。它不能替代对源码和安装来源的判断。

## 第二次构建

在新的目录解压源码，只预置两份校验过的 Maven 依赖。使用 JDK 17、Build Tools 35.0.0 以及另一套临时签名，重新运行桌面测试、构建与 APK 校验。比较两包内除 META-INF 外的条目，19 个文件的名字和内容相同，包括 classes.dex、模型、资源和原生库。此处只描述本次检查，不保证不同版本工具链可生成相同字节。

复跑六种中文条件和五个公开样本，含 DeepFilterNet 与 SenseVoice 对照。60 行评分和两个识别结果表均与此次发布所附 CSV 逐字节一致。它们使用相同输入，不能算作新增独立试验。

## 验证边界

尚未完成实体手机、真实屏蔽盒、不同机型后台限制、长时间录音及来电中断的实测。请参考 [场景清单](../../DESIGN.md) 做真机复核。实验指标来自桌面调用相同的 Java 音频代码。内置示例是中文合成音与数字域持续音、白噪声的混合。
