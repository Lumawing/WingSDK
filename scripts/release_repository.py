#!/usr/bin/env python3
"""Prepare immutable Maven uploads, verify anonymous downloads, then prepare stable promotion.

No credentials or upload implementation: operators upload the prepared directory using their
existing object-storage client. The promotion directory is deliberately separate.
"""
import argparse
import concurrent.futures
import hashlib
import json
import re
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

from check_release import check, ROOT

DEFAULT_REPOSITORY = 'https://wing-maven.cn-sh2.ufileos.com/'
LEGACY_COMPATIBILITY = dict(gradle=['8.11.1'], agp=['8.10.1'], java=[17], compileSdkMin=36, minSdkMin=24)
COMPATIBILITY = json.loads((ROOT / 'wing-gradle-plugin/src/main/resources/wing-compatibility.json').read_text())
LIBRARIES = ['wing-api', 'wing-core', 'wing-adapter-firebase', 'wing-adapter-appsflyer', 'wing-adapter-topon', 'wingsdk']


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encode(value):
    return (json.dumps(value, indent=2, sort_keys=True) + '\n').encode()


def release_version(root=ROOT):
    value = (root / 'wing-version.properties').read_text().strip().split('=', 1)[1]
    if not re.fullmatch(r'(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(-rc\.[1-9]\d*)?', value):
        raise ValueError('A fixed release or RC version is required.')
    return value


def required_paths(version):
    paths = {f'com/lumawing/{m}/{version}/{m}-{version}.{ext}' for m in LIBRARIES for ext in ['aar', 'pom', 'module']}
    paths |= {f'com/lumawing/{m}/{version}/{m}-{version}.{ext}' for m in ['wing-gradle-plugin', 'repositories'] for ext in ['jar', 'pom', 'module']}
    paths |= {f'com/lumawing/{p}/com.lumawing.{p}.gradle.plugin/{version}/com.lumawing.{p}.gradle.plugin-{version}.pom' for p in ['sdk', 'repositories']}
    return paths


def manifest(version, files):
    artifacts = [dict(path=p, sha256=digest(b), size=len(b)) for p, b in sorted(files.items()) if p.endswith(('.aar', '.jar', '.pom', '.module'))]
    if not required_paths(version).issubset({x['path'] for x in artifacts}):
        raise ValueError('Incomplete Maven release: library/plugin/marker artifacts missing.')
    return dict(schema=1, version=version, compatibility=COMPATIBILITY, artifacts=artifacts)


def verified_files(root=ROOT):
    version = release_version(root)
    report = json.loads((root / f'build/distributions/WingSDK-{version}-verification.json').read_text())
    archive = root / 'build/distributions' / report['archive']
    if digest(archive.read_bytes()) != report['sha256']:
        raise ValueError('Verified archive changed.')
    files = {}
    with zipfile.ZipFile(archive) as zipped:
        for name in zipped.namelist():
            if name.endswith('/'):
                continue
            if not name.startswith('maven-repository/com/lumawing/'):
                raise ValueError('Upload archive must contain Maven artifacts only.')
            path = name.removeprefix('maven-repository/')
            if f'/{version}/' not in path or '..' in path or path in files:
                raise ValueError('Mixed versions or duplicate/unsafe paths in archive.')
            files[path] = zipped.read(name)
    manifest(version, files)
    return files


def download(repository, path):
    base = urllib.parse.urlsplit(repository)
    if base.scheme != 'https' or base.username or base.password or base.query or base.fragment:
        raise ValueError('Anonymous verification requires an HTTPS repository without credentials.')
    try:
        with urllib.request.urlopen(repository.rstrip('/') + '/' + path, timeout=20) as response:
            # Do not accept redirects to login pages or a different host.
            if urllib.parse.urlsplit(response.url).netloc != base.netloc:
                raise ValueError('Cross-host repository redirect refused.')
            return response.read()
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def collision_check(repository, files, require_all=False):
    def one(item):
        path, expected = item
        actual = download(repository, path)
        if actual is None:
            if require_all:
                raise ValueError(f'Remote artifact missing: {path}')
            return False
        if digest(actual) != digest(expected):
            raise ValueError(f'Immutable release conflict, refusing overwrite: {path}')
        return True
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as executor:
        results = list(executor.map(one, files.items()))
    return all(results)


