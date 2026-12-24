# Resource evidence — checkpoint 19

Checked commit: 4ed661082cca162825188d51b2253eaf2e361101
Run: https://github.com/obermot/alfa-for-codex/actions/runs/51668269752
Job 159714001649 SUCCESS. Android regression and SQLite jobs intentionally skipped (no application/test code changes). Previous verified test SHA b3fcb7860c225cebd2ca15f335e2596368f0e57f, run 51666937183, 51/51 Android plus SQLite SUCCESS.
Artifact ID 17802535112, 2051 bytes, SHA256 9074b4e668412832f016e3597fcf64d36b49943cac02f9572715960bce857180, expires per 14-day retention. Durable selected log values below.

WCDB main-2.1.15.aar: 8519686 bytes; SHA256 752663ece1367f4336852644eb010823b968f192f15caa2e09f547ed083258fb.
Standalone debug app-debug.apk: 23304843 bytes; SHA256 e450913ba3481f4b357e064921d1b1edf3535e9c8b3de2a9e0e13f94d694b73d.

| ABI | libWCDB.so bytes | libc++_shared.so bytes | sum |
|---|---:|---:|---:|
| arm64-v8a | 4266984 | 1292896 | 5559880 |
| armeabi-v7a | 2925420 | 872872 | 3798292 |
| x86 | 4511272 | 1255116 | 5766388 |
| x86_64 | 4737456 | 1252080 | 5989536 |

Total native payload: 21114096 bytes. All entries in lab APK are stored uncompressed. Not a delta from the actual product; shared C++ runtime and ABI splits affect delta. No RAM, CPU, battery, startup, 16 KiB alignment, or actual ARM runtime evidence. AAR legal filename scan returned []; APK legal filename scan returned only three AndroidX LICENSE paths. This does not prove the absence of license text in nested artifacts or elsewhere. It is NOT a legal PASS. Do not distribute WCDB in product without full NZ-LIC-001.

Decision: no additional production dependency proposed for phase 1. WCDB and SQLite recovery are separate research/salvage candidates only. Full deployment license gate BLOCKED for any unverified component.
