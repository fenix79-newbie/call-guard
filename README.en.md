# CallGuard

[简体中文说明](README.md)

SPDX-License-Identifier: GPL-3.0-only

CallGuard (`my.fenix.callguard`) is a personal Android spam-call screen for Malaysia. It runs on the phone and keeps the blocklist on the device. Version 0.4.1 targets Android 10 and newer (`minSdk 29`) so it can hold `ROLE_CALL_SCREENING`.

The application source is GPL-3.0-only. Copyright (C) 2026 fenix79-newbie. The Malaysia and US/Europe number lists are data and keep their own licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). MIT (CallShield) and the Unlicense (Oros42/phone-blacklist) are compatible with GPL-3.0, so those lists can be bundled without being relicensed. CC-BY-NC-SA is not compatible and is not used.

While this repository is private, `raw.githubusercontent.com` URLs for `rules/*.txt` return 404. They start working after the owner makes the repository public. Do not change visibility from a pull request.

The app does not ship a cloud account or analytics. Remote lists are whatever HTTPS URLs you subscribe to. PenipuMY is optional and only runs when you paste your own API key. A Cloudflare Worker is also optional: private GitHub sync works with no server.

## Architecture

```
incoming call
    │
    ▼
CallGuardScreeningService          CallScreeningService
    │
    ▼
ScreeningPipeline                  priority rules, history, auto-block
    │
    ├── personal blocklist         filesDir/blocklist.txt + local notes
    ├── prefix / regex rules       preferences
    ├── subscribed lists           WorkManager, once a day
    └── PenipuMY                   2.5s timeout, on-device cache
            │
            ▼
     if fraud, spam, score >= threshold, or police_report_count > 0
            add to the personal blocklist (source penipumy) and mark it dirty

call ends (ringing/off-hook → idle, not a contact, not blocked)
    └── high-priority notification + bottom sheet
            拉黑 · 推销/骚扰 · 拉黑 · 诈骗 · 忽略

every 7 days, on a network
    └── GithubSyncCoordinator
            skip when the sanitized .txt hash is unchanged
            otherwise GET rules/blocklist.txt, merge, PUT
            optional POST /report to a Cloudflare Worker
```

Decision order inside `ScreeningEngine`:

1. Screening switch off → allow.
2. Malaysian emergency numbers `999`, `112`, `994`, and `991` → allow.
3. User allowlist → allow.
4. Temporary allow, while the one-hour window is open → allow.
5. Saved contact, when the contacts allow-list is on and `READ_CONTACTS` is granted → allow.
6. Same normalized number called within the last 3 minutes, when repeated-call bypass is on → allow.
7. Exact match on the personal blocklist → block.
8. Hidden-number toggle, non-Malaysia international toggle, your prefix rules, your regex rules → block.
9. Subscribed remote numbers, prefixes, and regexes → block.
10. PenipuMY, only if it is enabled and a key is saved. The lookup is not started when an earlier rule already decided.

Settings includes a dry-run box. It runs this same order and does not write the blocklist, the history, or the repeated-call log.

Block modes:

- **Reject and silence** — `disallow`, `reject`, and `silence`.
- **Silence only** — silence the ringer and leave the call answerable.

Every decision is appended to a local history of the last 200 calls. Phone numbers are not written to logcat. The GitHub token and the PenipuMY key are not written to logcat either.

Numbers are normalized before they are stored or compared. `012-345 6789`, `60123456789`, `+60 12 345 6789`, and `+600123456789` are the same value: `+60123456789`. A leading `0` is the Malaysian trunk prefix (mobiles `01x`, landlines `03`, `04`, `05`, `06`, `07`, `082`–`089`, `09`). `00` is treated as an international dial prefix. Hidden, private, restricted, and unknown presentations stay hidden and are never sent to PenipuMY.

Two built-in subscriptions stay separate. **Malaysia Blocklist** (`rules/blocklist.txt`) is on by default. **US/Europe Blocklist** (`rules/us-europe-blocklist.txt`) is off by default and holds full numbers from CallShield (MIT) and Oros42/phone-blacklist (Unlicense). It has no prefix rules and no `+60` numbers. CC-BY-NC-SA lists are not included. Block-log and local-blocklist rows can copy a number and open the official PDRM Semak Mule page (`https://semakmule.rmp.gov.my/`); the app does not scrape that site. Numbers you block yourself stay eligible for anonymous community reports. PenipuMY rows (`source = penipumy`) do not.

