# Integration decision — checkpoint 18
Overall task INCOMPLETE. Candidate research scope only; no application changes.

## Algorithm-first and reuse
A read-only comparison with the current project's diagnostic architecture and governing method was performed. Do not ship a second diagnostic engine, second independent backup archive implementation, parallel recovery journal, second Room instance or new periodic scheduler by default. Preserve the approved runtime rules, main application and alarm priority, and existing lifecycle, backup, recovery, registration and permission contracts. Use the existing repair controls and journal for permitted operations. Never import a laboratory test fixture into production. The synthetic witness ledger is a research prototype, not a replacement for the approved reference/invariant model or the existing operation journal.

## Candidate decisions
- Preservation-first corruption handling: highest-priority candidate. Adapt only at existing database open boundary, after reproducing real schema/migration behavior in an isolated private copy. Existing valid data, startup, first install, active alarm and permissions must remain unaffected. No auto replacement. Distinguish absent expected DB from first install. No full scan on every startup.
- Watchdog: reuse existing generation admission, retirement, read-only proof and scheduler mechanisms. Investigate event-driven recovery of the diagnostic module only. Independent worker/process lifetime and fencing are proven in the lab, but moving a live Room-owning module across process boundaries requires explicit architecture review. No automatic killing of a main application process or active alarm.
- Existing archive/restore: keep current format, limits, retention and user confirmation semantics. Borrow atomic publication and validation tests, not duplicate storage. Do not restore deleted rows or replay expired alarms.
- VACUUM INTO: optional technique only. SQLite introduced it in 3.27.0; platform API 26/27/28 includes SQLite 3.18/3.19/3.22 respectively (vendors can differ). Require a feature probe or version gate; use existing supported backup path if unavailable. Not a replacement for logical archive with attachments/settings.
- WCDB / native SQLite recover: optional separate salvage tool for damaged copies. Do not include in the application by default; no approved automatic physical repair. WCDB can recover all records in certain fixtures and lose others despite success score. Version normalization only with an independent trusted match. SQLite CLI proven on Linux, not Android native. A fully authenticated production mutation witness and sidecar preservation strategy are unverified.
- Independent semantic evidence: adapt existing operation journal for approved deterministic repairs with minimal bounded evidence; do not scan/copy the whole database on each write or store personal data in a diagnostic log. Proposed whole-database witness remains experimental.
- No AI/cloud inference or paid dependency. Do not broaden automatic repair policy.

## Licensing and resource gate
WCDB 2.1.15 Maven POM declares BSD-3-Clause, with org.jetbrains:annotations:13.0 as direct dependency; preliminary only. https://central.sonatype.com/artifact/com.tencent.wcdb/main/2.1.15
SQLite official source public domain: https://www.sqlite.org/copyright.html ; recovery extension source requires exact bundled review. No assertion that WCDB's entire native dependency graph is approved; check exact AAR/native libraries, upstream notices, transitive artifacts and release composition before distribution.
Platform version evidence: https://developer.android.com/reference/android/database/sqlite/package-summary ; https://www.sqlite.org/releaselog/3_27_0.html ; https://www.sqlite.org/lang_vacuum.html
Resource-only job inventories resolved AAR and laboratory APK bytes, hashes, ABI and native entries. Not a product APK delta, CPU, RAM, energy or physical-device result. Those remain NOT_RUN. No new library approved for inclusion.

## Remaining handoff items
Read actual resource-only results. Record known costs and select minimal candidates, with explicit rejected/deferred mechanisms. Prepare scoped private integration plan tied to actual checked product revision and existing test IDs; no modifications to app in this branch. Confirm release/device matrix and authorization boundaries. Research handoff is distinct from production acceptance.

## Checkpoint 19 selected integration package
Resource inventory completed, see RESOURCE_EVIDENCE.md. Prioritize native Android/Room protection and reuse the existing diagnostic generation/operation control. WCDB and whole-database witness remain reserve research only. No user database auto-replacement or production migration authorized. First implement and test separately using actual schema and existing contracts; no APK distribution before the project's mandatory gates and owner approval. Rollback is a code change in an isolated branch only, not reverting user data to an old snapshot. Main application unchanged.
