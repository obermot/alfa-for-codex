# Research acceptance map — checkpoint 17

Overall status: INCOMPLETE. No authorization to deploy, modify production code, auto-replace a user database, or modify canonical project requirements. This public lab contains synthetic data only. The private project requirements were consulted read-only; no private code or document content is copied here. Method: NDE-METHOD-1; reference/coverage discipline and algorithm-first runtime. Source of truth for product behavior remains in the private repository. This file tracks candidate laboratory evidence only; it does not create or replace canonical reference IDs.

## Scope and evidence

Checked lab commit: fea2470857708e95f50055b12575f499f6d0f9f0
Run: https://github.com/obermot/alfa-for-codex/actions/runs/51665068544
Android job 159703396293: 47/47 on API 30 x86_64. Linux SQLite job 159703396501: success. Status VERIFIED below is limited to the stated synthetic test property, not product acceptance.

| Candidate capability | Laboratory status | Product integration status / restriction |
|---|---|---|
| Preservation on corruption, DB.INTEGRITY | VERIFIED closed synthetic DB | NOT_RUN real schema, live sidecars, storage exhaustion |
| WCDB recovery and independent validation | VERIFIED one header damage exact; partial/stale refused | BLOCKED automated replacement of user DB is not authorized; candidate export only |
| Semantic witness, RECOVERY.SAFETY / RECOVERY.JOURNAL | VERIFIED pending/missing/stale refusal and shadow operation fixture | NOT_RUN real mutation pathways, replay/rollback handling, cost; do not write personal data into a diagnostic log |
| Backup verification, BACKUP.RESTORE | VERIFIED synthetic immutable publication and WAL snapshot | NOT_RUN existing archive/receipt/retention compatibility; no auto import or restore |
| Worker/controller recovery | VERIFIED actual process deaths and scheduler restart in lab | NOT_RUN real diagnostic runtime, active alarm priority, cancellation and UI |
| Algorithm-first | VERIFIED lab uses local deterministic SQLite, WCDB, Java and Android APIs; no AI inference/cloud dependency | NOT_RUN review actual integration and resource budget |
| Existing 11 diagnostic rules | NOT_RUN on production; preservation experiments cover a subset of failure properties only | Do not add checks or broaden allowed repair semantics |
| Schedule IDs, future registrations, no-replay, permissions, storage | NOT_RUN production or physical device | Do not alter the existing approved repair routes |
| License gate | NOT_RUN full direct/transitive APK inventory and legal notices | BLOCKED inclusion until verified |
| Actual Android hardware, target SDK, min API, power cut | NOT_RUN | Emulator evidence not device acceptance |
| Acceptance by owner | NOT_RUN | separate from PASS |

## Finish line for research handoff (not production acceptance)

1. Confirm integrated positive/negative tests and journal interruption at actual SQLite transaction boundaries; retain all negative evidence.
2. Compare against the actual current diagnostic boundary and existing scheduler, Room, backup and recovery journals read-only. Prefer reuse; propose minimum integration, no change to current behavior and no automatic database replacement.
3. Verify dependency/license eligibility, estimate or measure overhead and define device matrix; reject unjustified dependencies. No claim of compatibility from synthetic tests.
4. Deliver candidate source, exact checked SHA, evidence, risks, regression matrix, allowed/blocked actions and rollback plan for the existing executor. Any extension of automatic recovery authority requires owner decision. Mark research package complete only for its explicit scope, with unresolved product requirements visible.

## Next batch

Four real process-death tests at PREPARED, IN_TRANSACTION, COMMITTED and RESOLVED using existing non-exported fault service, a real synthetic Room database, a separately prepared shadow digest and a worker-owned exclusive lease. Pending witness must block recovery, healthy source reconciled only with independently predicted before/after state. No arbitrary damaged data resolution. Expected 51 tests. Test only, not a new product feature. Follow-up: inspect actual job logs. No extra job for document-only changes.

## Checkpoint 18 evidence update
Checked source commit b3fcb7860c225cebd2ca15f335e2596368f0e57f; run https://github.com/obermot/alfa-for-codex/actions/runs/51666937183 ; Android job 159709586728 51/51, SQLite 159709587234 success. Real process death during witness PREPARED and IN_TRANSACTION reconciled before state; COMMITTED and RESOLVED reconciled after state. This is verified for the synthetic transaction, not every product mutation. No application changes. Separate resource-only job scheduled by this checkpoint; application and test source unchanged, no redundant regression run.

