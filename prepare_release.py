"""Build and validate a signed release locally. No upload or tag creation."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent


def output(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def clean_revision():
    if output('git', '--no-pager', 'status', '--porcelain', '--untracked-files=all'):
        raise SystemExit('Release requires a clean working tree.')
    return output('git', '--no-pager', 'rev-parse', 'HEAD')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('version')
    parser.add_argument('--tools', required=True, type=Path, help='Android SDK build-tools version directory')
    parser.add_argument('--keystore', required=True, type=Path)
    parser.add_argument('--alias', required=True)
    parser.add_argument('--certificate', required=True, help='Expected signing certificate SHA-256')
    parser.add_argument('--manifest', type=Path, default=ROOT / 'kawa-sources/manifest.json')
    args = parser.parse_args()
    if not re.fullmatch(r'\d+\.\d+\.\d+', args.version):
        parser.error('Expected a numeric major.minor.patch version')
    expected = args.certificate.replace(':', '').lower()
    if not re.fullmatch('[a-f0-9]{64}', expected):
        parser.error('Invalid certificate fingerprint')
    revision = clean_revision()
    subprocess.run([sys.executable, ROOT / 'check_source_neutrality.py', args.manifest], check=True)
    outputs = ROOT / 'app/build/outputs'
    target = outputs / 'release' / args.version / revision[:12]
    if target.exists():
        raise SystemExit(f'Release already exists: {target}')
    subprocess.run(['./gradlew', ':app:testDebugUnitTest', ':app:lintRelease', ':app:assembleRelease',
                    '--no-build-cache', '--rerun-tasks'], cwd=ROOT, check=True)
    folder = outputs / 'apk/release'
    entry, = json.loads((folder / 'output-metadata.json').read_text())['elements']
    if entry['versionName'] != args.version:
        raise SystemExit('Requested version differs from Gradle version.')
    signer = args.tools.resolve() / 'apksigner'
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        stage = Path(tmp)
        apk = stage / f'Kawa-{args.version}-universal.apk'
        subprocess.run([signer, 'sign', '--ks', args.keystore, '--ks-key-alias', args.alias,
                        '--v4-signing-enabled', 'false', '--out', apk, folder / entry['outputFile']], check=True)
        certs = output(signer, 'verify', '--print-certs', apk)
        if re.findall(r'certificate sha-256 digest: (\w+)', certs.lower()) != [expected]:
            raise SystemExit('Unexpected signing certificate.')
        package = output(args.tools.resolve() / 'aapt2', 'dump', 'badging', apk).splitlines()[0]
        for field, value in [('name', 'com.philippgitpush.kawa'), ('versionCode', entry['versionCode']), ('versionName', args.version)]:
            if f"{field}='{value}'" not in package:
                raise SystemExit(f'Unexpected APK {field}')
        if clean_revision() != revision:
            raise SystemExit('Checkout changed during build.')
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        (stage / (apk.name + '.sha256')).write_text(f'{digest}  {apk.name}\n')
        info = dict(version=args.version, code=entry['versionCode'], commit=revision, sha256=digest, certificate=expected)
        (stage / 'build-info.json').write_text(json.dumps(info, indent=2) + '\n')
        shutil.copy2(outputs / 'mapping/release/mapping.txt', stage)
        os.rename(stage, target)
        print(target / apk.name)


if __name__ == '__main__':
    main()
