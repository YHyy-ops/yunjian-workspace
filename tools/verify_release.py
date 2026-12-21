"""Check a locally built or downloaded official APK against the public release manifest."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
CERT = 'e163f9eefb118b03c22c3260ef214447beb8716f185fcd82922f1f635badf445'
PACKAGE = 'io.github.yhyyops.yunjian'
ANDROID = '{http://schemas.android.com/apk/res/android}'


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('apk', type=Path, nargs='?', help='APK file, defaults to the published copy')
    args.add_argument('--manifest', type=Path, default=ROOT / 'updates/stable.json')
    args = args.parse_args()
    entry = json.loads(args.manifest.read_text(encoding='utf-8'))
    manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
    version = manifest.get(ANDROID + 'versionName')
    code = int(manifest.get(ANDROID + 'versionCode'))
    check(re.fullmatch(r'\d{1,4}\.\d{1,4}\.\d{1,4}', version), 'Bad version name')
    name = 'Yunjian-Workspace-' + version + '.apk'
    check(entry['versionName'] == version and entry['versionCode'] == code and
          entry['apk'] == name and code > 0, 'Update manifest does not match application version')
    check(isinstance(entry.get('repositoryDownload', False), bool), 'Bad download mode')
    for f in ('package.json', 'package-lock.json'):
        check(json.loads((ROOT / f).read_text())['version'] == version, 'Version mismatch in ' + f)
    folder = ROOT / ('downloads' if entry.get('repositoryDownload') else 'build')
    apk = args.apk or (folder / name)
    check(0 < apk.stat().st_size == entry['bytes'] < 128 * 1024 * 1024, 'Unexpected file size')
    sha = hashlib.sha256(apk.read_bytes()).hexdigest()
    check(sha == entry['sha256'], 'APK does not match SHA-256 in manifest')
    check((folder / (name + '.sha256')).read_text().split() == [sha, name], 'Bad checksum file')
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    check(sdk, 'Set ANDROID_HOME to an SDK with Build Tools 35.0.0.')
    tools = Path(sdk) / 'build-tools/35.0.0'

    def output(tool, *options):
        return subprocess.check_output([tools / tool, *options, apk], text=True)

    output('zipalign', '-c', '-P', '16', '4')
    cert = output('apksigner', 'verify', '--verbose', '--print-certs')
    check('Number of signers: 1' in cert and 'Signer #1 certificate SHA-256 digest: ' + CERT in cert,
          'Unexpected signing certificate')
    badging = output('aapt2', 'dump', 'badging')
    check(f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'" in badging,
          'Unexpected application ID or version')
    check('application-debuggable' not in badging and "minSdkVersion:'28'" in badging and
          "targetSdkVersion:'35'" in badging, 'Unexpected Android target or debug settings')
    check(re.findall(r"^uses-permission[^:]*: name='([^']+)'", badging, re.MULTILINE)
          == ['android.permission.INTERNET', 'android.permission.REQUEST_INSTALL_PACKAGES',
              'android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION'], 'Unexpected Android permissions')
    tree = subprocess.check_output([tools / 'aapt2', 'dump', 'xmltree', apk, '--file', 'AndroidManifest.xml'], text=True)
    for component, name in [('activity', 'UpdateActivity'), ('receiver', 'InstallResult')]:
        entries = re.findall(rf'E: {component} \(.*?\n((?:\s+A: .*?\n)+)', tree)
        check(any(name in entry and re.search(r'android:exported[^=]*=false', entry) for entry in entries),
              name + ' must exist and be private to this app')
    with ZipFile(apk) as z:
        check(z.testzip() is None, 'Broken APK entry')
        check({'assets/index.html', 'assets/THIRD_PARTY_LICENSES.txt', 'classes.dex',
               'AndroidManifest.xml'}.issubset(z.namelist()), 'Missing required APK content')
        check(not any(re.search(r'(?i)(?:\.(p12|jks|key|pem|keystore)$|(?:^|/)(?:\.git|\.env|store-password)(?:$|/|\.))', p)
                      for p in z.namelist()), 'Unexpected private file in APK')
    print('Verified', PACKAGE, version, code, apk.stat().st_size, 'bytes')
    print('SHA-256', sha)
    print('Signing certificate', CERT)


if __name__ == '__main__':
    main()
