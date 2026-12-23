"""Public synthetic fixture capture only; no product data or private code."""
import hashlib,json,re,struct,subprocess,time,uuid,xml.etree.ElementTree as ET
from pathlib import Path
ROOT=Path(__file__).resolve().parent
PKG="org.example.observerfixture"
def run(*args,timeout=30):
    return subprocess.run(args,check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=timeout).stdout
def sha(b):return hashlib.sha256(b).hexdigest()
devices=run("adb","devices").decode().splitlines()[1:]
connected=[l.split() for l in devices if l.strip()]
assert len(connected)==1 and len(connected[0])==2 and connected[0][1]=="device"
serial=connected[0][0]
assert re.fullmatch(r"emulator-\d+",serial)
def adb(*args):return run("adb","-s",serial,*args)
assert adb("shell","getprop","ro.kernel.qemu").strip()==b"1"
assert adb("shell","getprop","sys.boot_completed").strip()==b"1"
assert adb("shell","getprop","ro.build.version.sdk").strip()==b"35"
apk=ROOT/"build"/"fixture.apk"
apk_hash=sha(apk.read_bytes())
adb("install",str(apk))
adb("shell","am","start","-W","-n",PKG+"/.MainActivity")
run_id=uuid.uuid4().hex
def foreground():
    text=adb("shell","dumpsys","activity","activities").decode(errors="replace")
    return any(PKG+"/" in l and ("mResumedActivity" in l or "topResumedActivity" in l) for l in text.splitlines())
def dump():
    path="/data/local/tmp/observer-"+uuid.uuid4().hex+".xml"
    try:
        adb("shell","uiautomator","dump",path)
        raw=adb("exec-out","cat",path)
        assert 0<len(raw)<=2_000_000
        root=ET.fromstring(raw)
        assert root.tag=="hierarchy" and len(root)==1
        nodes=list(root.iter("node"))
        assert nodes and all(n.get("package")==PKG for n in nodes)
        out={}
        for n in nodes:
            rid=n.get("resource-id","")
            if rid.startswith(PKG+":id/"):
                name=rid.split("/")[-1];assert name not in out
                out[name]=dict(n.attrib)
        assert "root" in out and "normal" in out
        return raw,out
    finally:
        adb("shell","rm","-f",path)
def capture(state):
    assert foreground()
    start=time.monotonic_ns(); before,nodes=dump()
    png=adb("exec-out","screencap","-p")
    after,nodes2=dump();end=time.monotonic_ns()
    assert foreground() and before==after
    assert 24<=len(png)<=20_000_000 and png[:8]==b"\x89PNG\r\n\x1a\n" and png[12:16]==b"IHDR"
    w,h=struct.unpack(">II",png[16:24]);assert 0<w<=4096 and 0<h<=4096
    for name in ("normal","disabled","duplicate_a","duplicate_b"):
        assert name in nodes and name in nodes2
    assert nodes["normal"]["enabled"]=="true" and nodes["disabled"]["enabled"]=="false"
    assert nodes["duplicate_a"]["text"]==nodes["duplicate_b"]["text"]=="Duplicate"
    assert "removed" not in nodes
    assert nodes["normal"]["text"]==("Probe" if state=="initial" else "Changed")
    assert ("hidden" in nodes)==(state=="changed")
    directory=ROOT/"evidence";directory.mkdir(exist_ok=True)
    for name,data in ((state+"-before.xml",before),(state+"-after.xml",after),(state+".png",png)):
        (directory/name).write_bytes(data)
    return nodes,dict(state=state,start_ns=start,end_ns=end,clock="host-monotonic",width=w,height=h,xml_before_sha256=sha(before),xml_after_sha256=sha(after),png_sha256=sha(png),nodes=nodes)
# Avoid a transient startup system window; fail without saving data if fixture not stable.
for i in range(8):
    if foreground():break
    time.sleep(1)
time.sleep(2)
nodes,first=capture("initial")
m=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",nodes["normal"]["bounds"]);assert m
x1,y1,x2,y2=map(int,m.groups());assert x2>x1 and y2>y1
x,y=(x1+x2)//2,(y1+y2)//2
adb("shell","input","tap",str(x),str(y))
time.sleep(1)
_,second=capture("changed")
report=dict(status="MEASURED_FIXTURE_ONLY",run=run_id,serial=serial,apk_sha256=apk_hash,api=35,adb_version=run("adb","version").decode(),display_size=adb("shell","wm","size").decode(),density=adb("shell","wm","density").decode(),action=dict(type="tap",x=x,y=y),captures=[first,second],coverage="UNKNOWN",optical_visibility="UNKNOWN",evidence_trust="NOT_ESTABLISHED",release_gate="NOT_RUN")
(ROOT/"evidence"/"report.json").write_text(json.dumps(report,indent=2)+"\n")
print("ANDROID_OBSERVER_SYNTHETIC_MEASURED",run_id,apk_hash)
