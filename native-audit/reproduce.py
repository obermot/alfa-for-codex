"""Reproduce one public Vosk native ABI; emit hashes, never APKs or binary artifacts."""
import argparse,hashlib,json,os,pathlib,subprocess,sys,time,urllib.error,urllib.request,zipfile

def sha(path):
    with pathlib.Path(path).open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def run(args,**kw):return subprocess.run(args,check=True,**kw)
def checkout(spec,target):
    run(['git','init','--quiet',str(target)])
    run(['git','-C',str(target),'remote','add','origin',spec['url']])
    run(['git','-C',str(target),'fetch','--depth=1','origin',spec['commit']])
    run(['git','-C',str(target),'checkout','--quiet','--detach','FETCH_HEAD'])
    actual=subprocess.check_output(['git','-C',str(target),'rev-parse','HEAD'],text=True).strip()
    if actual!=spec['commit']:raise ValueError('Source pin mismatch')

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--abi',required=True,choices=['arm64-v8a','armeabi-v7a','x86_64','x86']);ap.add_argument('--work',required=True);a=ap.parse_args()
    lock=json.loads(pathlib.Path(__file__).with_name('sources.json').read_text())
    work=pathlib.Path(a.work).resolve();work.mkdir(parents=True,exist_ok=True)
    report={'abi':a.abi,'status':'NOT_RUN','source_pins':lock,'scope':'Native-library provenance comparison only; no Nezabudka code, APK, model or credential; no admission inferred from build success.'}
    try:
        sdk=pathlib.Path(os.environ.get('ANDROID_SDK_ROOT') or os.environ['ANDROID_HOME'])
        ndk=sdk/'ndk'/lock['ndk'];manager=sdk/'cmdline-tools/latest/bin/sdkmanager'
        if not ndk.is_dir():run([str(manager),'ndk;'+lock['ndk']])
        clang=ndk/'toolchains/llvm/prebuilt/linux-x86_64/bin/clang'
        report['compiler']={'version':subprocess.check_output([str(clang),'--version'],text=True),'sha256':sha(clang)}
        report['ndk_source_properties']=(ndk/'source.properties').read_text()
        source=work/'vosk';checkout(lock['vosk'],source)
        recipe=source/'android/lib/build-vosk.sh'
        if sha(recipe)!=lock['original_recipe_sha256']:raise ValueError('Upstream build recipe changed')
        text=recipe.read_text()
        helper='''
audit_checkout() {
    local url="$1" revision="$2" target="$3"
    git init --quiet "$target"
    git -C "$target" remote add origin "$url"
    git -C "$target" fetch --depth=1 origin "$revision"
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
        report['build_tools']={'cmake':subprocess.check_output(['cmake','--version'],text=True),'make':subprocess.check_output(['make','--version'],text=True).splitlines()[0]}
        text='# Modified audit driver: source pins/one ABI/job bound/fail-fast; library sources unmodified.\n'+text
        modified=recipe.with_name('build-vosk-audit.sh');modified.write_text(text)
        report['driver_sha256']=sha(modified)
        aar=work/'vendor.aar'
        for attempt in range(3):
            try:
                with urllib.request.urlopen(lock['vendor_aar']['url'],timeout=60) as response,aar.open('wb') as output:
                    while block:=response.read(1024*1024):output.write(block)
                break
            except urllib.error.HTTPError as error:
                if error.code not in (429,502,503,504) or attempt == 2:raise
                time.sleep(10*(attempt+1))
        if sha(aar)!=lock['vendor_aar']['sha256']:raise ValueError('Vendor AAR checksum mismatch')
        with zipfile.ZipFile(aar) as z:vendor=z.read('jni/'+a.abi+'/libvosk.so')
        report['vendor_native_sha256']=hashlib.sha256(vendor).hexdigest()
        env=dict(os.environ,ANDROID_NDK_HOME=str(ndk),VOSK_AUDIT_ABI=a.abi)
        run(['bash','-n',str(modified)])
        run(['bash',str(modified)],cwd=recipe.parent,env=env)
        result=recipe.parent/'src/main/jniLibs'/a.abi/'libvosk.so'
        report['candidate_native']={'sha256':sha(result),'bytes':result.stat().st_size}
        report['identical_to_vendor']=report['candidate_native']['sha256']==report['vendor_native_sha256']
        report['status']='BYTE_IDENTICAL' if report['identical_to_vendor'] else 'BUILD_SUCCEEDED_BYTES_DIFFER'
        report['elf_dynamic']=subprocess.check_output(['readelf','-d',str(result)],text=True)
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
