#!/usr/bin/env python3
"""Stage the exact signed APK and a matching manifest. Signing keys never leave the local machine."""
import argparse, hashlib, json, os, pathlib, re, shutil, subprocess, sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
DOCS = ROOT / 'docs'
SIGNER = 'a1760b75e19890ef35bd3d167504532354464f21822f9bfd92ab0dc8151f4ed6'
parser = argparse.ArgumentParser()
parser.add_argument('apk',type=pathlib.Path)
parser.add_argument('--notes',required=True)
args = parser.parse_args()
if not 0 < len(args.notes.strip()) <= 2000: parser.error('Expected 1-2000 release-note characters')
bt = pathlib.Path(os.environ['ANDROID_HOME'])/'build-tools/36.0.0'
def tool(name,*argv):
    return subprocess.check_output([str(bt/name),*argv],text=True)

s = tool('apksigner','verify','--print-certs',str(args.apk))
if re.findall(r'certificate SHA-256 digest: (\w+)',s) != [SIGNER]:
    parser.error('Unexpected signing certificate. Check the original local key, do not replace it.')
meta = tool('aapt','dump','badging',str(args.apk))
match = re.search(r"^package: name='cn.step.learn' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'",meta)
if not match or 'application-debuggable' in meta: parser.error('Expected non-debuggable StepLearn release')
code,version=match.groups()
build=(ROOT/'app/build.gradle').read_text()
if not re.search(r'\bversionCode\s+'+code+r'\b',build) or "versionName '"+version+"'" not in build:
    parser.error('APK version does not match app/build.gradle')
subprocess.run([sys.executable, str(ROOT/'checks/check-speech.py'), str(args.apk)], check=True)
data=args.apk.read_bytes()
if not 0<len(data)<=32*1024*1024: parser.error('Unexpected APK size')
manifest=DOCS/'update.json'
name='StepLearn-'+version+'.apk'
release=dict(versionCode=int(code),versionName=version,file=name,size=len(data),
             sha256=hashlib.sha256(data).hexdigest(),notes=args.notes.strip())
dest=DOCS/'downloads'/name
if manifest.exists():
    old=json.loads(manifest.read_text())
    if old['versionCode']>=int(code) and old!=release: parser.error('Increment versionCode before publishing')
    if old['versionName'] != version:
        for path in [DOCS/'index.html',ROOT/'README.md']:
            if path.exists():path.write_text(path.read_text().replace(old['versionName'],version))
if dest.exists() and dest.read_bytes()!=data: parser.error('Never overwrite an existing version')
dest.parent.mkdir(exist_ok=True)
if not dest.exists():shutil.copyfile(args.apk,dest)
manifest.write_text(json.dumps(release,ensure_ascii=False,indent=2)+'\n')
(DOCS/'downloads'/(name+'.sha256')).write_text(release['sha256']+'  '+name+'\n')
print(manifest.read_text())
