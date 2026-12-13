# Public Vosk native provenance result

Exact tested harness:890b1459e2e9bb5d4b49bf8e48c29632199b9672. [Final run49174792317](https://github.com/obermot/alfa-for-codex/actions/runs/49174792317). Public upstream source only; no application code, APK, credential, model or native-binary artifact published. Default main unchanged.

All4ABI compiled. Every ELF section matches vendor by size/address/flags/SHA256 except the non-allocated .shstrtab section-name table. All loadable code/data/constants/relocations/symbols match exactly. Full files have different SHA256; this is source/code-data correspondence, not full binary identity, Android runtime acceptance or a project license exception. Original vendor files are not modified.

| ABI | Vendor native SHA256 | Reproduced native SHA256 | Differences |
| --- | --- | --- | --- |
|arm64-v8a|`06965ebb4e5eb3a9e4a815755e178d9553392e3fe8d3d368ac46952ad3694173`|`42b4c9097661617790fba1d9ef2c05415f14e59e6220357e2f9d2157d61422e4`|.shstrtab only|
|armeabi-v7a|`a89defe2b093be392c793fd9fe21c65dd0a86818de9e42eef51b76db92549181`|`36ac0b87405f4bac93fdc61385f05df4e4277113b7121d3bf678f4a930897dda`|.shstrtab only|
|x86|`ecc56ef0a441f2bab6ff34401f4b6935576fd58e9f41d207026efabd748b3982`|`50dcadfe76ec25518b6a4ef07d91f664cc17e453df365ada25617b2d8644e273`|.shstrtab only|
|x86_64|`139c42691fae9f5a65c390c0a1311fac1fc9119be662469f32e1af6cefbe496f`|`2719c3e8e13d85341b211baf686f6c9bd756ef2b85c086800154d796532a9878`|.shstrtab only|

Source pins/compiler are in sources.json and the immutable job reports. Kaldi full history naturally regenerates5.5.1087-8b7f; diagnostic source-prefix mapping plus documented Clang-fno-file-reproducible preserves original relative spellings. Tiny own-header preflight records original/mapped/restored strings. Static-only OpenBLAS matches the original final .a linkage. No numerical/recognition source patches, expected-hash changes, binary editing or stripping were used.

Earlier failures and partial differences remain in Actions history and PLAN. Attempt6 arm32/x86_64 failed before compilation on Maven429; final attempt7 repeats all4, with exact-digest mirror fallback available. The final actual downloads used canonical Maven. A checksum mismatch/authorization error fails closed. Three transport fixture tests pass. Standard public runners only, bounded2 jobs, no artifact/cache upload or paid service.
