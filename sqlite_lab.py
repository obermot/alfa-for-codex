import hashlib, pathlib, sqlite3, subprocess, tempfile, json
CLI = str(pathlib.Path("sqlite3-lab").resolve())
def digest(p): return hashlib.sha256(p.read_bytes()).hexdigest()
def run(p, sql):
    return subprocess.run([CLI, "-batch", "-bail", str(p)], input=sql, text=True, capture_output=True, timeout=45)
def inspect(p):
    with sqlite3.connect(f"file:{p}?mode=ro", uri=True) as c:
        return (c.execute("pragma integrity_check").fetchall(), c.execute("pragma foreign_key_check").fetchall(),
                c.execute("select id,body,status from reminders order by id").fetchall(),
                c.execute("select id,reminder_id from events order by id").fetchall())
with tempfile.TemporaryDirectory() as d:
    root=pathlib.Path(d)
    original=root/"original.db"
    with sqlite3.connect(original) as c:
        c.executescript("""pragma page_size=1024; pragma secure_delete=OFF; pragma foreign_keys=ON;
        create table reminders(id integer primary key, body text not null,status text not null);
        create index idx_status on reminders(status);
        create table events(id integer primary key,reminder_id integer not null references reminders(id));""")
        c.executemany("insert into reminders values(?,?,?)", [(i,f"synthetic-{i:04d}-"+str(i)*40,"DONE" if i%3==0 else "PENDING") for i in range(1,151)])
        c.executemany("insert into events values(?,?)", [(i,i) for i in range(1,151) if i%3!=0 and i!=7])
        c.execute("delete from reminders where id=7")
        idx=c.execute("select rootpage from sqlite_master where name='idx_status'").fetchone()[0]
        leaves=c.execute("select pageno from dbstat where name='reminders' and pagetype='leaf' order by pageno").fetchall()
    expected=inspect(original)
    original_hash=digest(original)
    cases={"healthy":None,"index":(idx-1)*1024,"header":0,"table_leaf":(leaves[len(leaves)//2][0]-1)*1024}
    report=[]
    for name, offset in cases.items():
        src=root/(name+".db")
        data=bytearray(original.read_bytes())
        if offset is not None: data[offset:offset+16]=b"\0"*16
        src.write_bytes(data)
        before=digest(src)
        rec=run(src, ".recover --ignore-freelist\n")
        target=root/(name+"-recovered.db")
        imp=run(target,rec.stdout) if rec.returncode==0 and rec.stdout.strip() else None
        result={"case":name,"recover_exit":rec.returncode,"import_exit":None if imp is None else imp.returncode,"source_unchanged":digest(src)==before,"admissible":False}
        try:
            actual=inspect(target)
            result.update(integrity=actual[0],foreign_keys=actual[1],rows=len(actual[2]),events=len(actual[3]),deleted_resurrected=any(r[0]==7 for r in actual[2]),admissible=actual==expected and rec.returncode==0 and imp is not None and imp.returncode==0)
        except Exception as e:
            result["validation_error"]=str(e)
        print(json.dumps(result,ensure_ascii=False),flush=True)
        assert result["source_unchanged"] and digest(original)==original_hash
        report.append(result)
    assert report[0]["admissible"], "healthy control did not round-trip"
    assert report[1]["admissible"], "index-only damage was not repaired exactly"
    print("Safety: header/table outcomes are observations; only exact candidates can be admitted.")
