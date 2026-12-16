"""Windows local build. Android SDK 36, JDK 17+ and Python 3.9+. No Gradle download."""
from pathlib import Path
import os, re, subprocess, sys, zipfile, hashlib, tempfile, shutil, getpass

BASE = Path(__file__).resolve().parent
os.chdir(BASE)
SDK = Path(os.environ.get('HXQ_SDK', 'D:/Android/Sdk'))
JDK = Path(os.environ.get('HXQ_JDK', 'C:/Program Files/Android/Android Studio/jbr')) / 'bin'
BT = SDK / 'build-tools/36.0.0'
LIB = SDK / 'platforms/android-36/android.jar'
OUT = BASE / 'release' / '2.7'
OUT.mkdir(exist_ok=True, parents=True)
TEMP = BASE / 'build-v2'
TEMP.mkdir(exist_ok=True)
os.environ.update(TMP=str(TEMP), TEMP=str(TEMP), TMPDIR=str(TEMP))
os.environ['PYTHONUTF8'] = '1'
sys.stdout.reconfigure(encoding='utf-8')

def execute(*args, env=None, quiet=False):
    result = subprocess.run(list(map(str,args)), env=env, capture_output=True)
    data = result.stdout + result.stderr
    try: msg = data.decode('utf-8')
    except UnicodeDecodeError: msg = data.decode('gb18030','replace')
    if result.returncode or not quiet:
        print(msg, end='')
    if result.returncode:
        raise SystemExit('Failed: ' + Path(args[0]).name + ' exit ' + str(result.returncode))
    return msg

def java(*args, **kwargs):
    return execute(JDK/'java.exe','-XX:-UsePerfData','-Dfile.encoding=UTF-8','-Djava.io.tmpdir='+str(TEMP),*args,**kwargs)

def javac(dest, args):
    return execute(JDK/'javac.exe','-J-XX:-UsePerfData','-J-Djava.io.tmpdir='+str(TEMP),'-encoding','UTF-8','-Xlint:-options','-d',dest,*args)

with tempfile.TemporaryDirectory(dir=TEMP) as tmp:
    tree = Path(tmp)
    for sub in ['gen','classes','dex','tests']:
        (tree / sub).mkdir()
    src = BASE / 'src/com/hxq/adskip'
    tests = sorted((BASE/'tests').glob('*.java'))
    if tests:
        javac(tree/'tests', ['--release','11',src/'DnsPacket.java',src/'AdRules.java',src/'UpdateChecker.java',*tests])
        java('-ea','-cp',tree/'tests','com.hxq.adskip.Verify')
    print('Resource + Java build')
    execute(BT/'aapt2.exe','compile','--dir','res','-o',tree/'resources.zip')
    execute(BT/'aapt2.exe','link','-o',tree/'base.apk','-I',LIB,'--manifest','AndroidManifest.xml','--java',tree/'gen',tree/'resources.zip')
    javac(tree/'classes',['--release','8','-classpath',LIB,*sorted(src.glob('*.java')),*sorted((tree/'gen').rglob('*.java'))])
    java('-cp',BT/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','29','--lib',LIB,'--output',tree/'dex',*sorted((tree/'classes').rglob('*.class')))
    with zipfile.ZipFile(tree/'base.apk','a',compression=zipfile.ZIP_DEFLATED) as apk:
        apk.write(tree/'dex/classes.dex','classes.dex')
    execute(BT/'zipalign.exe','-f','-P','16','4',tree/'base.apk',tree/'aligned.apk')
    if '--unsigned' in sys.argv:
        print('Unsigned build OK')
        sys.exit(0)
    ks = Path(os.environ.get('HXQ_KEYSTORE', BASE/'hxq.keystore'))
    signer = BT/'lib/apksigner.jar'
    password = os.environ.get('HXQ_STORE_PASS')
    if not password and ks == BASE/'hxq.keystore' and (BASE/'build.bat').is_file():
        # Backward compatibility with the original local signing script. Never print/export its contents.
        old = re.search(r'--ks-pass pass:([^\s]+)', (BASE/'build.bat').read_text(encoding='utf-8'))
        if old: password = old.group(1)
    if not password:
        if not sys.stdin.isatty(): raise SystemExit('Set HXQ_STORE_PASS before signing')
        password = getpass.getpass('Local signing key password: ')
    env = {**os.environ, 'HXQ_STORE_PASS':password}
    java('-jar',signer,'sign','--ks',ks,'--ks-pass','env:HXQ_STORE_PASS','--key-pass','env:HXQ_STORE_PASS','--v4-signing-enabled','false','--out',tree/'signed.apk',tree/'aligned.apk',env=env)
    cert = java('-jar',signer,'verify','--verbose','--print-certs',tree/'signed.apk')
    if (BASE/'韩小圈广告助手.apk').exists():
        oldcert = java('-jar',signer,'verify','--print-certs',BASE/'韩小圈广告助手.apk',quiet=True)
        def sha(s): return re.search('certificate SHA-256 digest: ([a-f0-9]{64})',s).group(1)
        if sha(oldcert) != sha(cert): raise SystemExit('Signing certificate differs from v1')
        print('Same signing certificate as v1')
    execute(BT/'zipalign.exe','-c','-P','16','4',tree/'signed.apk')
    badging = execute(BT/'aapt2.exe','dump','badging',tree/'signed.apk',quiet=True)
    if "name='com.hxq.adskip' versionCode='9' versionName='2.7'" not in badging or "targetSdkVersion:'36'" not in badging: raise SystemExit('Unexpected manifest')
    print(badging.splitlines()[0])
    result = OUT/'韩小圈广告助手-2.7.apk'
    shutil.copyfile(tree/'signed.apk',result)
    digest = hashlib.sha256(result.read_bytes()).hexdigest()
    print(result.name, result.stat().st_size, digest)
    (OUT/'SHA256.txt').write_text(digest+'  '+result.name+'\n',encoding='utf-8')
