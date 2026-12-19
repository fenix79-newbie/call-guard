# 存档说明

本文件是交接报告的存档记录，所在 PR 保持 OPEN，**不合并**。README、LICENSE 等文档更新另开 PR（分支 z23/readme-update）。

# CallGuard 交接报告

快照时间：2026-12-12 23:10（MYT）。依据：`main` 分支代码、git log、GitHub Releases、PR 与 Issue、README、CI workflow，以及已发布 APK 的实际校验结果。查不到的写「未确认」。

## 1. 用途与当前功能

CallGuard（`my.fenix.callguard`）是装在自己手机上的马来西亚来电过滤应用，基于 `CallScreeningService`。仓库**公开**，程序许可证 GPL-3.0-only；随附号码清单各自保留原许可（见 `THIRD_PARTY_NOTICES.md`）。

- 来电过滤：本地黑名单、订阅的社区名单、隐藏号码、境外陌生号码、可选 PenipuMY 查询；防护总开关打开后才拦截。
- 紧急号码 `999`、`112`、`994`、`991` 不拦截；自定义白名单；「误拦 · 放行并加白名单」；临时放行 1 小时；重复来电放行（`repeatedCallBypassEnabled`）；模拟来电测试器。
- 订阅过滤器：**Malaysia Blocklist**（`rules/blocklist.txt`，默认开）、**US/Europe Blocklist**（`rules/us-europe-blocklist.txt`，默认关），可添加自己的 HTTPS 订阅；每个订阅最多载入 200,000 个号码，超出时卡片提示。
- 规则格式：AdGuard 风格纯文本 `.txt`（`#` 注释 + E.164 号码，马来西亚本地号自动补 `+60`）。
- Semak Mule：复制号码并打开警方官方页面，不抓取该网站。
- PenipuMY（可选）：用户自己填 API 密钥才查询，结果只缓存在本机；命中写入本地黑名单（来源 `penipumy`），不进社区名单。
- v0.5.0 新增：
  - 匿名反馈队列：反馈先存本地（最多 50 条，每条 1,000 字），WorkManager 每 12 小时（或「立即发送」）POST 到自建 Worker 的 `/feedback`，由 Worker 建成 GitHub Issue。
  - 应用内更新：检查本仓库 GitHub Releases，下载后校验再交给系统安装器。
  - 查询号码 + 最近 30 天陌生来电（`READ_CALL_LOG` 可选）。
  - 「已并入订阅」去重：已被订阅覆盖且已上传过的本地号码移到可恢复的记录；PenipuMY、联系人、未上传的号码不动。
- 界面为 AdGuard 风格分层设置；简中/英文。

## 2. 当前版本

| 项目 | 值 |
|---|---|
| 最新 Release | `v0.5.0-beta`（Latest；虽然 tag 带 `-beta`，但 Release 没有标为 prerelease） |
| tag 指向 | `9f945f7`（PR #10 分支上的提交） |
| versionName / versionCode | `0.5.0` / `6`（`app/build.gradle.kts`，APK badging 已核对） |
| `main` 最新提交 | `cba39e1fd645daa0abec6cc072fc2ca130eca5ed`（Merge PR #10，2026-12-10 08:38 MYT）；合并后 CI run 48441523477 通过 |
| APK | `CallGuard-v0.5.0-release.apk`，6,559,636 bytes |
| 签名证书 SHA-256 | `9B:0F:AE:7A:12:62:94:8F:15:F1:25:17:56:BE:B9:2E:3D:CF:BB:C1:F2:63:FB:31:93:CB:3C:78:75:8B:C1:57`（本次用 `apksigner` 实测） |

## 3. 技术栈

- Kotlin 2.0.21 + Jetpack Compose（BOM 2024.12.01，Material 3），AGP 8.7.3，JDK 17
- compileSdk 35，targetSdk 35，minSdk 29（更早系统没有来电过滤角色）
- ABI：未限制，APK 含 `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` 的 `libandroidx.graphics.path.so`
- release 开启 R8 与资源压缩
- 主要库：WorkManager 2.10.0、`androidx.security:security-crypto:1.1.0-alpha06`（加密保存令牌/密钥）、OkHttp 4.12.0、AppCompat
- Cloudflare Worker：`cloudflare-worker/`（`worker.js`、`worker.test.js`、`wrangler.toml`），Node 20+ 测试，无依赖
- 规则汇总脚本：`scripts/aggregate_rules.py`

