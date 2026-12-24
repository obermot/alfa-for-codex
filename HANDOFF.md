# Checkpoint 06 — results and resume
Base experiment: 348bc2447e612299c5355e528ae35c10e204eb17; run https://github.com/obermot/alfa-for-codex/actions/runs/51647699396.
SQLite job 159645658095 SUCCESS: official SQLite 3.50.4 compiled and tested.
Healthy control, damaged index and zeroed first 16 header bytes: exact 149 reminder rows, 99 event rows, no foreign-key violations, deleted id 7 absent, source SHA-256 unchanged.
Damaged table leaf: 141/149 reminders, 99/99 events, six FK violations, integrity_check ok, source unchanged. Candidate rejected. Never accept on integrity_check or exit status alone.
WCDB job 159645657660 FAILURE: Maven dependencies resolved; test APK built; API 30 emulator booted; three tests failed at fixture setup with SQLiteException: Queries can be performed using SQLiteDatabase query or rawQuery methods only. Likely offending fixture statement PRAGMA secure_delete=OFF executed via execSQL; change to evaluated rawQuery, assert result. Add header/no material case and emit RECOVERY_LAB logcat before emulator shutdown. No WCDB recovery result confirmed yet.
Next: read rerun logs and distinguish infrastructure, fixture and library failures. Confirm exact content, references, no deleted IDs, and preserve damaged original. Evaluate Room schema compatibility separately; do not modify production code or automatically install recovered copies. No production files on this branch.

# Checkpoint 07 — verified from actual CI logs
Run 51648322299, commit ddd11024c747776386ab54375c110bd4e10daf00, WCDB job 159647742135:
- Four Android instrumentation tests completed; Gradle BUILD SUCCESSFUL. Workflow incorrectly failed after tests because the emulator action ran each script line in a fresh shell and result variable was lost. Fix: separate bash script invoked on a single line.
- index-no-material: score=1.0 exact=true
- index-material: score=1.0 exact=true
- header-material: score=1.0 exact=true
- header-no-material: score=-1.0 exact=false WCDBNormalException
- Source/preserved-image assertions passed in all cases. No user data. Exact comparison was data rows and FK/integrity, not Room schema yet.
- SQLite rerun job 159647742763 SUCCESS.
Next experiment adds a wholly synthetic Room 2.8.1 version-5 database, schema SQL, user_version, room identity, autoincrement sequence, exact rows, Room reopen, stale material after deletion/status change/addition, damaged table leaf and observation of default corruption handling. These are not the production schema or files. Results pending.
Design decision: staged recovery on isolated copy; do not select a production engine yet. SQLite CLI is Linux only so far. Default AndroidX corruption callback can delete corrupt DB; inspect and test a preservation-first callback before enabling any engine. https://developer.android.com/reference/androidx/sqlite/db/SupportSQLiteOpenHelper.Callback

# Checkpoint 08 — CI run 51650845552, commit 11e485127199a834799e8150541ba20ddfa676e4
Both jobs SUCCESS; Android job 159656195377 finished 8 tests. WCDB simple DB results repeated. Room header-current score=1.0 exact_schema_and_rows=false; table-leaf score=1.0 exact=false; header-stale score=0.8571428571428571 exact=false. Prior room_open=false was a NOT RUN default when exact=false, not proof that Room rejected the candidate. Default Room handler opened a new empty DB (0 rows), original image changed. Confirmed on synthetic Room 2.8.1 API 30 only. No production incident attributed.
Next run: compare per-category (rows, schema SQL, user_version, room identity, sequence) and independently test reopening even mismatched candidates on a disposable copy. Add preservation-first Factory (delegate lifecycle callbacks, replace onCorruption, explicitly disallow data loss on recovery) and five Android tests, including healthy TRUNCATE/WAL and repeated attempts on damaged header/table. Closed WAL only, not active WAL or concurrent processes. Never merge or deploy. https://developer.android.com/reference/androidx/sqlite/db/SupportSQLiteOpenHelper.Configuration
