"""ASR-01 environment repair: only dataset transport, not selection or scoring."""
import hashlib, json, pathlib, subprocess
import pilot

MAX_AUDIO_ARCHIVE = 1_500_000_000
MAX_TSV = 2_000_000

def checked_size(meta, path):
    lfs = meta.get('lfs')
    size = lfs.get('size') if isinstance(lfs, dict) else meta.get('size')
    cap = MAX_AUDIO_ARCHIVE if path.endswith('/audio/test.tar.gz') else MAX_TSV
    if type(size) is not int or not 0 < size <= cap:
        raise ValueError('metadata size outside budget: ' + path)
    if 'size' in meta and meta['size'] != size:
        raise ValueError('inconsistent metadata size: ' + path)
    return size

def download_exact(url, path, size):
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(['curl','--fail','--location','--silent','--show-error','--retry','2','--connect-timeout','15','--max-time','600','--max-filesize',str(size),url,'-o',str(path)], check=True)
    if path.stat().st_size != size:
        raise ValueError('download size mismatch: ' + path.name)

def fleurs_file(path, work):
    parent = path.rsplit('/',1)[0]
    meta = work / (path.replace('/','_') + '.meta.json')
    pilot.get(f'https://huggingface.co/api/datasets/google/fleurs/tree/{pilot.FLEURS}/{parent}', meta, 2000000)
    entries = [x for x in json.loads(meta.read_text()) if x['path'] == path]
    if len(entries) != 1:
        raise ValueError('missing or duplicate metadata: ' + path)
    m = entries[0]
    size = checked_size(m, path)
    local = work / path
    download_exact(f'https://huggingface.co/datasets/google/fleurs/resolve/{pilot.FLEURS}/{path}', local, size)
    if local.stat().st_size != size:
        raise ValueError('download size mismatch: ' + path)
    actual = pilot.digest(local)
    if m.get('lfs'):
        if actual != m['lfs']['oid']:
            raise ValueError('LFS hash ' + path)
    else:
        h = hashlib.sha1(); h.update(f'blob {size}\0'.encode()); h.update(local.read_bytes())
        if h.hexdigest() != m['oid']:
            raise ValueError('git hash ' + path)
    return local, {'path':path,'sha256':actual,'bytes':size,'upstream':(m.get('lfs') or {}).get('oid',m['oid'])}

if __name__ == '__main__':
    import sys
    # Child Vosk processes invoke the original pilot.py directly; transport is only in parent.
    pilot.fleurs_file = fleurs_file
    sys.exit(pilot.main())
