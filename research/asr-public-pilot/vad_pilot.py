"""ASR-02: frozen paired Base vs Base+Silero; public FLEURS only. No app commands."""
import hashlib,json,math,pathlib,random,struct,subprocess,sys,tempfile,time,wave
import pilot,corpus_preflight as c,download_policy
P=pathlib.Path
VAD_REV='60cbe3094451f5bb86ecd0307c814356da24cdf6'
VAD_HASH='29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf'
VAD_FLAGS=['--vad','-vt','0.5','-vspd','250','-vsd','100','-vp','30','-vo','0.1']
N=93

def balanced(text,exclude,n=6):
    # Aim for 6+6; where impossible fill from remaining eligible distinct IDs.
    eligible=[]
    for line in text.splitlines():
        if not line.strip():continue
        r=line.strip().split('\t')
        if len(r)!=7 or not r[0].isdigit() or not r[5].isdigit():raise ValueError('unexpected TSV')
        if r[0] not in exclude and 16000<=int(r[5])<=240000 and pilot.tokens(r[3]):eligible.append((r[0],r[1],r[3],r[6]))
    eligible.sort(key=lambda r:hashlib.sha256(('public-pilot-20261224:'+r[1]).encode()).hexdigest())
    seen=set(exclude);out=[]
    for g in ('MALE','FEMALE'):
        for r in eligible:
            if sum(x[3]==g for x in out)>=n:break
            if r[3]==g and r[0] not in seen:out.append(r);seen.add(r[0])
    for r in eligible:
        if len(out)>=2*n:break
        if r[0] not in seen:out.append(r);seen.add(r[0])
    if len(out)!=2*n:raise ValueError('insufficient distinct heldout sentence IDs')
    import re
    if any(not re.fullmatch(r'[A-Za-z0-9_.-]+\.wav',r[1]) for r in out):raise ValueError('invalid filename')
    return out

def pcm(path,values):
    with wave.open(str(path),'wb') as w:
        w.setparams((1,2,16000,0,'NONE','not compressed'));w.writeframes(struct.pack('<%dh'%len(values),*values))

def variant(row,path,kind):
    with wave.open(row['path'],'rb') as w: x=struct.unpack('<%dh'%w.getnframes(),w.readframes(w.getnframes()))
    y=[0]*4000+[round(v/10) for v in x]+[0]*4000
    pcm(path,y)
    return {**row,'id':row['id']+'-quiet','kind':kind,'parent_id':row['id'],'path':str(path),'sha256':pilot.digest(path),'seconds':len(y)/16000}

def negative(lang,kind,path):
    rng=random.Random(20261224);n=32000
    if kind=='noise':x=[rng.randint(-1500,1500) for _ in range(n)]
    elif kind=='chord':x=[round(sum(600*math.sin(2*math.pi*f*i/16000) for f in (220,330,440))) for i in range(n)]
    elif kind=='burst':x=[rng.randint(-3000,3000) if 8000<=i<9200 else 0 for i in range(n)]
    else:raise ValueError(kind)
    pcm(path,x)
    return dict(id=lang+'-'+kind,lang=lang,kind='negative_new',reference='',source_file=kind,path=str(path),sha256=pilot.digest(path),seconds=n/16000)

def validate(rows,work):
    if len(rows)!=N or len({r['id'] for r in rows})!=N:raise ValueError('incomplete corpus')
    for r in rows:
        p=P(r['path']).resolve()
        if not p.is_relative_to(work.resolve()) or pilot.digest(p)!=r['sha256']:raise ValueError('audio integrity')
    for lang in pilot.LANGS:
        rr=[r for r in rows if r['lang']==lang]
        for k,n in [('original',12),('negative_original',2),('holdout',12),('negative_new',3),('quiet',2)]:
            if sum(r['kind']==k for r in rr)!=n:raise ValueError('bad group size')
        if len({r['id'] for r in rr if r['kind']=='holdout'})!=12:raise ValueError('duplicate holdout')
    return rows

def prepare(work,report):
    work.mkdir(exist_ok=True);report.mkdir(exist_ok=True)
    pilot.select_rows=c.select_rows;pilot.fleurs_file=download_policy.fleurs_file
    rows,pins=pilot.prepare(work)
    for r in rows:r['kind']='original' if r['reference'] else 'negative_original'
    for lang,locale in pilot.LANGS.items():
        exclude={r['id'].split('-',1)[1] for r in rows if r['lang']==lang and r['kind']=='original'}
        data=work/'data'/locale
        chosen=balanced((data/'test.tsv').read_text(encoding='utf-8'),exclude)
        new=pilot.extract_selected(data/'audio/test.tar.gz',chosen,work/'audio',lang)
        for r in new:r['kind']='holdout'
        rows.extend(new)
        # Two distinct quiet copies; prefer one per gender if available.
        q=[]
        for g in ('MALE','FEMALE'):
            r=next((r for r in new if r['gender']==g),None)
            if r is not None:q.append(r)
        for r in new:
            if len(q)==2:break
            if r not in q:q.append(r)
        for r in q:rows.append(variant(r,work/'audio'/(r['id']+'-quiet.wav'),'quiet'))
        print('holdout gender counts',lang,{g:sum(r['gender']==g for r in new) for g in sorted({r['gender'] for r in new})},flush=True)
        for k in ('noise','chord','burst'):rows.append(negative(lang,k,work/'audio'/(lang+'-'+k+'.wav')))
    validate(rows,work)
    (work/'vad-inputs.json').write_text(json.dumps([rows,pins],ensure_ascii=False),encoding='utf-8')
    (report/'vad-corpus.json').write_text(json.dumps({'pins':pins,'rows':[{k:v for k,v in r.items() if k!='path'} for r in rows]},ensure_ascii=False,indent=2),encoding='utf-8')
    pilot.checked(f'https://huggingface.co/ggerganov/whisper.cpp/resolve/{pilot.WHISPER}/ggml-base-q5_1.bin',work/'base.bin',pilot.MODELS['base'],100000000)
    pilot.checked(f'https://huggingface.co/ggml-org/silero-v5.1.2/resolve/{VAD_REV}/ggml-silero-v5.1.2.bin',work/'vad.bin',VAD_HASH,2000000)