## Permissions

| Permission / role | Why |
| --- | --- |
| `ROLE_CALL_SCREENING` | Required to screen calls. The home card asks for it until it is granted. |
| `READ_CONTACTS` | Used to allow saved contacts, and to keep those numbers out of uploads. |
| `READ_PHONE_STATE` | Detects ringing/off-hook → idle so the after-call prompt can run. Screening itself does not need it. |
| `POST_NOTIFICATIONS` | Shows the after-call prompt on Android 13+. |
| `REQUEST_INSTALL_PACKAGES` | Used only when you install an update downloaded from GitHub Releases. |
| `INTERNET` | Subscription fetches, PenipuMY, GitHub sync, community reports, and update checks. |
| `RECEIVE_BOOT_COMPLETED` | Restarts the periodic workers after reboot. WorkManager also persists them. |

The home screen keeps the permission card only while the role or one of those permissions is missing. After they are granted, permission management stays under Settings.

The after-call sheet is opened from the notification, which is a user tap. The app does not launch an activity from the call-state callback, so it stays within the background activity limits. The notification itself has the three actions: block as telemarketer, block as scam, or ignore. Adding a number writes `category` `telemarketer` or `scam` and marks the blocklist dirty.

## PenipuMY

Leave this off unless you have a key from [PenipuMY](https://penipu.my/api/v1/docs). The request is:

```
GET https://api.penipu.my/v1/phone?q=+60…
X-API-Key: <your key>
```

The call screen waits at most **2.5 seconds** (`PenipuPolicy.TIMEOUT_MS`). A timeout, HTTP error, or missing key allows the call when no earlier rule blocked it. Successful responses are cached on disk for 24 hours.

A live or cached response blocks, and is copied onto the personal blocklist, when any of these is true:

- `police_report_count > 0` → category `scam`
- `fraud == true` → category `scam`
- `risk.score >= threshold` (default **40**, the PenipuMY medium band) → category `scam`
- `spam == true` and none of the above → category `spam`

The note is `PenipuMY score=80` when a score is present, and the row is marked `source = penipumy`. The next call to that normalized number is blocked by the local list and does not call PenipuMY again. The number can be included in your private GitHub file. It is not included in community reports, because PenipuMY does not allow redistribution of API data. The score note stays on the phone.

PenipuMY asks developers not to embed keys in public clients. CallGuard stores the key in EncryptedSharedPreferences backed by the Android Keystore, and sends it only to `api.penipu.my`. A personal phone is still an API client: use a key you can revoke, and expect the free-tier quota.

## GitHub rule sync

Personal sync defaults to `fenix79-newbie/call-guard` on `main`, path `rules/blocklist.txt`. This repository is public, so that default is unsafe: a saved token will publish the phone's blocklist, including numbers that were never reviewed. Turn sync off or point it at a private repository you own. Community numbers for this project should be offered through an issue or pull request, not by the on-device sync.

1. Create a fine-grained personal access token whose only repository is the private repository that should hold your personal list.
2. Grant **Contents: Read and write**. CallGuard does not need any other permission.
3. In **设置 → 高级与开发者设置** (or **规则 → 同步与社区贡献 → 高级 / 开发者同步设置**), confirm owner, repository, branch (`main`), and path (`rules/blocklist.txt`).
4. Paste the token and save it. The field is cleared after save. The token is not shown again.
5. **立即检查并同步** uploads when the sanitized list hash differs from the last synced hash. An unchanged list skips the upload and does not call the API.
6. **从 GitHub 拉取规则** merges the remote file back onto this phone. An empty phone becomes a copy of the remote file, which is how you restore the list on a new device.

Before anything is uploaded, CallGuard drops numbers that are in the phone's contacts (when `READ_CONTACTS` is granted) and drops emergency numbers. The GitHub file is AdGuard-style text. Personal notes stay on the device.

```text
# CallGuard blocklist
# [scam]
+60123456789 # scam
# [spam]
+60320231888 # spam
```

`012-3456789` and `03-20231888` are stored as `+60123456789` and `+60320231888`. A line starting with `#` or `!` is a comment. `# [scam]` sets the category for the following numbers, and `+60… # scam` sets it for that line. Subscribed `.csv` files are still parsed. The same number is kept once; the later `added_at` wins, and a tie keeps the on-device row. The commit is `chore(blocklist): sync personal blocklist (N numbers)`. A missing file is created. A `409` refetches once and retries the merge.

Community reporting is separate. Turn on **允许匿名贡献拦截号码** under **规则 → 同步与社区贡献**. A self-hosted Cloudflare Worker URL can be saved in the advanced section; contacts and PenipuMY numbers are still left out. The payload is only `number`, `reason`, `client_hash`, `payload_hash`, and the UTC date. `cloudflare-worker/` is a free-tier Worker, and `.github/workflows/aggregate-rules.yml` turns `GET /export` into `rules/blocklist.txt` once a week. It does nothing until `CF_WORKER_URL` and `CF_EXPORT_TOKEN` are set. `MIN_REPORTS` defaults to 1.

The app also checks GitHub Releases on open, at most once every 24 hours, and from **检查更新** in Settings. A newer `vX.Y.Z` tag that has an `.apk` asset can be downloaded and installed on the phone. The token is sent only to `api.github.com`.

`WorkManager` schedules `GithubSyncWorker` every 7 days with a connected-network constraint. Subscription URLs refresh about once a day on the same constraint.

Subscribed files are separate from the personal blocklist. They are not uploaded to GitHub. Each subscription stores at most 200,000 numbers (`SubscriptionLimits.MAX_NUMBERS`). A larger file keeps the first 200,000 in sorted order, records `truncated` and `totalParsed` on that subscription, and the rules screen shows a short notice. A subscription may be CSV or AdGuard-style text:

```text
! comments and # comments are ignored
+60190000000
0130000000
prefix:+6011
+6018*
regex:^\+6099\d+
```

Only `https` URLs are accepted.

## Language

The in-app switch is **简体中文** (default), **English**, or **跟随系统**. `MainActivity` is an `AppCompatActivity`. The choice is applied with `AppCompatDelegate.setApplicationLocales`, so Chinese is `zh-CN` and English is `en`. An empty locale list follows the device. Strings live in `values/` (Chinese) and `values-en/`.

## Build

```bash
./gradlew testDebugUnitTest assembleDebug
```

- Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL
- `compileSdk` / `targetSdk` 35, `minSdk` 29, JDK 17
- `namespace` `com.callguard`
- `applicationId` `my.fenix.callguard`
- `versionName` `0.4.1` (`versionCode` 5)

Release builds enable R8 (`isMinifyEnabled` and `isShrinkResources`). Signing matches the train-alarm workflow: `signingConfigs.release` uses a PKCS12 keystore only when `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` are all set. When these secrets exist, `.github/workflows/build-apk.yml` builds a signed release APK, checks it with `apksigner`, and reads `versionName` / `versionCode` from `app/build.gradle.kts`:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Without the keystore secret, CI still runs `testDebugUnitTest assembleDebug` and uploads the debug APK.

## License

SPDX-License-Identifier: GPL-3.0-only

Copyright (C) 2026 fenix79-newbie. The program is released under the GNU General Public License version 3 only. See [LICENSE](LICENSE).

Bundled lists:

- `rules/blocklist.txt` — community Malaysia list. Contributions are accepted under GPL-3.0-only.
- `rules/us-europe-blocklist.txt` — CallShield data under the MIT License (Copyright (C) 2026 SysAdminDoc) and Oros42/phone-blacklist under the Unlicense. Those upstream licenses stay attached to that file. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [rules/README.md](rules/README.md).

## Tests

Unit tests cover Malaysian and international normalization, rule priority, the 3-minute repeated-call bypass, AdGuard `.txt` and CSV parsing, `+60` normalization, the dirty-hash skip, contact and PenipuMY exclusion from community upload, `payload_hash` checks, emergency numbers, the allowlist, the one-hour temporary allow, semantic version comparison, the dry-run simulator, the PenipuMY JSON parser, and the rule that a PenipuMY hit is written to the local blocklist and then blocked locally without a second lookup.
