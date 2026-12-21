"""Run the same integration tests against ART and Android's system classes on a test emulator."""
import os
from pathlib import Path
import sys
import tempfile
import zipfile
import build as b

sdk = Path(os.environ['ANDROID_HOME'])
tools = sdk / 'build-tools/35.0.0'
android = sdk / 'platforms/android-35/android.jar'
libs = list(b.dependencies(False))
out = b.OUT
out.mkdir(exist_ok=True)
jar = out / 'device-tests.jar'
if '--execute' not in sys.argv:
    with tempfile.TemporaryDirectory(dir=out) as folder:
        tmp = Path(folder)
        src = [p for p in (b.APP / 'java').rglob('*.java') if not p.name.endswith('Activity.java') and 'import android.' not in p.read_text()]
        b.compile_java(src + [Path('tests/CoreTests.java')], [android, *libs], tmp / 'bin')
        b.run('jar', 'cf', tmp / 'tests.jar', '-C', tmp / 'bin', '.')
        b.run(tools / 'd8', '--release', '--min-api', '28', '--lib', android,
              '--output', tmp, tmp / 'tests.jar', *libs)
        with zipfile.ZipFile(jar, 'w', compression=zipfile.ZIP_DEFLATED) as apk:
            for dex in tmp.glob('classes*.dex'):
                apk.write(dex, dex.name)
            for lib in libs:
                with zipfile.ZipFile(lib) as archive:
                    for entry in archive.namelist():
                        if entry.endswith('.properties') and entry.startswith('org/eclipse/jgit/'):
                            apk.writestr(entry, archive.read(entry))
if '--compile' not in sys.argv:
    serial = os.environ.get('ANDROID_SERIAL', 'emulator-5554')
    if not serial.startswith('emulator-'):
        sys.exit('This test runs only on an Android emulator.')
    adb = [sdk / 'platform-tools/adb', '-s', serial]
    remote = '/data/local/tmp/yj-' + b.digest(jar)[:16] + '.jar'
    b.run(*adb, 'push', jar, remote)
    b.run(*adb, 'shell', 'chmod', '444', remote)
    b.run(*adb, 'shell', 'CLASSPATH=' + remote, 'app_process', '/system/bin', b.PACKAGE + '.CoreTests', '/data/local/tmp')
