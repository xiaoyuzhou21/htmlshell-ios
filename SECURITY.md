# Security Policy / 安全政策

## Reporting a vulnerability / 报告漏洞

Please report security issues privately first: open a GitHub issue with only
a minimal description (no exploit details) asking for a private channel, or
contact the repository owner. Do not publish working exploits against users
before a fix is available.
发现安全问题请先私下报告：开一个只写最简描述的 Issue 请求私下沟通，
或联系仓库所有者；修复发布前不要公开可利用的细节。

## Signing safety / 签名安全

- This project ships an **unsigned** iOS IPA and a **debug-signed** Android
  APK. It never asks for your certificate, password, Apple ID or tokens.
- Never send your `.p12` password to anyone, and be wary of shared
  certificates and "anti-revoke" DNS profiles from unknown sources.
- Only download builds from this repository's Releases and signing tools
  from their official sources (see `docs/signing-guide.md`).

本项目只发布未签名 IPA 与 debug 签名 APK，绝不会索要你的证书、密码、
Apple ID 或令牌。证书密码不要外发，警惕来路不明的共享证书与防掉签
DNS 描述文件；只从本仓库 Releases 下载构建、从官方源下载签名工具。
