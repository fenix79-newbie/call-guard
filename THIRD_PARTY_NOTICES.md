# Third-party notices

SPDX-License-Identifier: GPL-3.0-only

Copyright (C) 2026 fenix79-newbie

The CallGuard **program** (application source, the aggregator script, and project docs written for CallGuard) is licensed under the GNU General Public License version 3 only. See [LICENSE](LICENSE).

The **number lists** below are data. They keep the upstream license named here. Bundling them in this repository does not relicense them as GPL-3.0.

## Compatibility with GPL-3.0

- **MIT** is compatible with GPL-3.0. MIT material may be included in a GPL-3.0 project. The MIT copyright and permission notice must stay with that material. People who take only that file may still follow the MIT License.
- **The Unlicense** is a public-domain dedication. Public-domain material may be included in a GPL-3.0 project. The Unlicense dedication stays with that material.
- **US government public data** (FCC unwanted-call complaints and FTC Do Not Call complaints, as carried by CallShield) is not subject to US copyright. It is included on that basis.
- **CC BY-NC-SA is not compatible with GPL-3.0.** The non-commercial term cannot be satisfied by a GPL-3.0 distribution. CallGuard does not include CC-BY-NC-SA lists. CallShield evidence from saracroche, and non-redistributable feeds (PhoneBlock, Nomorobo, ToastedSpam), are excluded from `rules/us-europe-blocklist.txt`.

## rules/us-europe-blocklist.txt

Optional list. Off by default in the app. Full E.164 numbers only. No Malaysian numbers and no area-code prefixes.

1. CallShield spam number database, version 68 (updated 2026-11-16)  
   <https://github.com/SysAdminDoc/CallShield>  
   Project license: MIT License. Copyright (C) 2026 SysAdminDoc.  
   Numbers kept from that database have evidence under "US government public data" and/or "CallShield database terms" (`fcc_complaints`, `ftc_complaints`, `github_database`, `maintainer_review`). The MIT notice is copied in the file header.

2. Oros42/phone-blacklist `blacklist.csv`  
   <https://github.com/Oros42/phone-blacklist>  
   License: Unlicense (public domain).  
   Only full European numbers were kept. Short codes and non-European numbers were left out.

## rules/blocklist.txt

Community Malaysia list maintained in this repository. New contributions are accepted under GPL-3.0-only, as part of CallGuard. Do not add numbers taken from PenipuMY. See [CONTRIBUTING.md](CONTRIBUTING.md).

Bank Negara Malaysia's public consumer-alert pages, checked on 2026-11-30, did not provide telephone numbers that could be copied. The legacy API `https://api.bnm.gov.my/public/consumer-alert` returned 404. No BNM phone numbers were added.