def prepare(root=ROOT, repository=DEFAULT_REPOSITORY, maintenance=False, public_beta=False):
    check(root, public_beta=public_beta, maintenance=maintenance)
    version = release_version(root)
    files = verified_files(root)
    metadata = manifest(version, files)
    files[f'wing/releases/{version}.json'] = encode(metadata)
    # Historical metadata enables rollback to the previously uploaded 1.0.1 without changing its binaries.
    baseline = json.loads((root / 'releases/1.0.1.json').read_text())
    files['wing/releases/1.0.1.json'] = encode(dict(schema=1, version='1.0.1', compatibility=LEGACY_COMPATIBILITY,
        artifacts=[x for x in baseline['artifacts'] if x['path'].endswith(('.aar', '.jar', '.pom', '.module'))]))
    collision_check(repository, files)
    destination = root / 'build/manual-upload' / version
    # Never reuse a possibly stale upload directory with foreign files.
    if destination.exists():
        existing = {p.relative_to(destination).as_posix(): p.read_bytes() for p in destination.rglob('*') if p.is_file()}
        if existing != files:
            raise ValueError(f'Upload directory already exists with different content: {destination}')
    for path, body in files.items():
        output = destination / path
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(body)
    print(f'Prepared {len(files)} immutable files: {destination}')
    print('Upload com/ and wing/ preserving paths. Run verify, then promote. No stable index is included yet.')
    return destination


def upload_files(root=ROOT):
    version = release_version(root)
    destination = root / 'build/manual-upload' / version
    files = {p.relative_to(destination).as_posix(): p.read_bytes() for p in destination.rglob('*') if p.is_file()}
    expected = verified_files(root)
    if any(files.get(path) != body for path, body in expected.items()):
        raise ValueError('Upload directory differs from the verified archive.')
    path = f'wing/releases/{version}.json'
    if files.get(path) != encode(manifest(version, expected)):
        raise ValueError('Release manifest differs from verified artifacts.')
    allowed = set(expected) | {path, 'wing/releases/1.0.1.json'}
    if set(files) != allowed:
        raise ValueError('Upload directory contains missing or unrecognized files.')
    return files


def verify(root=ROOT, repository=DEFAULT_REPOSITORY):
    files = upload_files(root)
    collision_check(repository, files, require_all=True)
    # Also verify historical artifacts referenced for rollback.
    baseline = json.loads(files['wing/releases/1.0.1.json'])
    def old(item):
        body = download(repository, item['path'])
        if body is None or digest(body) != item['sha256'] or len(body) != item['size']:
            raise ValueError('Historical rollback artifact missing or changed: ' + item['path'])
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as executor:
        list(executor.map(old, baseline['artifacts']))
    print(f'Anonymous download verification passed: {release_version(root)} and rollback baseline.')
    return files


def promote(root=ROOT, repository=DEFAULT_REPOSITORY, maintenance=False, public_beta=False):
    check(root, public_beta=public_beta, maintenance=maintenance)
    version = release_version(root)
    if '-' in version:
        raise ValueError('RC versions cannot be recommended in stable.json.')
    files = verify(root, repository)
    previous = download(repository, 'wing/releases/stable.json')
    index = json.loads(previous) if previous else dict(schema=1, releases=[])
    if index.get('schema') != 1 or not isinstance(index.get('releases'), list):
        raise ValueError('Invalid existing stable index; refusing to replace it.')
    if len({x['version'] for x in index['releases']}) != len(index['releases']):
        raise ValueError('Duplicate versions in existing stable index.')
    entry = dict(version=version, recommended=True, compatibility=COMPATIBILITY,
                 manifestSha256=digest(files[f'wing/releases/{version}.json']))
    existing = next((x for x in index['releases'] if x['version'] == version), None)
    if existing and existing.get('manifestSha256') != entry['manifestSha256']:
        raise ValueError('Existing version manifest changed; refusing promotion.')
    index['releases'] = [x for x in index['releases'] if x['version'] != version] + [entry]
    output = root / f'build/manual-upload/{version}-promotion/wing/releases/stable.json'
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(encode(index))
    print(f'Upload this recommendation file LAST: {output}')


