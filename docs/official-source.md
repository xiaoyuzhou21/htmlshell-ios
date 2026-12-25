# 官方源与版权水印 Official Source & Watermark

© 2026 xiaoyuzhou21 / 星坞 StarDock。个人自用免费（PolyForm Noncommercial 1.0.0），商业使用须书面授权。

## 唯一官方源
- 主仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 精选库：https://github.com/xiaoyuzhou21/stardock-games （目录 catalog.json 含 `official:true` 与 `source` 字段，App 校验不符即标注「非官方精选目录」）
- 镜像（jsDelivr）仅为上述官方仓库的 CDN 镜像，内容以官方仓库为准。

## 水印规则
- 每个 Release 说明末尾统一版权水印块（`tools/watermark-releases.py` 幂等补齐，历史版本亦补；安装包本体不重打以免哈希变化，溯源以 Release 说明+SHA256SUMS+提交记录为准）。发版后运行 `python3 tools/watermark-releases.py` 给新 Release 补齐（`--dry-run` 先预览；已有水印标记的自动跳过）。
- .stardock 包 manifest.provenance 含 author/source/packageSha256/officialSource；官方精选加密包另有每份唯一 distributionId 水印，泄露可溯源到分发份。
- App 内精选页、关于页保留可见版权行与官方源地址；源码文件头保留版权声明，去除声明即侵权证据。

## 密钥与目录只走官方渠道
精选目录与加密授权密钥（.key）只由官方渠道分发；第三方源、搬运包、来路不明的 .key 一律非官方，App 明确标注，用户不应导入。

## 被搬运怎么办
见 [DMCA 投诉流程](dmca-takedown.md)。
