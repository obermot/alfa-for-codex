"""Public-only neural TTS host smoke; no inference about human intelligibility or Android."""
import hashlib,json,pathlib,subprocess,time,wave,struct,math,sys,resource
P=pathlib.Path
REV='929396f9d01ab9078f9c29ef519c25d9d4940258'
REV_BY_LANG={'ru':'cf910fb59f1d79ab3b625a63993a108751c6c25d','uk':REV,'en':REV}
RUN_LANGS=('ru','uk')
VOICES={'ru':('ru/ru_RU/denis/medium','ru_RU-denis-medium','cc0'),'uk':('uk/uk_UA/lada/x_low','uk_UA-lada-x_low','apache 2.0'),'en':('en/en_US/kristin/medium','en_US-kristin-medium','public domain')}
TEXT={
'ru':['Напоминание сохранено.','Напомню через одну минуту.','В пятницу, 15 января, в 08:30.','Не удаляю памятку.','Вы имели в виду 15 или 51?','Открой настройки. Чтобы вернуться, скажи «назад».'],
'uk':['Нагадування збережено.','Нагадаю через одну хвилину.','У п’ятницю, 15 січня, о 08:30.','Не видаляю пам’ятку.','Ви мали на увазі 15 чи 51?','Відкрий налаштування. Щоб повернутися, скажи «назад».'],
'en':['Reminder saved.','I will remind you in one minute.','Friday, January 15, at 8:30 a.m.','I will not delete the note.','Did you mean 15 or 51?','Open settings. To return, say back.']}

def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def get(url,p,limit):
    p.parent.mkdir(parents=True,exist_ok=True)
    subprocess.run(['curl','--fail','--location','--silent','--show-error','--retry','1','--connect-timeout','15','--max-time','240','--max-filesize',str(limit),url,'-o',str(p)],check=True)
    if not 0<p.stat().st_size<=limit:raise ValueError('download length')

def verify(p,m,limit):
    n=p.stat().st_size;lfs=m.get('lfs');size=lfs['size'] if lfs else m['size']
    if type(size)!=int or n!=size or n>limit or n<=0:raise ValueError('size mismatch')
    if lfs:
        if sha(p)!=lfs['oid']:raise ValueError('LFS hash mismatch')
    else:
        if hashlib.sha1(f'blob {n}\0'.encode()+p.read_bytes()).hexdigest()!=m['oid']:raise ValueError('Git hash mismatch')
    return dict(bytes=n,sha256=sha(p))

def card_ok(lang,text):
    t=text.lower();tag=VOICES[lang][2]
    if tag not in t:return False
    if lang=='ru' and 'rdh' not in t:return False
    if lang in ('uk','en') and 'scratch' not in t:return False
    if any(s in t for s in ('non-commercial','noncommercial','lessac','ryan')):return False
    return True

def prepare(lang,work,report):
    base,name,license_hint=VOICES[lang];rev=REV_BY_LANG[lang];d=work/lang;d.mkdir(parents=True,exist_ok=True)
    get(f'https://huggingface.co/api/models/rhasspy/piper-voices/tree/{rev}/{base}',d/'metadata.json',1000000)
    entries={m['path']:m for m in json.loads((d/'metadata.json').read_text())}
    info={}
    for filename,limit in [('MODEL_CARD',100000), (name+'.onnx.json',200000), (name+'.onnx',100000000)]:
        key=base+'/'+filename;m=entries[key];size=(m.get('lfs') or m)['size']
        if type(size)!=int or not 0<size<=limit:raise ValueError('metadata size')
        p=d/filename;get(f'https://huggingface.co/rhasspy/piper-voices/resolve/{rev}/{key}',p,limit);info[filename]=verify(p,m,limit)
        if filename=='MODEL_CARD':
            card=p.read_text(encoding='utf-8');(report/(lang+'-MODEL_CARD.txt')).write_text(card,encoding='utf-8')
            if not card_ok(lang,card):raise ValueError('model card requires manual review')
    cfg=json.loads((d/(name+'.onnx.json')).read_text());espeak=cfg.get('espeak',{}).get('voice','')
    if espeak.split('-')[0]!=lang:raise ValueError('phonemizer language mismatch')
    return d/(name+'.onnx'),info

def wav_metrics(p):
    with wave.open(str(p),'rb') as w:
        n=w.getnframes();rate=w.getframerate();raw=w.readframes(n)
        if w.getnchannels()!=1 or w.getsampwidth()!=2 or not 8000<=rate<=48000 or not 0<n<=60*rate or len(raw)!=n*2:raise ValueError('invalid PCM')
    samples=struct.unpack('<%dh'%n,raw);peak=max(abs(v) for v in samples);rms=math.sqrt(sum(v*v for v in samples)/n)
    if not peak or rms<1:raise ValueError('silent output')
    return dict(sample_rate=rate,frames=n,seconds=n/rate,peak=peak,rms=rms,clipped=sum(v>=32767 or v<=-32768 for v in samples),sha256=sha(p))

def worker(lang,model,report):
    from piper_tts import PiperVoice
    start=time.perf_counter();voice=PiperVoice.load(model,use_cuda=False);load_ms=(time.perf_counter()-start)*1000
    rows=[]
    for i,text in enumerate(TEXT[lang]):
        p=report/f'{lang}-{i+1:02d}.wav';start=time.perf_counter()
        with wave.open(str(p),'wb') as w:voice.synthesize_wav(text,w)
        dt=time.perf_counter()-start;m=wav_metrics(p);rows.append(dict(id=p.stem,text=text,generation_ms=dt*1000,rtf=dt/m['seconds'],**m))
    return dict(lang=lang,load_ms=load_ms,peak_rss_kib=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,rows=rows)

def main():
    if len(sys.argv)>1 and sys.argv[1]=='--worker':
        print(json.dumps(worker(sys.argv[2],P(sys.argv[3]),P(sys.argv[4])),ensure_ascii=False));return 0
    work=P('tts-work');report=P('report');report.mkdir(exist_ok=True);result=dict(scope='host synthetic public text; no subjective or Android quality conclusion',revisions={l:REV_BY_LANG[l] for l in RUN_LANGS},engine='piper-tts 1.9.2',voices=[])
    for lang in RUN_LANGS:
        entry=dict(lang=lang,voice=VOICES[lang][1],revision=REV_BY_LANG[lang]);result['voices'].append(entry)
        try:
            model,info=prepare(lang,work,report);entry['files']=info
            cp=subprocess.run([sys.executable,__file__,'--worker',lang,str(model),str(report)],capture_output=True,text=True,encoding='utf-8',check=True,timeout=180);entry.update(status='OK',**{k:v for k,v in json.loads(cp.stdout).items() if k!='lang'})
        except Exception as e:entry.update(status='ERROR',error=str(e)[:500]);print(lang,entry['error'],flush=True)
        (report/'tts-results.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(result,ensure_ascii=False,indent=2));return 0 if all(r['status']=='OK' and len(r['rows'])==6 for r in result['voices']) else 2
if __name__=='__main__':sys.exit(main())
