"""Build the Android package using the official SDK command-line tools."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.request
from xml.etree import ElementTree
import zipfile

ROOT = Path(__file__).resolve().parents[1]
os.chdir(ROOT)
APP = Path('app/src/main')
OUT = Path('build')
LIBS = Path('.libs')
PACKAGE = 'io.github.yhyyops.yunjian'
ANDROID = '{http://schemas.android.com/apk/res/android}'


def run(*argv, **kw):
    subprocess.run([str(v) for v in argv], check=True, **kw)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def dependencies(test):
    LIBS.mkdir(exist_ok=True)
    for row in Path('tools/dependencies.lock').read_text().splitlines():
        if not row or row.startswith('#'):
            continue
        sha, maven = row.split()
        if not test and maven.startswith('org/json/'):
            continue  # supplied by Android
        dest = LIBS / Path(maven).name
        if not dest.is_file():
            with urllib.request.urlopen('https://repo.maven.apache.org/maven2/' + maven, timeout=90) as r:
                data = r.read()
            if hashlib.sha256(data).hexdigest() != sha:
                raise ValueError(f'Bad download checksum for {dest}')
            dest.write_bytes(data)
        if digest(dest) != sha:
            raise ValueError(f'Bad library checksum for {dest}')
        yield dest


def compile_java(paths, libs, dest):
    dest.mkdir(parents=True, exist_ok=True)
    run('javac', '--release', '8', '-encoding', 'UTF-8', '-Xlint:-options', '-g:source,lines',
        '-classpath', os.pathsep.join(map(str, libs)), '-d', dest, *paths)


def android_dex(sources, libs, platform, tools, tmp):
    """One Android compilation path for both APKs and the on-device test suite."""
    # D8 must see exactly one definition. Select classes from the hash-verified
    # original for dexing only. Keep the Maven artifact and JVM classpath intact.
    upstream = [lib for lib in libs if lib.name.startswith('org.eclipse.jgit-')]
    if len(upstream) != 1:
        raise ValueError('Expected one JGit dependency')
    cache = 'org/eclipse/jgit/lib/InflaterCache'
    compat = APP.parent / 'androidCompat/java' / (cache + '.java')
    jgit = tmp / 'jgit-dex-input.jar'
    with zipfile.ZipFile(upstream[0]) as source, zipfile.ZipFile(jgit, 'w') as dest:
        if source.namelist().count(cache + '.class') != 1:
            raise ValueError('JGit inflater API changed, review the Android compatibility class')
        for entry in source.namelist():
            if entry.endswith('.class') and entry != cache + '.class':
                dest.writestr(entry, source.read(entry))
    dex_libs = [jgit if lib == upstream[0] else lib for lib in libs]
    classes = tmp / 'classes'
    compile_java([*sources, compat], [platform, *dex_libs], classes)
    run('jar', 'cf', tmp / 'app.jar', '-C', classes, '.')
    run(tools / 'd8', '--release', '--min-api', '28', '--lib', platform,
        '--output', tmp, tmp / 'app.jar', *dex_libs)


def tests(args, libs, tmp):
    src = APP / 'java' / PACKAGE.replace('.', '/')
    java = [p for p in src.glob('*.java') if not p.name.endswith('Activity.java') and 'import android.' not in p.read_text()]
    compile_java(java + list(Path('tests').glob('*.java')), libs, tmp)
    cp = os.pathsep.join(map(str, [tmp, *libs]))
    if args.github:
        run('java', '-cp', cp, PACKAGE + '.GitHubReadTest', *(['--check-update'] if args.update else []))
    elif args.serve:
        mf = ElementTree.parse(APP / 'AndroidManifest.xml').getroot()
        run('java', '-cp', cp, PACKAGE + '.TestServer',
            mf.get(ANDROID + 'versionName'), mf.get(ANDROID + 'versionCode'))
    else:
        run('java', '-ea', '-cp', cp, PACKAGE + '.CoreTests')


def main(args):
    OUT.mkdir(exist_ok=True)
    check = args.test or args.serve or args.github
    libs = list(dependencies(check))
    with tempfile.TemporaryDirectory(dir=OUT) as temp:
        tmp = Path(temp)
        if check:
            return tests(args, libs, tmp)
        sdk = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or '')
        tools = sdk / 'build-tools/35.0.0'
        platform = sdk / 'platforms/android-35/android.jar'
        if not platform.exists() or not tools.exists():
            sys.exit('Set ANDROID_HOME to an SDK with platform 35 and build-tools 35.0.0.')
        mf = APP / 'AndroidManifest.xml'
        root = ElementTree.parse(mf).getroot()
        version = root.get(ANDROID + 'versionName')
        code = int(root.get(ANDROID + 'versionCode'))
        if version != json.loads(Path('package.json').read_text())['version']:
            sys.exit('Update package.json and AndroidManifest.xml together.')
        if not args.skip_web:
            run('npm', 'run', 'build')
        if not Path('dist/index.html').exists():
            sys.exit('Missing dist/index.html')
        if args.release:
            store = Path(os.environ['YUNJIAN_STORE']).resolve()
            alias = 'yunjian'
            if not store.is_file() or ROOT in store.parents or not os.environ.get('YUNJIAN_PASSWORD'):
                sys.exit('Use an external release keystore and set YUNJIAN_PASSWORD.')
        else:
            store = OUT / 'debug.p12'
            alias = 'debug'
            os.environ['YUNJIAN_PASSWORD'] = 'android'
            if not store.exists():
                run('keytool', '-genkeypair', '-alias', alias, '-keyalg', 'RSA', '-keysize', '2048',
                    '-keystore', store, '-storepass:env', 'YUNJIAN_PASSWORD', '-validity', '10000',
                    '-dname', 'CN=Local Development')
        unsigned = tmp / 'unsigned.apk'
        aligned = tmp / 'aligned.apk'
        aapt = tools / 'aapt2'
        run(aapt, 'compile', '--dir', APP / 'res', '-o', tmp / 'res.zip')
        more = [] if args.release else ['--debug-mode', '--rename-manifest-package', PACKAGE + '.debug']
        run(aapt, 'link', '-o', unsigned, '-I', platform, '--manifest', mf, '-A', 'dist',
            '--min-sdk-version', 28, '--target-sdk-version', 35, *more, tmp / 'res.zip')
        android_dex(sorted((APP / 'java').rglob('*.java')), libs, platform, tools, tmp)
        with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_DEFLATED) as apk:
            apk.write('THIRD_PARTY_LICENSES.txt', 'assets/THIRD_PARTY_LICENSES.txt')
            for dex in tmp.glob('classes*.dex'):
                apk.write(dex, dex.name)
            for lib in libs:
                with zipfile.ZipFile(lib) as archive:
                    for entry in archive.namelist():
                        if entry.endswith('.properties') and entry.startswith('org/eclipse/jgit/'):
                            apk.writestr(entry, archive.read(entry))
        name = 'Yunjian-Workspace-' + version + ('' if args.release else '-debug')
        dest = OUT / (name + '.apk')
        run(tools / 'zipalign', '-f', '-P', 16, 4, unsigned, aligned)
        run(tools / 'apksigner', 'sign', '--ks', store, '--ks-key-alias', alias,
            '--ks-pass', 'env:YUNJIAN_PASSWORD', '--v4-signing-enabled', 'false',
            '--out', dest, aligned)
        run(tools / 'zipalign', '-c', '-P', 16, 4, dest)
        run(tools / 'apksigner', 'verify', '--verbose', '--print-certs', dest)
        sha = digest(dest)
        (OUT / (dest.name + '.sha256')).write_text(f'{sha}  {dest.name}\n')
        if args.release:
            (OUT / 'latest.json').write_text(json.dumps(dict(versionName=version, versionCode=code,
                apk=dest.name, sha256=sha, bytes=dest.stat().st_size), indent=2) + '\n')
        print(dest, dest.stat().st_size, sha)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--release', action='store_true')
    group.add_argument('--test', action='store_true')
    group.add_argument('--serve', action='store_true')
    group.add_argument('--github', action='store_true')
    parser.add_argument('--update', action='store_true', help='Check the published update manifest with --github')
    parser.add_argument('--skip-web', action='store_true')
    args = parser.parse_args()
    main(args)
