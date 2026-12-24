# Recovery engines — isolated laboratory, 2026-12-24
No Nezabudka source, user data, APKs or production branches are involved.
Two independent experiments: SQLite 3.50.4 CLI recovery and WCDB 2.1.15 Android instrumentation (API 30, x86_64).
Compare exact live rows including completed status and deleted IDs; check integrity, foreign keys, original SHA-256. Recovery score or successful exit alone never authorizes replacement.
Header/table damage may lose data. Partial recovery is a quarantined candidate, not a repair. No deployment or database replacement is implemented.
Workflow runs on pushes to this branch only. Read-only token; no secrets, no paid runners. Source: https://sqlite.org/recovery.html and https://github.com/Tencent/wcdb/wiki/Java%7CKotlin-%E6%8D%9F%E5%9D%8F%E3%80%81%E5%A4%87%E4%BB%BD%E3%80%81%E4%BF%AE%E5%A4%8D
Checkpoint 05: results pending actual CI. Prior lab checkpoint 04 remains separate. Resume: inspect the workflow run for the commit, compare actual data, record failures and reject partial candidates. Do not merge this branch.
