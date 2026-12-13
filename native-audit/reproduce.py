"""Reproduce one public Vosk native ABI; emit hashes, never APKs or binary artifacts."""
import argparse,collections,hashlib,json,os,pathlib,re,struct,subprocess,sys,time,urllib.error,urllib.request,zipfile

def elf_sections(data, raw=False):
    if data[:4]!=b'\x7fELF' or data[5]!=1:raise ValueError('Expected little-endian ELF')
    wide=data[4]==2
    header=struct.unpack_from('<16sHHIQQQIHHHHHH' if wide else '<16sHHIIIIIHHHHHH',data)
    start,entry_size,count,names_index=header[6],header[11],header[12],header[13]
    fmt='<IIQQQQIIQQ' if wide else '<IIIIIIIIII'
    entries=[struct.unpack_from(fmt,data,start+i*entry_size) for i in range(count)]
    strings=entries[names_index];names=data[strings[4]:strings[4]+strings[5]]
    result={}
    for section in entries:
        name=names[section[0]:].split(b'\0',1)[0].decode('ascii')
        if not name:continue
        if raw:
            result[name]=b'' if section[1]==8 else data[section[4]:section[4]+section[5]]
            continue
        result[name]={'bytes':section[5],'address':section[3],'flags':section[2],
            'sha256':None if section[1]==8 else hashlib.sha256(data[section[4]:section[4]+section[5]]).hexdigest()}
    return result

def sha(path):
    with pathlib.Path(path).open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def download_aar(spec,destination):
    attempts=[]
    for url in [spec['url'],*spec.get('mirrors',[])]:
        for attempt in range(3):
            try:
                with urllib.request.urlopen(url,timeout=60) as response,destination.open('wb') as output:
                    while block:=response.read(1024*1024):output.write(block)
                if sha(destination)!=spec['sha256']:raise ValueError('Vendor AAR checksum mismatch')
                attempts.append({'url':url,'result':'verified exact SHA256'})
                return {'url':url,'attempts':attempts}
            except urllib.error.HTTPError as error:
                attempts.append({'url':url,'status':error.code})
                if error.code not in (429,502,503,504):raise
                if attempt < 2:time.sleep(10*(attempt+1))
    raise OSError('All explicitly listed public AAR repositories returned transient errors: '+repr(attempts))
