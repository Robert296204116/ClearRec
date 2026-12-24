# 0.3.0-alpha 构建核验

2026-12-25 · Android 8.0+ · 版本号 3 · 目标 API 35

| 检查 | 结果 |
|---|---|
| 发布文件 | ClearRec-0.3.0-alpha.apk，28,817,172 字节 |
| APK SHA-256 | `c38c58e045c487a25b86e38ca1963cf455d9322022116c5dd8516ecb33ca93e9` |
| 测试签名证书 SHA-256 | `add7de1514126a3a6c17660137fca600d74eb14d57ba998ad19b8344bbefa7b6` |
| 应用 ID | org.clearrec.offline |
| v2 与 v3 签名 | apksigner 验证通过 |
| 安装包 | [四种 ABI、权重、示例和许可检查](apk-check.txt)，[权限列表](permissions.txt) |
| 回归 | [Java 测试记录](checks.txt)，[指标和识别评估](RESULTS.md) |

0.2.0-alpha 使用独立临时签名，未分发签名密钥。0.3.0-alpha 使用新测试签名和新应用 ID，避免覆盖旧录音。两版可并存，各自管理录音。需要迁移时先用旧版导出原声，验证可以播放，再在新版中导入。不要为安装测试版而卸载仍有录音的旧版。

## 复核

使用 Linux x86-64、JDK 17、SDK Platform 35 与 Build Tools 35.0.0。在项目根目录按 README 准备环境，运行以下命令。

```bash
bash lab/test.sh
bash build.sh
python3 lab/check_apk.py
```

最后一个脚本也可接收现有 APK 路径。它检查签名有效性、权限白名单、应用 ID、资源字节、ZIP 记录和 ABI。校验来自别人的安装包时还应核对上表中的哈希。另行构建的测试签名、打包时间和哈希通常不同。请勿提交本地密钥。

CI 用临时签名测试构建，不自动覆盖个人或发布签名。历史版本的核验见 [0.2 记录](history/0.2/BUILD.md)。

## 验证范围

本版本还需要真实麦克风、系统省电策略、锁屏、来电中断、长录音、机型兼容性和物理干扰测试。桌面回归只验证文件、算法及状态转换，不代替这些项目。
