"""Verify and prepare the isolated, source-only archive. No keys or device files."""
from pathlib import Path
import os, hashlib, re, sys, zipfile
from xml.etree import ElementTree as ET
sys.stdout.reconfigure(encoding='utf-8')
base = Path(__file__).resolve().parent
out = base / 'release/2.5'
apk = out / '韩小圈广告助手-2.5.apk'
assert hashlib.sha256(apk.read_bytes()).hexdigest() == (out/'SHA256.txt').read_text(encoding='utf-8').split()[0]
with zipfile.ZipFile(apk) as z:
    assert z.testzip() is None
    assert {'classes.dex','AndroidManifest.xml','res/xml/accessibility_service_config.xml','resources.arsc'} <= set(z.namelist())
    assert not any(s.startswith(('lib/','assets/')) for s in z.namelist())
    data = z.read('classes.dex')
    for x in (b'com.babycloud.hanju',b'192.0.2.2',b'119.29.29.29',b'adsdk.vivo.com.cn',b'maplehaze.cn',b'dmrtb.com',b'funlinkads.com',b'addAllowedApplication',b'attachAccessibilityOverlayToWindow'):
        assert x in data, x
    for x in (b'getWindows\x00',b'dispatchGesture',b'TokenRewardAd',b'frida',b'addDisallowedApplication',b'WRITE_SECURE_SETTINGS',b'HXQ_AUDIT'):
        assert x not in data,x
ns = '{http://schemas.android.com/apk/res/android}'
config = ET.parse(base/'res/xml/accessibility_service_config.xml').getroot()
assert config.get(ns+'packageNames')=='com.babycloud.hanju' and config.get(ns+'canPerformGestures')=='false'
manifest = ET.parse(base/'AndroidManifest.xml').getroot()
assert {node.get(ns+'name') for node in manifest.findall('uses-permission')} == {'android.permission.'+k for k in ('INTERNET','ACCESS_NETWORK_STATE','FOREGROUND_SERVICE','FOREGROUND_SERVICE_SPECIAL_USE')}
colors = {}
for theme in ['values/strings.xml','values-night/night.xml']:
    root = ET.parse(base/'res'/theme).getroot()
    colors.update({i.get('name'):i.text for i in root.findall('color')})
    def luminance(name):
        rgb = bytes.fromhex(colors[name][1:])
        rgb = [c/255 for c in rgb]
        return sum(k*(q/12.92 if q<=0.04045 else ((q+0.055)/1.055)**2.4) for q,k in zip(rgb,[.2126,.7152,.0722]))
    ratios=[]
    for fg,bg in [('ink','paper'),('ink','card'),('subtle','card'),('subtle','paper'),('accent','card'),('accent','wash'),('onaccent','accent'),('danger','card')]:
        a,b = sorted((luminance(fg),luminance(bg)))
        ratios.append((b+.05)/(a+.05))
    assert min(ratios) >= 4.5
    print(theme, 'minimum contrast', round(min(ratios),2))
code = base/'src/com/hxq/adskip'
src = (code/'DnsPacket.java').read_text(encoding='utf-8')
print('Active rule count:',len(set(re.findall(r'"([a-z0-9.-]+)"',src.split('private static final Set<String> ZONES')[1].split('static int ruleCount')[0]))))
source = out/'韩小圈广告助手-2.5-源码.zip'
files = [base/'AndroidManifest.xml',base/'build_v2.py',*sorted((base/'src').rglob('*.java')),*sorted((base/'res').rglob('*.xml')),*sorted((base/'res').rglob('*.webp')),*sorted((base/'tests').rglob('*.java'))]
with zipfile.ZipFile(source,'w',compression=zipfile.ZIP_DEFLATED) as z:
    for f in files:
        z.write(f,f.relative_to(base).as_posix())
    z.write(out/'使用说明.md','使用说明.md')
    z.writestr('BUILD.md','# 构建 2.5\n\nWindows / Python 3.9+ / JDK 17+ / Android SDK 平台 36 与构建工具 36.0.0。用 HXQ_SDK、HXQ_JDK 指定安装目录。\n\n执行 `python -B build_v2.py --unsigned` 进行规则测试和临时编译。正式签名时设置 HXQ_KEYSTORE 指向自己的密钥库，使用相同的密钥和库口令。设置 HXQ_STORE_PASS 或通过终端输入，执行 `python -B build_v2.py`。使用独立签名的构建需独立的应用标识或先移除旧助手。源码包排除了签名材料。\n')
with zipfile.ZipFile(source) as z:
    assert z.testzip() is None
    assert not any(f.endswith(('.keystore','.bat','.apk','.png','.log')) for f in z.namelist())
    print('Checked archive:', source.name,len(z.namelist()),'entries')
