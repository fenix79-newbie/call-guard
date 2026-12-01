# 贡献指南

[English](#english)

SPDX-License-Identifier: GPL-3.0-only

感谢提交号码和反馈。本应用由 AI 辅助制作，社区规则靠这些贡献来改进。

## 提交号码

请改 `rules/blocklist.txt`，或开一个 Issue 使用「举报号码」模板。不要把 US/Europe 名单和马来西亚名单写在一起。

每一行一个完整号码，使用 E.164，并写上分类：

```text
# [scam]
+60123456789 # scam

# [telemarketer]
+60300000000 # telemarketer
```

分类只能是 `scam`、`telemarketer`、`spam`、`other`。保留文件顶部已有的说明注释。

Pull Request 里请写明：号码、分类、你为什么认为它在骚扰或诈骗。可以附上 PenipuMY 或 Semak Mule 的查询结果截图或文字说明，但不要粘贴 PenipuMY 的原始 API 响应。

## 不会合并的内容

- 整个区号或 `prefix:` / 以 `*` 结尾的前缀。例如不要拦截所有 `03` 或 `011`。
- 紧急号码和短号：`999`、`112`、`994`、`991`，以及其他短号。
- 私人纠纷号码。只因为争吵、催债或个人矛盾就拉黑的号码不进入社区名单。
- 没有依据的号码。请提供能公开核对的说明，例如你在 Semak Mule 看到的报案记录，或你自己接到的骚扰情况（不必留下你的姓名和你的手机号）。
- **任何来自 PenipuMY 的数据。** PenipuMY 的服务条款不允许再分发查询结果。`source=penipumy` 的号码、评分、`police_report_count` 和 API 原文都不能提交到本仓库。应用也不会把这些号码放进匿名贡献。

## 反馈

缺陷和新功能请用对应的 Issue 模板。安全漏洞不要开公开 Issue，请看 [SECURITY.md](SECURITY.md)。

提交到本仓库的社区名单贡献，按 GPL-3.0-only 授权给 CallGuard。版权所有 (C) 2026 fenix79-newbie 及各位贡献者。

## English

Add one full E.164 number per line to `rules/blocklist.txt`, with a category of `scam`, `telemarketer`, `spam`, or `other`. Keep the existing header comments. Do not block a whole area code, an emergency or short code, or a number that is only part of a personal dispute. Say what you checked (for example Semak Mule). Never submit PenipuMY API data; its terms forbid redistribution. Bugs and feature requests use the issue templates. Report vulnerabilities privately, as described in SECURITY.md. Community list contributions are accepted under GPL-3.0-only.