## Checkpoint 19 resource results
VERIFIED resource archive sizes only, see RESOURCE_EVIDENCE.md. License gate remains BLOCKED for new library inclusion, so no new dependency is selected for first integration. Runtime measurements and product regression remain NOT_RUN. Research evidence package delivered as candidate, not product acceptance. No claim of full NDE compliance or production readiness.

# Checkpoint 21 — public compatibility extension, not private schema evidence
Overall task INCOMPLETE. Owner clarified free Alpha compute need not be economized by reducing required tests; existing compute policy still forbids private source/data/log publication and unauthorized paid/private heavy compute. Private actual-schema pilot remains NOT_RUN at de292b3021574aac8a2068222d1b84f968f751f9. Do not move it into Alpha. Public lab adds independently invented EvolutionRoom schema (three unrelated synthetic tables, no private content), migration chain 1→5, guarded legacy migration 8 combinations, repeat open, fresh/valid empty, unsupported future version, and header damage after migration. Four new tests; API30 expected 55 total. API26 and API36 targeted PreservationTest + ClosedGateTest + EvolutionRoomTest expected 13 each; actual counts must be confirmed in logs. Matrix fail-fast false. API36 runtime with targetSdk30/compileSdk35 is NOT targetSdk36 or 16KiB device compatibility. No new library or product APK. No claim of private application compatibility. Next inspect individual matrix results, correct real failures and preserve evidence. Public free standard runners only.

# Checkpoint 22 — run 51670671023 checked ea71dcf6a6dcdbd333757df07dd1f11ffc2b4364
Overall task INCOMPLETE. SQLite job 159721972781 SUCCESS; Android API26 job 159721973253 13/13, API30 job 159721973097 55/55, API36 job 159721973107 13/13. All 24 migration combinations logged exact=true. Lab targetSdk30, no actual application compatibility or physical device inference. Private schema pilot remains NOT_RUN; current local environment reconfirmed Java/kotlinc but no gradle/adb/sdkmanager/emulator and no DNS resolution for dependency hosts. Do not publish private sources. New batch: public lab targets/compiles SDK36 with AGP8.13.2 and Gradle8.13; use Android-supported toolchain (https://developer.android.com/build/releases/agp-8-13-0-release-notes). Full suites on API30 and API36; API26 targeted preservation/migration and supervisor tests (exclude VACUUM INTO, not supported stock API26). Add worker-owned OS file lease across critical work in addition to controller admission; busy worker lease refuses work, charged attempt remains, no overlapping repair; no forced stop of main app. Add two tests foreign lock refusal and lock held during hang/released after confirmed termination. Expected 57 each API30/36 and 25 API26, total 139; actual counts/CI status not yet known. Remove normal worker binder death recipient on attempt cleanup; full connection race audit and real production adaptation still NOT_RUN. Android background quotas may defer jobs; fixed time never guaranteed (https://developer.android.com/about/versions/16/behavior-changes-all). Only lab changes. Next inspect exact jobs. No deployment.

# Checkpoint 25 — protected actual schema host run 51673616498
Overall task INCOMPLETE. Private checked SHA 746b7954fa1ed94a4c52f379dd553f419c77c87c. Job 159731757318 SUCCESS, exact 13/13 identities, zero failed/errors/skipped; pilot 7/7, existing contract 6/6. Read-only public seed admitted independently, private revision verified, no APK generated, only encrypted artifact. This is Robolectric/native SQLite SDK28, NOT physical or emulator instrumentation of product. Baseline header test is observation only; exact default behavior is not asserted by it, do not infer from pass. Previous public target36 failure Android16 two autonomous job restarts not observed within 120s; worker orphan exit confirmed in logs. Android Developers documents JobScheduler deferral and pending reasons history (https://developer.android.com/about/versions/16/behavior-changes-all). Add pending-reason and history diagnostics, system scheduler logs on failure, start/stop markers, and independent event-driven recovery test with persistent attempts and both OS leases. Original 120s assertions unchanged. Event fallback test is a separate property, no force-run or disabled quota. If OS wins race before event, test rejects as unsuitable evidence rather than falsely claiming fallback. Expected 58/58 API30/36 and 26 API26; actual results pending. Public synthetic logs only. Path filter prevents private host doc/workflow-only pushes from triggering redundant laboratory runs. No production changes.