def withdraw(version, root=ROOT, repository=DEFAULT_REPOSITORY):
    if not re.fullmatch(r'\d+\.\d+\.\d+', version or ''):
        raise ValueError('Specify --version with a fixed stable version to withdraw.')
    raw = download(repository, 'wing/releases/stable.json')
    if raw is None: raise ValueError('No stable index exists.')
    index = json.loads(raw)
    if index.get('schema') != 1 or not isinstance(index.get('releases'), list): raise ValueError('Invalid stable index.')
    selected = [entry for entry in index['releases'] if entry.get('version') == version]
    if len(selected) != 1: raise ValueError('Expected one matching release.')
    selected[0]['recommended'] = False
    output = root/f'build/manual-upload/withdraw-{version}/wing/releases/stable.json'
    output.parent.mkdir(parents=True, exist_ok=True); output.write_bytes(encode(index))
    print(f'Upload recommendation withdrawal only; artifacts and pinned CP projects remain unchanged: {output}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['prepare', 'verify', 'promote', 'preflight', 'withdraw'])
    parser.add_argument('--repository', default=DEFAULT_REPOSITORY)
    parser.add_argument('--maintenance', action='store_true')
    parser.add_argument('--public-beta', action='store_true')
    parser.add_argument('--module', help='Artifact ID for direct Gradle publishing preflight')
    parser.add_argument('--publication-dir', type=Path, help='Compare generated POM/module metadata to verified archive')
    parser.add_argument('--artifact', action='append', default=[], help='Canonical Maven filename=actual Gradle artifact path')
    parser.add_argument('--version', help='Stable version to withdraw from recommendations')
    args = parser.parse_args()
    try:
        if args.action == 'prepare': prepare(repository=args.repository, maintenance=args.maintenance, public_beta=args.public_beta)
        elif args.action == 'verify': verify(repository=args.repository)
        elif args.action == 'promote': promote(repository=args.repository, maintenance=args.maintenance, public_beta=args.public_beta)
        elif args.action == 'withdraw': withdraw(args.version, repository=args.repository)
        else:
            check(maintenance=args.maintenance, public_beta=args.public_beta)
            files = verified_files()
            version = release_version()
            files = {p: b for p, b in files.items() if f'/{args.module}/{version}/' in p}
            if not files: raise ValueError('Publication does not belong to verified archive.')
            for filename in args.artifact:
                canonical, actual = filename.split('=', 1)
                p = Path(actual)
                matches = [b for path, b in files.items() if path.endswith('/' + canonical)]
                if len(matches) != 1 or digest(p.read_bytes()) != digest(matches[0]):
                    raise ValueError('Publication artifact differs from verified archive: ' + p.name)
            if args.publication_dir:
                for generated, ext in [('pom-default.xml', 'pom'), ('module.json', 'module')]:
                    p = args.publication_dir / generated
                    if p.exists():
                        matches = [b for path, b in files.items() if path.endswith('.' + ext)]
                        if len(matches) != 1 or p.read_bytes() != matches[0]: raise ValueError('Publication metadata differs from verified archive.')
            collision_check(args.repository, files)
            print('Direct publication preflight passed.')
    except (ValueError, OSError, KeyError) as error:
        raise SystemExit(f'Wing release blocked: {error}')


if __name__ == '__main__': main()
