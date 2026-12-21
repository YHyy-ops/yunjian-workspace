"""Compile and run an Android instrumentation smoke test on a dedicated empty emulator."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile
from xml.etree import ElementTree

import build as b


def compile_test(tools, android, store, dest):
    src = Path('tests/native')
    with tempfile.TemporaryDirectory(dir=b.OUT) as tmp:
        root = Path(tmp)
        unsigned, aligned = root / 'test.apk', root / 'aligned.apk'
        b.run(tools / 'aapt2', 'link', '-o', unsigned, '-I', android, '--manifest', src / 'AndroidManifest.xml')
        b.compile_java([src / 'NativeSmoke.java'], [android], root / 'bin')
        b.run('jar', 'cf', root / 'test.jar', '-C', root / 'bin', '.')
        b.run(tools / 'd8', '--min-api', '29', '--lib', android, '--output', root, root / 'test.jar')
        with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_DEFLATED) as archive:
            archive.write(root / 'classes.dex', 'classes.dex')
        b.run(tools / 'zipalign', '-f', '4', unsigned, aligned)
        b.run(tools / 'apksigner', 'sign', '--ks', store, '--ks-key-alias', 'debug',
              '--ks-pass', 'pass:android', '--v4-signing-enabled', 'false', '--out', dest, aligned)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--compile', action='store_true', help='Only compile the test package')
    parser.add_argument('--execute', action='store_true', help='Only run the compiled test')
    parser.add_argument('--build-dir', type=Path, default=b.OUT)
    args = parser.parse_args()
    build = args.build_dir
    sdk = Path(os.environ['ANDROID_HOME'])
    tools = sdk / 'build-tools/35.0.0'
    version = ElementTree.parse(b.APP / 'AndroidManifest.xml').getroot().get(b.ANDROID + 'versionName')
    target = build / ('Yunjian-Workspace-' + version + '-debug.apk')
    store = build / 'debug.p12'
    test = build / 'native-ui-test.apk'
    if not store.is_file() or not target.is_file():
        raise SystemExit('Create a local debug build first: python3 tools/build.py')
    if not args.execute:
        compile_test(tools, sdk / 'platforms/android-35/android.jar', store, test)
    if args.compile:
        return
    serial = os.environ.get('ANDROID_SERIAL', 'emulator-5554')
    if not re.fullmatch(r'emulator-[0-9]+', serial):
        raise SystemExit('Use a disposable Android emulator.')
    adb = [sdk / 'platform-tools/adb', '-s', serial]

    def shell(*args):
        return subprocess.check_output([*adb, 'shell', *args], text=True).strip()

    if shell('getprop', 'ro.kernel.qemu') != '1' or int(shell('getprop', 'ro.build.version.sdk')) < 29:
        raise SystemExit('Use a disposable Android emulator with API 29 or later.')
    # No uninstall, data clearing or replacement of another installation.
    for package in (b.PACKAGE + '.debug', b.PACKAGE + '.smoke'):
        if shell('pm', 'list', 'packages', package):
            raise SystemExit('Use a fresh emulator without an existing debug or test installation.')
    for apk in (target, test):
        b.run(*adb, 'install', apk)
    cmd = [*adb, 'shell', 'am', 'instrument', '-w', b.PACKAGE + '.smoke/.NativeSmoke']
    with subprocess.Popen(cmd, stdout=subprocess.PIPE, text=True) as process:
        passed = False
        for line in process.stdout:
            print(line.strip(), flush=True)
            passed |= 'NATIVE_UI_PASS' in line
        if process.wait() or not passed:
            raise SystemExit('Native UI test failed')


if __name__ == '__main__':
    main()
