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
