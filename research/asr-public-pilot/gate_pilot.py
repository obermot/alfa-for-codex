"""ASR-03 development: standalone Silero admission, no waveform cropping or ASR."""
import hashlib,json,pathlib,re,struct,subprocess,sys,tempfile,time,wave
import pilot,vad_pilot as v
P=pathlib.Path
LOCK='3343031014835dfa0361677e3364a1546e859eaa842d09262a5b7c304c19b41c'
MODES={'default':('0.5','250',False),'sensitive':('0.35','120',False),'gain':('0.5','250',True)}

def fingerprint(rows):
    return hashlib.sha256(''.join(f"{r['id']}\t{r['sha256']}\n" for r in sorted(rows,key=lambda r:r['id'])).encode()).hexdigest()

def amplify(src,dst):
    with wave.open(str(src),'rb') as w:
        if (w.getnchannels(),w.getsampwidth(),w.getframerate())!=(1,2,16000):raise ValueError('PCM format')
        x=struct.unpack('<%dh'%w.getnframes(),w.readframes(w.getnframes()))
    peak=max(map(abs,x),default=0)
    gain=max(1.,min(10.,8192/peak)) if peak else 1.
    y=[round(a*gain) for a in x];v.pcm(dst,y)
    return gain

def parse_segments(s):
    heads=re.findall(r'^Detected (\d+) speech segments:$',s,re.M)
    if len(heads)!=1:raise ValueError('missing/ambiguous VAD result')
    n=int(heads[0]);m=re.findall(r'^Speech segment (\d+): start = (\d+(?:\.\d+)?), end = (\d+(?:\.\d+)?)$',s,re.M)
    if len(m)!=n:raise ValueError('incomplete segment list')
    spans=[]
    for i,(k,a,b) in enumerate(m):
        a,b=float(a),float(b)
        if int(k)!=i or not 0<=a<b:raise ValueError('invalid segment')
        spans.append([a,b])
    return spans

def gate(cli,work,row,mode):
    src=P(row['path']);threshold,min_ms,boost=MODES[mode]
    if pilot.digest(src)!=row['sha256']:raise ValueError('input altered')
    start=time.perf_counter()
    with tempfile.TemporaryDirectory() as td:
        inp=src;gain=1.
        if boost:inp=P(td)/'vad.wav';gain=amplify(src,inp)
        cmd=[str(cli),'-f',str(inp),'-vm',str(work/'vad.bin'),'-t','2','-vt',threshold,'-vspd',min_ms,'-vsd','100','-vp','30','-vo','0.1','-np']
        cp=subprocess.run(cmd,capture_output=True,text=True,encoding='utf-8',check=True,timeout=30)
        spans=parse_segments(cp.stdout)
    return dict(admit=bool(spans),segments_cs=spans,gain=gain,cold_ms=round((time.perf_counter()-start)*1000,2))

def summary(rows):
    out={}
    for mode in MODES:
        for kind in ('original','holdout','quiet','negative_original','negative_new'):
            a=[r for r in rows if r['mode']==mode and r['kind']==kind];ok=[r for r in a if r['status']=='OK']
            out[mode+'/'+kind]=dict(total=len(a),ok=len(ok),admitted=sum(r['admit'] for r in ok),rejected=sum(not r['admit'] for r in ok))
    return out

def main():
    work=P('work').resolve();report=P('report');report.mkdir(exist_ok=True)
    if sys.argv[1:]==['--prepare']:
        v.prepare(work,report)
        rows,_=json.loads((work/'vad-inputs.json').read_text())
        if fingerprint(rows)!=LOCK:raise ValueError('corpus differs from ASR02')
        return 0
    cli=P(sys.argv[1]).resolve();rows,pins=json.loads((work/'vad-inputs.json').read_text());v.validate(rows,work)
    if fingerprint(rows)!=LOCK or pilot.digest(work/'vad.bin')!=v.VAD_HASH:raise ValueError('input lock mismatch')
    result=dict(scope='development gate-only detection, NOT ASR, AEC or Android',input_lock=LOCK,pins=pins,cli_sha256=pilot.digest(cli),vad_sha256=v.VAD_HASH,modes=MODES,rows=[])
    for row in rows:
        for mode in MODES:
            r={k:row[k] for k in ('id','lang','kind','sha256')};r['mode']=mode
            try:r.update(status='OK',**gate(cli,work,row,mode))
            except Exception as e:r.update(status='ERROR',error=type(e).__name__);print(str(e)[:200],flush=True)
            result['rows'].append(r);result['summary']=summary(result['rows']);(report/'gate-results.json').write_text(json.dumps(result,indent=2)+'\n');print(mode,row['id'],r['status'],flush=True)
    print(json.dumps(result['summary'],indent=2));return 0 if len(result['rows'])==279 and all(r['status']=='OK' for r in result['rows']) else 2
if __name__=='__main__':sys.exit(main())
