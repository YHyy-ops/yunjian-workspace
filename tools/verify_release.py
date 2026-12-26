"""Check a locally built or downloaded official APK against the public release manifest."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
CERT = 'e163f9eefb118b03c22c3260ef214447beb8716f185fcd82922f1f635badf445'
PACKAGE = 'io.github.yhyyops.yunjian'
ANDROID = '{http://schemas.android.com/apk/res/android}'


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def same_payload(candidate, signed):
    # Offline signing uses only APK Signature Scheme v2/v3. These add no ZIP entries.
    with ZipFile(candidate) as before, ZipFile(signed) as after:
        names = sorted(before.namelist())
        check(len(names) == len(set(names)) and names == sorted(after.namelist()),
              'APK file list differs from the unsigned candidate')
        for name in names:
            a, b = before.getinfo(name), after.getinfo(name)
            check(a.file_size == b.file_size and a.compress_type == b.compress_type and
                  before.read(name) == after.read(name), 'Signed APK content differs from the unsigned candidate')


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('apk', type=Path, nargs='?', help='APK file, defaults to the published copy')
    args.add_argument('--manifest', type=Path, default=ROOT / 'updates/stable.json')
    args.add_argument('--import-signed', action='store_true',
                      help='Verify an offline-signed APK against the unsigned build before preparing release files')
    args = args.parse_args()
    if args.import_signed and (not args.apk or args.manifest != ROOT / 'updates/stable.json'):
        raise SystemExit('Use --import-signed APK with the matching unsigned file in build/')
    manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
    version = manifest.get(ANDROID + 'versionName')
    code = int(manifest.get(ANDROID + 'versionCode'))
    check(re.fullmatch(r'\d{1,4}\.\d{1,4}\.\d{1,4}', version), 'Bad version name')
    name = 'Yunjian-Workspace-' + version + '.apk'
    check(code > 0, 'Invalid version code')
    for f in ('package.json', 'package-lock.json'):
        check(json.loads((ROOT / f).read_text())['version'] == version, 'Version mismatch in ' + f)
    if args.import_signed:
        folder = ROOT / 'build'
        original = folder / (name[:-4] + '-unsigned.apk')
        check(original.is_file(), 'Missing original unsigned build')
        check(0 < args.apk.stat().st_size < 128 * 1024 * 1024, 'Unexpected file size')
        with tempfile.TemporaryDirectory(dir=folder) as tmp:
            apk = Path(tmp) / name
            apk.write_bytes(args.apk.read_bytes())
            sha = hashlib.sha256(apk.read_bytes()).hexdigest()
            verify(apk, version, code)
            same_payload(original, apk)
            dest = folder / name
            check(not dest.exists() or dest.read_bytes() == apk.read_bytes(),
                  'Another signed build already exists, preserve it before continuing')
            apk.replace(dest)
            (folder / (name + '.sha256')).write_text(f'{sha}  {name}\n')
            entry = dict(versionName=version, versionCode=code, apk=name, sha256=sha, bytes=dest.stat().st_size)
            (folder / 'latest.json').write_text(json.dumps(entry, indent=2) + '\n')
            print('Verified original content. Prepared build/latest.json locally.')
    else:
        entry = json.loads(args.manifest.read_text(encoding='utf-8'))
        check(entry['versionName'] == version and entry['versionCode'] == code and
              entry['apk'] == name, 'Update manifest does not match application version')
        check(isinstance(entry.get('repositoryDownload', False), bool), 'Bad download mode')
        folder = ROOT / ('downloads' if entry.get('repositoryDownload') else 'build')
        apk = args.apk or (folder / name)
        check(0 < apk.stat().st_size == entry['bytes'] < 128 * 1024 * 1024, 'Unexpected file size')
        sha = hashlib.sha256(apk.read_bytes()).hexdigest()
        check(sha == entry['sha256'], 'APK does not match SHA-256 in manifest')
        check((folder / (name + '.sha256')).read_text().split() == [sha, name], 'Bad checksum file')
        verify(apk, version, code)
    print('SHA-256', sha)
    print('Signing certificate', CERT)


def verify(apk, version, code):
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


if __name__ == '__main__':
    main()