def decode(cli,work,row,vad):
    if pilot.digest(P(row['path']))!=row['sha256']:raise ValueError('input altered')
    start=time.perf_counter()
    with tempfile.TemporaryDirectory() as td:
        out=P(td)/'out.json'
        cmd=[str(cli),'-m',str(work/'base.bin'),'-f',row['path'],'-l',row['lang'],'-t','2','-ng','-oj','-of',str(out.with_suffix(''))]
        if vad:cmd+=VAD_FLAGS+['-vm',str(work/'vad.bin')]
        cp=subprocess.run(cmd,capture_output=True,text=True,encoding='utf-8',check=True,timeout=90)
        # Missing JSON or invalid schema is ERROR, not empty/success.
        o=json.loads(out.read_text(encoding='utf-8'));segs=o['transcription']
        if not isinstance(segs,list) or any(not isinstance(s.get('text'),str) for s in segs):raise ValueError('invalid segments')
        hyp=' '.join(s['text'] for s in segs)
    return dict(hypothesis=hyp,cold_ms=round((time.perf_counter()-start)*1000,2),**pilot.metrics(row['reference'],hyp))

def summarize(rows):
    out={}
    for mode in ('raw','vad'):
        for lang in pilot.LANGS:
            for kind,n in [('original',12),('negative_original',2),('holdout',12),('negative_new',3),('quiet',2)]:
                group=[r for r in rows if (r['mode'],r['lang'],r['kind'])==(mode,lang,kind)];ok=[r for r in group if r['status']=='OK'];w=sum(r['words'] for r in ok);c0=sum(r['chars'] for r in ok)
                out[f'{mode}/{lang}/{kind}']=dict(expected=n,ok=len(ok),complete=len(group)==len(ok)==n,wer=sum(r['errors'] for r in ok)/w if w else None,cer=sum(r['char_errors'] for r in ok)/c0 if c0 else None,empty_spoken=sum(bool(r['reference']) and not pilot.tokens(r['hypothesis']) for r in ok),false_speech=sum(r['unexpected_speech'] for r in ok),cold_mean_ms=sum(r['cold_ms'] for r in ok)/len(ok) if ok else None)
    return out

def main():
    work=P('work').resolve();report=P('report');report.mkdir(exist_ok=True)
    if sys.argv[1:]==['--prepare']:return prepare(work,report)
    cli=P(sys.argv[1]).resolve();rows,pins=json.loads((work/'vad-inputs.json').read_text());validate(rows,work)
    if pilot.digest(work/'base.bin')!=pilot.MODELS['base'] or pilot.digest(work/'vad.bin')!=VAD_HASH:raise ValueError('model integrity')
    result={'scope':'paired public host read speech, NOT Android/command/barge-in','fleurs_revision':pilot.FLEURS,'attribution':'Google FLEURS CC BY 4.0; https://huggingface.co/datasets/google/fleurs; resampled, quiet variants','pins':pins,'whisper_commit':pilot.ENGINE,'cli_sha256':pilot.digest(cli),'base_sha256':pilot.MODELS['base'],'vad_revision':VAD_REV,'vad_sha256':VAD_HASH,'vad_flags':VAD_FLAGS,'rows':[]}
    # Pair on each input; alternate first condition deterministically to reduce order bias.
    for i,row in enumerate(rows):
        for mode in (('raw','vad') if i%2==0 else ('vad','raw')):
            r={k:v for k,v in row.items() if k!='path'};r['mode']=mode
            try:r.update(status='OK',**decode(cli,work,row,mode=='vad'))
            except Exception as e:r.update(status='ERROR',error=type(e).__name__);print(str(e)[:300],flush=True)
            result['rows'].append(r);result['summary']=summarize(result['rows']);(report/'vad-results.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print(mode,row['id'],r['status'],flush=True)
    print(json.dumps(result['summary'],indent=2));return 0 if len(result['rows'])==2*N and all(r['status']=='OK' for r in result['rows']) else 2
if __name__=='__main__':sys.exit(main())