模块：单模块 `:app`，namespace `com.callguard`。

| 目录/文件 | 作用 |
|---|---|
| `screening/CallGuardScreeningService.kt` | 来电过滤入口 |
| `domain/Screening.kt`、`Pipeline.kt`、`Filters.kt`、`RuleParser.kt` | 拦截判定、订阅目录 |
| `domain/PhoneNormalizer.kt`、`BlocklistTxt.kt`、`BlocklistCsv.kt` | 号码规范化与规则解析 |
| `domain/GithubSync.kt`、`SyncHash.kt`、`Reports.kt` | GitHub 同步、哈希校验、匿名贡献 |
| `domain/Penipu.kt` | PenipuMY 查询 |
| `domain/Feedback.kt` | 反馈队列逻辑 |
| `domain/UpdatePolicy.kt`、`data/Updates.kt`、`ui/UpdateInstaller.kt` | 应用内更新与校验 |
| `domain/SubscriptionDedupe.kt`、`CallLogScan.kt`、`data/CallLogReader.kt` | 去重、通话记录扫描 |
| `data/Stores.kt`、`LocalStores.kt`、`SecretStore.kt`、`Network.kt` | 设置、本地名单、密钥存储、网络 |
| `work/Workers.kt` | 周期任务：GitHub 同步（7 天）、反馈（12 小时）、订阅更新；开机恢复 |
| `call/`、`ui/PostCallPromptActivity.kt` | 通话结束后的提示 |
| `ui/` | `HomeScreen`、`RulesFlow`、`SettingsFlow`、`FeedbackFlow`、`LookupFlow` 等 |
| `rules/` | 订阅名单与白名单 |

## 4. 构建与发布

```bash
./gradlew testDebugUnitTest assembleDebug
cd cloudflare-worker && npm test
```

CI：`.github/workflows/build-apk.yml`（push 到 `main`、pull_request、workflow_dispatch）。
- 先跑 Worker 测试 `node --test`，再 `testDebugUnitTest assembleDebug`，校验并上传 `CallGuard-debug`。
- 有 `ANDROID_KEYSTORE_BASE64` 时 `assembleRelease`，`apksigner` 校验，上传 `CallGuard-v<versionName>-release`。
- 签名 Secrets（只列名称）：`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`（PKCS12）。

另一个 workflow `.github/workflows/aggregate-rules.yml`：每周日 00:00 UTC（08:00 MYT）或手动触发，从 Worker 的 `GET /export` 汇总社区举报并写 `rules/blocklist.txt`。用到的 Secrets（名称）：`CF_WORKER_URL`、`CF_EXPORT_TOKEN`。这两个 Secret 在仓库中**没有设置**（`gh secret list` 只有 4 个 `ANDROID_*`），所以 Worker 未部署时该任务实际没有汇总内容。

发布方式：CI 不自动建 Release，由开发者下载产物、核对签名与版本后 `gh release create`。PR 在指挥官测试满意后才合并。

## 5. 手机安装与更新

- 目标手机：ASUS ROG Phone 6D。
- CallGuard 不用无障碍服务，可以在手机上直接下载 APK 安装；也可以用电脑 adb：
  - cmd：`adb install -r "%USERPROFILE%\Downloads\CallGuard-v0.5.0-release.apk"`
  - PowerShell：`adb install -r "$env:USERPROFILE\Downloads\CallGuard-v0.5.0-release.apk"`
- 安装后要把 CallGuard 设为来电过滤应用并授予权限，打开首页防护开关。
- 应用内更新：设置 → 关于与更新。默认只提示正式版，打开「接收测试版」后也提示 beta。校验：地址必须是本仓库 Release 资源（https、GitHub 域名）、不超过 80 MB、包名、versionCode 更高、签名证书与已安装版本一致、有摘要时核对 SHA-256。首次需允许安装应用。

## 6. 权限、隐私与网络

