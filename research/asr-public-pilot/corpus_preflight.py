"""Read FLEURS literal TSV as upstream does; stage verified public inputs before compilation."""
import hashlib, json, pathlib, re, sys
import pilot, download_policy


def select_rows(text, n):
    rows = []
    for lineno, line in enumerate(text.split('\n'), 1):
        if not line.strip():
            continue
        r = line.strip().split('\t')
        if len(r) != 7 or not r[5].isdigit() or not r[0].isdigit():
            raise ValueError(f'FLEURS TSV schema line={lineno} columns={len(r)} id_numeric={bool(r and r[0].isdigit())} samples_numeric={len(r)>5 and r[5].isdigit()}')
        ident, name, raw, ref, _, samples, gender = r
        if not re.fullmatch(r'[A-Za-z0-9_.-]+\.wav', name):
            raise ValueError(f'invalid filename line={lineno}')
        if 16000 <= int(samples) <= 240000 and pilot.tokens(ref):
            rows.append((ident, name, ref, gender))
    rows.sort(key=lambda r: hashlib.sha256(('public-pilot-20261224:'+r[1]).encode()).hexdigest())
    seen, chosen = set(), []
    for r in rows:
        if r[0] in seen:
            continue
        seen.add(r[0]); chosen.append(r)
        if len(chosen) == n:
            return chosen
    raise ValueError('insufficient independent sentence IDs')


def checked_cached(url, path, expected, limit):
    if path.exists():
        if not 0 < path.stat().st_size <= limit or pilot.digest(path) != expected:
            raise ValueError('cached model integrity failure: '+path.name)
        return path
    return pilot.checked(url, path, expected, limit)


def stage(work, report):
    work.mkdir(exist_ok=True); report.mkdir(exist_ok=True)
    rows, pins = pilot.prepare(work)
    if len(rows) != 42 or len({r['id'] for r in rows}) != 42:
        raise ValueError('incomplete corpus')
    # Preserve metadata even if later model provisioning fails.
    (report/'corpus.json').write_text(json.dumps({'source_pins':pins,'rows':[{k:v for k,v in r.items() if k!='path'} for r in rows]},ensure_ascii=False,indent=2),encoding='utf-8')
    (work/'prepared.json').write_text(json.dumps([rows,pins],ensure_ascii=False),encoding='utf-8')
    for name, expected in pilot.VOSK.values():
        checked_cached('https://alphacephei.com/vosk/models/'+name+'.zip',work/(name+'.zip'),expected,100000000)
        print('verified',name,flush=True)
    for name, expected in pilot.MODELS.items():
        checked_cached(f'https://huggingface.co/ggerganov/whisper.cpp/resolve/{pilot.WHISPER}/ggml-{name}-q5_1.bin',work/(name+'.bin'),expected,100000000)
        print('verified',name,flush=True)


def prepared(work):
    rows,pins=json.loads((work/'prepared.json').read_text(encoding='utf-8'))
    if len(rows)!=42 or len({r['id'] for r in rows})!=42:
        raise ValueError('incomplete prepared corpus')
    for r in rows:
        p=pathlib.Path(r['path']).resolve()
        if not p.is_relative_to(work.resolve()) or pilot.digest(p)!=r['sha256']:
            raise ValueError('prepared audio integrity failure')
    return rows,pins

if __name__=='__main__':
    pilot.select_rows=select_rows
    pilot.fleurs_file=download_policy.fleurs_file
    if sys.argv[1:] == ['--prepare']:
        stage(pathlib.Path('work').resolve(),pathlib.Path('report'))
    else:
        # Capture original function before replacing to avoid recursive cache miss.
        original=pilot.checked
        def require_staged(url,path,expected,limit):
            if not path.exists():
                raise ValueError('missing preflight model: '+path.name)
            if not 0<path.stat().st_size<=limit or pilot.digest(path)!=expected:
                raise ValueError('preflight model integrity failure: '+path.name)
            return path
        pilot.prepare=prepared
        pilot.checked=require_staged
        sys.exit(pilot.main())
