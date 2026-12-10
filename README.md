# CallGuard

[English technical notes](README.en.md)

SPDX-License-Identifier: GPL-3.0-only

CallGuard（`my.fenix.callguard`）是装在自己手机上的马来西亚来电过滤应用。拦截名单留在本机。版权所有 (C) 2026 fenix79-newbie，程序以 **GPL-3.0-only** 发布，见 [LICENSE](LICENSE)。随附的号码清单各自保留原许可，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

本应用由 AI 辅助制作。遇到问题欢迎按下面的方式反馈，帮助改进。

## 它做什么

来电时按你打开的规则决定放行或拦截：本地黑名单、订阅的社区名单、隐藏号码、境外陌生号码，以及可选的 PenipuMY 查询。紧急号码 `999`、`112`、`994`、`991` 不会被拦截。

## 系统要求

需要 **Android 10 或更高版本**。更早的系统没有来电过滤角色，不能使用本应用。

## 安装

1. 在 [GitHub Releases](https://github.com/fenix79-newbie/call-guard/releases) 下载 APK。
2. 允许安装未知来源的应用后完成安装。
3. 打开 CallGuard，按提示把它设为**来电过滤应用**（呼叫筛选角色），并授予需要的权限。
4. 首页的防护开关打开后才会拦截。

仓库已经公开，应用里的订阅链接可以直接更新。每个订阅最多载入 200,000 个号码；超过时，该订阅卡片会提示只载入了前面的部分。

## 订阅过滤器

在 **规则 → 订阅过滤器**：

- **Malaysia Blocklist**：社区维护的马来西亚号码，默认开启。对应 `rules/blocklist.txt`。
- **US/Europe Blocklist**：默认关闭。号码来自 CallShield（MIT）和 Oros42/phone-blacklist（Unlicense），只收录完整号码，不会按马来西亚区号整段拦截。

也可以添加自己的 HTTPS 订阅链接。

## 本地黑名单

在 **规则 → 本地拦截** 添加、删除号码。手动拉黑的号码可以匿名贡献；来自 PenipuMY 的号码不会上传。

## Semak Mule

拦截记录和本地黑名单里，每个号码旁边有 **去 Semak Mule 查一下**。它会把号码复制到剪贴板，并打开警方官方页面 <https://semakmule.rmp.gov.my/>。应用不会抓取这个网站。

## PenipuMY（可选）

在 **设置 → 云端查询 (PenipuMY)** 粘贴你自己的 API 密钥后才会查询。应用不内置密钥。查询结果缓存在本机。`police_report_count` 大于 0，或原有诈骗判定成立时，号码会写入本地黑名单，来源为 `penipumy`，并且**不会**进入社区名单。PenipuMY 的数据受其服务条款约束，禁止再分发。

## 查询号码和最近的陌生来电

首页右上角的放大镜（**查询号码**）：输入任意号码，一键复制并打开 Semak Mule。下面还有最近 30 天的未接、拒接、已拦截和已接听的陌生来电，每条可以直接去 Semak Mule 查一下或拉黑。读取通话记录（`READ_CALL_LOG`）是**可选**的，不授权也能用其他功能；通话记录只在本机显示，不会上传。

## 已并入订阅

订阅名单更新后，如果本地黑名单里的号码已经被已开启的订阅覆盖，并且这个号码已经上传过（私人同步或社区贡献），它会从本地黑名单移除，避免重复。没上传过的号码、联系人里的号码和来自 PenipuMY 的号码不动。移除的号码在 **本地拦截** 页底部的「已并入订阅」里可以恢复；恢复后不会再被自动移除。号码仍然会被订阅名单拦截。

## 应用内更新

**设置 → 关于与更新** 会检查本仓库的 [GitHub Releases](https://github.com/fenix79-newbie/call-guard/releases)，发现新版本后可以直接下载并交给系统安装器安装，不用令牌，不会上传名单。默认只提示正式版；打开「接收测试版」后也会提示 beta 预发布版。

安装前会校验：下载地址必须是本仓库的 Release 资源（https，GitHub 域名）；文件大小不超过 80 MB；包名必须是 `my.fenix.callguard`；versionCode 必须比当前更高；**签名证书必须和当前安装的版本一致**，不一致就删除文件并拒绝安装；Release 页给出 SHA-256 摘要时还会核对摘要。Android 自己也会拒绝签名不同的更新。第一次需要在系统设置里允许 CallGuard 安装应用（`REQUEST_INSTALL_PACKAGES`）。Play Protect 可能弹出侧载警告，这是正常提示。

## 隐私

号码、密钥和黑名单默认只在这台手机上。匿名贡献需要单独打开，不会上传通讯录，也不会上传 PenipuMY 的结果。不要把个人同步指向本仓库：应用里的 GitHub 同步默认仓库就是公开的 `fenix79-newbie/call-guard`。如果手机上还保存着令牌，个人黑名单会被提交到公开的 `main`。请关闭同步，或改到你自己的私有仓库。社区号码请用 Issue 或 Pull Request 提交。

## 贡献号码和反馈

- 提交号码、报告问题、提出建议：见 [CONTRIBUTING.md](CONTRIBUTING.md)。
- **设置 → 反馈与建议**：写下问题或想法，先存在本机队列里，之后定时匿名发送。服务器自动建成一条 GitHub Issue，你不需要 GitHub 账号。队列和规则上传是两个独立的包，走同一个自建 Worker（见 [cloudflare-worker/README.md](cloudflare-worker/README.md)）。没有配置 Worker 时反馈只留在本机，也可以逐条改用 GitHub 手动提交。只发送文字、类型、App 版本、日期和一个无法反推的匿名编号；不发送号码、通讯录、通话记录和设备型号。你写进去的文字会变成公开的 Issue，请不要写个人信息。
- 反馈也可以打开 [新建 Issue](https://github.com/fenix79-newbie/call-guard/issues/new)。
- 安全漏洞请私下报告，见 [SECURITY.md](SECURITY.md)，不要开公开 Issue。
