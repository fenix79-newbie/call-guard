# 规则文件

程序许可证是 GPL-3.0-only。这里的号码清单保留各自的许可证，说明见仓库根目录的 [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)。

| 文件 | 应用中的名称 | 默认 | 许可证 |
| --- | --- | --- | --- |
| `blocklist.txt` | Malaysia Blocklist | 开启 | 社区贡献，按 GPL-3.0-only 接收 |
| `us-europe-blocklist.txt` | US/Europe Blocklist | 关闭 | CallShield 为 MIT；Oros42/phone-blacklist 为 Unlicense |

两份名单不要合并。US/Europe 只收录完整号码，不含 `+60`，也没有 `prefix:` 行，因此不会整段拦截马来西亚区号。未使用 CC-BY-NC-SA 数据。

提交马来西亚号码的格式见 [CONTRIBUTING.md](../CONTRIBUTING.md)。

## English

The program is GPL-3.0-only. These data files keep their own licenses (MIT and Unlicense for the US/Europe list; GPL-3.0-only for community additions to the Malaysia list). MIT and the Unlicense can be bundled with GPL-3.0 code without relicensing the lists. CC-BY-NC-SA is not compatible and is not included.
