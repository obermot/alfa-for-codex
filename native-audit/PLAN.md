# Vosk native provenance experiment — 2026-12-13

Owner authorization: the Nezabudka owner explicitly supplied this repository as free compute infrastructure and instructed use of free Actions with safety requirements. This standalone experiment uses only public upstream source and a public standard Ubuntu runner. It does not check out private Nezabudka source or use its source token, create an APK, publish native binaries, change the app engine, merge a branch, send a message, or use a paid runner/service. No artifact/cache storage is requested. Four bounded ABI builds, at most two in parallel; manual dispatch on this experimental branch only. Existing default-branch workflows remain unchanged.

Question: can the exact published vosk-android0.3.75 JNI binaries be reproduced from the public release-matching recipe with explicit source pins? The proposed Kaldi/OpenFst commits are candidates, not confirmed original inputs. Build success does not mean byte identity or license admission. Every ABI records its source pins, compiler identity, recipe modifications, license-file hashes and native SHA comparison. No license gate is bypassed.

Base: alfa-for-codex main@097f7b1b38b421e9999a91f9805ab86a7bfa336b, verified before branch creation. The Nezabudka product remains frozen in its separately controlled experimental branch during an independent unit regression. Its whole-app admission remains BLOCKED until evidence actually justifies PASS. Nezabudka-2 is not accessed. No conversational model research is resumed.

The existing registered android-build.yml filename is used on the experimental branch solely to make workflow_dispatch available; its contents on this branch perform no Android application build. No automatic push/PR trigger.