- 权限：`INTERNET`、`READ_CONTACTS`（联系人不拦截、上传前防冲突）、`READ_PHONE_STATE`、`POST_NOTIFICATIONS`、`RECEIVE_BOOT_COMPLETED`、`REQUEST_INSTALL_PACKAGES`、`READ_CALL_LOG`（可选，只在查询页请求）。
- `allowBackup=false`。
- 网络行为：
  - 订阅名单：从 `raw.githubusercontent.com/fenix79-newbie/call-guard/...` 或用户自定义 HTTPS 订阅下载。
  - GitHub 同步（`api.github.com` contents API）：默认 owner/repo 是 `fenix79-newbie/call-guard`。
  - PenipuMY：`api.penipu.my`，仅在用户填了密钥时。
  - 匿名贡献/反馈：发到用户填写的 Worker URL（默认未配置）。
  - 更新检查：本仓库 GitHub Releases，匿名。
- 通话记录只在本机显示，不上传。

**README 规则（必须遵守）**：
- 不要把个人同步指向公开仓库：应用里 GitHub 同步默认仓库就是公开的 `fenix79-newbie/call-guard`，手机上若保存着令牌，个人黑名单会被提交到公开的 `main`。应关闭同步或改到自己的私有仓库。
- PenipuMY 查询结果不得再分发。

## 7. 测试

- 84 个 JUnit 单元测试（`app/src/test/`）：`./gradlew testDebugUnitTest`。
- 11 个 Node 测试（Worker）：`cd cloudflare-worker && npm test`。
- CI 两者都跑。

## 8. 已知限制、已定决策与待办

- **反馈 Worker 尚未部署（可选待办）**：`cloudflare-worker/wrangler.toml` 里 KV id 仍是占位符 `replace-with-kv-namespace-id`。部署步骤见 `cloudflare-worker/README.md`：创建 KV namespace `REPORTS`，`wrangler secret put GITHUB_TOKEN`（fine-grained，仅本仓库 Issues 读写），`wrangler deploy`，再把 Worker URL 填到应用「规则 → 同步与社区贡献 → 高级」。部署前反馈只留在本机，可手动在 GitHub 提交。
- PenipuMY：指挥官 2026-12-10 放弃等待 API key（申请一直没有回复），后续开发不应依赖 PenipuMY；现有代码保留未改。
- Malaysia Blocklist 目前只有 2 个号码；BNM 公开警示名单主要是公司名和链接，几乎没有电话号码（`rules/blocklist.txt` 内有说明）。
- 历史提交 `b57abcf`（2026-12-01）和 `027fa08`（2026-12-09）「chore(blocklist): sync personal blocklist」：指挥官说明，这些号码是他自己手动查找后、有意手动同步上去的，属于预期用法，不是泄露。上面 README 的一般提醒（不要把个人同步长期指向公开仓库，以免未审核的个人黑名单被自动提交）仍然有效。
- Issue #5（v0.5.0 待办）已于 2026-12-10 关闭，PR #10 已合并；指挥官实测 v0.5.0 没问题。
- 订阅上限 200,000。
- README 更新（2026-12-13，放在单独的 PR（分支 z23/readme-update）中，不在本存档 PR 内）：`README.en.md` 仍写 Version 0.4.1、「仓库私有时 raw 链接返回 404」、`versionName` 0.4.1（versionCode 5），已改为 0.5.0（versionCode 6）并说明仓库已公开；中文 README 没有发现过时内容。

## 9. 版本历史

| 版本 | 日期（MYT） | 说明 |
|---|---|---|
| v0.1.0-alpha | 2026-11-30 | 初版 debug 测试包 |
| v0.2.0 | 2026-11-30 | 正式签名 + R8 瘦身，AdGuard 风格规则，脱敏同步，更新检测 |
| v0.3.0 | 2026-11-30 | AdGuard 风格改版，预置规则库，分层设置 |
| v0.4.0 | 2026-12-01 | 分区规则库、Semak Mule、PenipuMY 自动拦截 |
| v0.4.1 | 2026-12-02 | 订阅上限提到 200,000 |
| v0.5.0-beta | 2026-12-10 | 匿名反馈队列、应用内更新、号码查询与最近陌生来电、已并入订阅去重；PR #10 合并为 `cba39e1` |