def run(args,**kw):return subprocess.run(args,check=True,**kw)
def checkout(spec,target):
    run(['git','init','--quiet',str(target)])
    run(['git','-C',str(target),'remote','add','origin',spec['url']])
    run(['git','-C',str(target),'fetch','--depth=1','origin',spec['commit']])
    run(['git','-C',str(target),'checkout','--quiet','--detach','FETCH_HEAD'])
    actual=subprocess.check_output(['git','-C',str(target),'rev-parse','HEAD'],text=True).strip()
    if actual!=spec['commit']:raise ValueError('Source pin mismatch')

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--abi',required=True,choices=['arm64-v8a','armeabi-v7a','x86_64','x86']);ap.add_argument('--work',required=True);ap.add_argument('--map-vendor-paths',action='store_true');ap.add_argument('--kaldi-full-history',action='store_true');a=ap.parse_args()
    lock=json.loads(pathlib.Path(__file__).with_name('sources.json').read_text())
    work=pathlib.Path(a.work).resolve();work.mkdir(parents=True,exist_ok=True)
    report={'abi':a.abi,'status':'NOT_RUN','source_pins':lock,'scope':'Native-library provenance comparison only; no Nezabudka code, APK, model or credential; no admission inferred from build success.'}
    try:
        aar=work/'vendor.aar'
        report['vendor_download']=download_aar(lock['vendor_aar'],aar)
        with zipfile.ZipFile(aar) as z:vendor=z.read('jni/'+a.abi+'/libvosk.so')
        report['vendor_native_sha256']=hashlib.sha256(vendor).hexdigest()
        sdk=pathlib.Path(os.environ.get('ANDROID_SDK_ROOT') or os.environ['ANDROID_HOME'])
        ndk=sdk/'ndk'/lock['ndk'];manager=sdk/'cmdline-tools/latest/bin/sdkmanager'
        if not ndk.is_dir():run([str(manager),'ndk;'+lock['ndk']])
        clang=ndk/'toolchains/llvm/prebuilt/linux-x86_64/bin/clang'
        report['compiler']={'version':subprocess.check_output([str(clang),'--version'],text=True),'sha256':sha(clang)}
        report['ndk_source_properties']=(ndk/'source.properties').read_text()
        if a.abi=='arm64-v8a':
            report['ndk_distribution_notices']=[{'path':name,'sha256':sha(ndk/name),'text':(ndk/name).read_text()}
                for name in ['NOTICE','NOTICE.toolchain'] if (ndk/name).is_file()]
            report['ndk_notice_scope']='Raw official NDK distribution notices include host tools; not all named components are linked into Vosk. No aggregate license inferred automatically.'
        source=work/'vosk';checkout(lock['vosk'],source)
        recipe=source/'android/lib/build-vosk.sh'
        if sha(recipe)!=lock['original_recipe_sha256']:raise ValueError('Upstream build recipe changed')
        text=recipe.read_text()
        helper='''
audit_checkout() {
    local url="$1" revision="$2" target="$3"
    git init --quiet "$target"
    git -C "$target" remote add origin "$url"
    if [[ "$target" == kaldi && "${VOSK_AUDIT_KALDI_FULL_HISTORY:-0}" == 1 ]]; then
        git -C "$target" fetch --no-tags origin "$revision"
    else
        git -C "$target" fetch --depth=1 origin "$revision"
    fi
    git -C "$target" checkout --quiet --detach FETCH_HEAD
    test "$(git -C "$target" rev-parse HEAD)" = "$revision"
}
'''
        # Driver-only changes: pin sources, select one ABI, bound jobs, stop on failure.
        text=text.replace('set -x\n','set -euo pipefail\nset -x\n'+helper,1)
        original='for arch in armeabi-v7a arm64-v8a x86_64 x86; do'
        if text.count(original)!=1:raise ValueError('Unexpected ABI loop')
        text=text.replace(original,'for arch in "${VOSK_AUDIT_ABI:?}"; do')
        clones={
            'git clone -b v0.3.20 --single-branch https://github.com/xianyi/OpenBLAS':('openblas','OpenBLAS'),
            'git clone -b v3.2.1  --single-branch https://github.com/alphacep/clapack':('clapack','clapack'),
            'git clone https://github.com/alphacep/openfst':('openfst','openfst'),
            'git clone -b vosk-android --single-branch https://github.com/alphacep/kaldi':('kaldi','kaldi')}
        for needle,(name,target) in clones.items():
            if text.count(needle)!=1:raise ValueError('Unexpected clone command: '+name)
            spec=lock[name];text=text.replace(needle,f'audit_checkout "{spec["url"]}" "{spec["commit"]}" "{target}"')
        text=text.replace('-j 8','-j 2')
        # Vosk's final link consumes libopenblas.a, never the unused shared library.
        # Build that static target explicitly; clang19 rejects upstream's unprototyped
        # linktest.c for the unrelated shared-library verification executable.
        text=text.replace('make -C OpenBLAS TARGET=', 'make -C OpenBLAS NO_SHARED=1 TARGET=')
        text=text.replace('make -C OpenBLAS install PREFIX=', 'make -C OpenBLAS NO_SHARED=1 install PREFIX=')
        report['driver_changes']=['pin clones','one selected ABI','bounded make jobs','fail fast','static-only OpenBLAS, matching Vosk archive linkage']
        if a.kaldi_full_history:
            report['driver_changes'].append('fetch full pinned Kaldi history for unmodified upstream generated version header')
        if a.map_vendor_paths:
            # Vendor ELF contains exactly this build prefix in __FILE__ strings.
            # Map diagnostic paths, never source code or numerical/recognition flags.
            flag='-ffile-prefix-map=${VOSK_AUDIT_SOURCE:?}=/home/shmyrev/travis/vosk-api -fno-file-reproducible'
            needle='-O3 -DFST_NO_DYNAMIC_LINKING'
            if text.count(needle)!=2:raise ValueError('Unexpected OpenFst/Kaldi flags')
            text=text.replace(needle,needle+' '+flag)
            needle='    CXX=$CXX \\\n'
            if text.count(needle)!=1:raise ValueError('Unexpected Vosk compiler argument')
            text=text.replace(needle,needle+'    EXTRA_CFLAGS="'+flag+'" \\\n')
            report['driver_changes'].append('map absolute diagnostic prefix while preserving original relative __FILE__ spellings with -fno-file-reproducible')
            probe=work/'macro-probe/src/extensions/ngram';probe.mkdir(parents=True)
            header=work/'macro-probe/src/include/fst/extensions/ngram/probe.h';header.parent.mkdir(parents=True)
            header.write_text('const char *probe_path = __FILE__;\n')
            (probe/'probe.cc').write_text('#include <fst/extensions/ngram/probe.h>\n')
            command=[str(clang.with_name('clang++')),'-E','-P','-I./../../include','probe.cc']
            prefix='-ffile-prefix-map='+str(source)+'=/home/shmyrev/travis/vosk-api'
            report['macro_path_preflight']={label:subprocess.check_output(command+flags,cwd=probe,text=True)
                for label,flags in [('original',[]),('mapping_only',[prefix]),('mapping_preserve_relative',[prefix,'-fno-file-reproducible'])]}
            if report['macro_path_preflight']['original']!=report['macro_path_preflight']['mapping_preserve_relative']:
                raise ValueError('Diagnostic path preservation preflight failed')
        report['build_tools']={'cmake':subprocess.check_output(['cmake','--version'],text=True),'make':subprocess.check_output(['make','--version'],text=True).splitlines()[0]}
        text='# Modified audit driver: source pins/one ABI/job bound/fail-fast; library sources unmodified.\n'+text
        modified=recipe.with_name('build-vosk-audit.sh');modified.write_text(text)
        report['driver_sha256']=sha(modified)
        env=dict(os.environ,ANDROID_NDK_HOME=str(ndk),VOSK_AUDIT_ABI=a.abi,VOSK_AUDIT_SOURCE=str(source),VOSK_AUDIT_KALDI_FULL_HISTORY='1' if a.kaldi_full_history else '0')
        run(['bash','-n',str(modified)])
        run(['bash',str(modified)],cwd=recipe.parent,env=env)
        result=recipe.parent/'src/main/jniLibs'/a.abi/'libvosk.so'
        report['candidate_native']={'sha256':sha(result),'bytes':result.stat().st_size}
        report['identical_to_vendor']=report['candidate_native']['sha256']==report['vendor_native_sha256']
        report['elf_sections']={'vendor':elf_sections(vendor),'candidate':elf_sections(result.read_bytes())}
        report['differing_sections']=[name for name in set(report['elf_sections']['vendor'])|set(report['elf_sections']['candidate'])
            if report['elf_sections']['vendor'].get(name)!=report['elf_sections']['candidate'].get(name)]
        report['allocated_sections_identical']=all(
            report['elf_sections']['vendor'].get(name)==report['elf_sections']['candidate'].get(name)
            for name in set(report['elf_sections']['vendor'])|set(report['elf_sections']['candidate'])
            if ((report['elf_sections']['vendor'].get(name) or {}).get('flags',0) |
                (report['elf_sections']['candidate'].get(name) or {}).get('flags',0)) & 2)
        # Public compiled strings only, not binary bytes/artifacts. Diagnose remaining
        # rodata differences without editing native output or weakening the comparison.
        vendor_strings=collections.Counter(re.findall(rb'[ -~]{4,}',elf_sections(vendor,raw=True)['.rodata']))
        candidate_strings=collections.Counter(re.findall(rb'[ -~]{4,}',elf_sections(result.read_bytes(),raw=True)['.rodata']))
        report['rodata_string_differences']={
            'vendor_only':[{'text':s.decode('ascii')[:1024],'count':n} for s,n in (vendor_strings-candidate_strings).items()][:100],
            'candidate_only':[{'text':s.decode('ascii')[:1024],'count':n} for s,n in (candidate_strings-vendor_strings).items()][:100],
            'scope':'Diagnostic printable-string multiset, at most100 entries per side, at most1024 characters per entry; not a binary equivalence assertion.'}
        report['status']='BYTE_IDENTICAL' if report['identical_to_vendor'] else 'BUILD_SUCCEEDED_BYTES_DIFFER'
        report['elf_dynamic']=subprocess.check_output(['readelf','-d',str(result)],text=True)
        report['kaldi_generated_version']=(recipe.parent/'build'/('kaldi_'+a.abi)/'kaldi/src/base/version.h').read_text()
        report['license_files']=[]
        locations=[('vosk',source,['COPYING','src/json.h']),('openblas',recipe.parent/'build'/('kaldi_'+a.abi)/'OpenBLAS',['LICENSE']),('clapack',recipe.parent/'build'/('kaldi_'+a.abi)/'clapack',['COPYING','F2CLIBS/libf2c/Notice']),('openfst',recipe.parent/'build'/('kaldi_'+a.abi)/'openfst',['COPYING']),('kaldi',recipe.parent/'build'/('kaldi_'+a.abi)/'kaldi',['COPYING'])]
        for name,directory,files in locations:
            actual=subprocess.check_output(['git','-C',str(directory),'rev-parse','HEAD'],text=True).strip()
            for namepath in files:
                f=directory/namepath
                report['license_files'].append({'component':name,'commit':actual,'path':namepath,'sha256':sha(f)})
    except Exception as error:
        report.update(status='FAILED',error=str(error))
    finally:
        print('\nVOSK_PROVENANCE_REPORT='+json.dumps(report,sort_keys=True),flush=True)
    return 1 if report['status']=='FAILED' else 0
if __name__=='__main__':sys.exit(main())
