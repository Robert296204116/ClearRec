# 0.4.0-alpha 构建核验

2026-12-25 · Android 8.0+ · 版本号 4 · 目标 API 35

| 检查 | 结果 |
|---|---|
| 发布文件 | ClearRec-0.4.0-alpha.apk，28,821,268 字节 |
| APK SHA-256 | `271000ccab71f4abe1447f0aa9d2072d518b0f2280e0c8f8581a731006789051` |
| 测试签名证书 SHA-256 | `add7de1514126a3a6c17660137fca600d74eb14d57ba998ad19b8344bbefa7b6` |
| 应用 ID | org.clearrec.offline |
| v2 与 v3 签名 | apksigner 验证通过 |
| 安装包 | [四种 ABI、权重、示例和许可检查](apk-check.txt)，[权限列表](permissions.txt) |
| 回归 | [Java 测试记录](checks.txt)，[指标和识别评估](RESULTS.md) |

### 从旧版升级

从本仓库下载 0.4 APK，签名证书与 0.3 相同，版本号升为 4，直接打开安装包即可。显式选择过「录音结束后仅存原声」的用户沿用设置。未设置时，新默认值为开启。0.2 使用不同应用 ID，可以并存。迁移时先用旧版导出原声，验证可以播放，再在新版中导入。不要卸载仍有录音的旧版。

系统可能会要求允许当前文件管理器安装应用。请核对来源及目标文件，遵循设备管理规则。可用 Android Build Tools 的 `apksigner verify --verbose --print-certs ClearRec-0.4.0-alpha.apk` 查看证书，或下载同一发行页的校验文件后执行 `sha256sum -c SHA256SUMS.txt`。

## 复核

使用 Linux x86-64、JDK 17、SDK Platform 35 与 Build Tools 35.0.0。在项目根目录按 README 准备环境，运行以下命令。

```bash
bash lab/test.sh
bash build.sh
python3 lab/check_apk.py
```

最后一个脚本也可接收现有 APK 路径。它检查签名有效性、权限白名单、应用 ID、资源字节、ZIP 记录和 ABI。校验来自别人的安装包时还应核对上表中的哈希。另行构建的测试签名、打包时间和哈希通常不同。请勿提交本地密钥。

CI 用临时签名测试构建，不自动覆盖个人或发布签名。历史版本的核验见 [0.2 记录](history/0.2/BUILD.md)。

首次构建从 Maven Central 获取 ONNX Runtime 1.22.0 并核对哈希。本地 .cache 下的签名仅用于测试，请单独妥善保管。持续发布时可用 CLEARREC_KEY 指定自己的单密钥签名库，用 CLEARREC_PASS 指定口令。私钥和密码均不能入库。

## 开发与回归

桌面测试同样需要 JDK 17。运行下列命令验证 Java 算法、录音事件和存储恢复。Python 部分可在 3.12 的独立环境运行。

```bash
bash lab/test.sh
python3.12 -m venv .venv
source .venv/bin/activate
python -m pip install -r lab/requirements.txt
OPENBLAS_NUM_THREADS=1 python lab/bench.py --compiled
```

如需五组公开录音，在上面的最后一条命令追加 `--fetch`。另见[后台测试与提醒评估](CAPTURE.md)和[降噪对照](RESULTS.md)。真实麦克风、长时间锁屏、设备省电策略和手机与干扰源的组合仍需[真机检查](FIELD.md)。
