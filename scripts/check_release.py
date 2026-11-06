#!/usr/bin/env python3
"""Read-only gate for HTTPS Maven publishing. Never uploads or prints credentials."""
import hashlib
import argparse
import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def check(root=ROOT, public_beta=False, maintenance=False):
    if public_beta and maintenance:
        raise ValueError('Choose one release acceptance mode.')
    version = (root / 'wing-version.properties').read_text().strip().split('=', 1)[1]
    if not re.fullmatch(r'\d+\.\d+\.\d+(?:-rc\.\d+)?', version):
        raise ValueError('Only fixed release or rc versions can be published over HTTPS; development versions are local staging only.')
    git = lambda *args: subprocess.check_output(['git', *args], cwd=root, text=True).strip()
    if git('status', '--porcelain'):
        raise ValueError('Commit the reviewed source before release verification and publishing.')
    commit = git('rev-parse', 'HEAD')
    if git('rev-list', '-n', '1', 'v' + version) != commit:
        raise ValueError('The release tag must point to the current commit.')
    report = json.loads((root / f'build/distributions/WingSDK-{version}-verification.json').read_text())
    if report['version'] != version or report['source_commit'] != commit or report['source_dirty']:
        raise ValueError('Re-run verification against this clean release commit.')
    if not report['development_checks_passed'] or not report['strict_missing_class_check_passed']:
        raise ValueError('Release checks still have failures or unresolved missing classes.')
    tests = report['tests']
    if not tests['tests'] or any(tests[k] for k in ['failures', 'errors', 'skipped']):
        raise ValueError('Tests must pass without skips.')
    policy_file = root / 'wing-gradle-plugin/src/main/resources/wing-compatibility.json'
    if policy_file.exists():
        policy = json.loads(policy_file.read_text())
        evidence = report.get('toolchain_matrix', {})
        expected = {(r['agp'], r['gradle'], r['java']) for r in policy['toolchains']}
        actual = {(r['agp'], r['gradle'], r['java']) for r in evidence.get('tuples', []) if r.get('passed')}
        if evidence.get('policy_sha256') != hashlib.sha256(policy_file.read_bytes()).hexdigest() or actual != expected:
            raise ValueError('Every advertised toolchain must pass independent consumer builds for this release.')
    archive = root / 'build/distributions' / report['archive']
    if hashlib.sha256(archive.read_bytes()).hexdigest() != report['sha256']:
        raise ValueError('Verified archive checksum does not match.')
    if report.get('fixture'):
        raise ValueError('Fixture artifacts cannot be approved for a live release.')
    if maintenance:
        approval = json.loads((root / 'build/reports/delivery/maintenance-acceptance.json').read_text())
        baseline = root / 'releases/1.0.1.json'
        if (approval.get('version') != version or approval.get('source_commit') != commit
                or approval.get('distribution_sha256') != report['sha256']
                or approval.get('baseline_sha256') != hashlib.sha256(baseline.read_bytes()).hexdigest()
                or not approval.get('authorization') or not approval.get('prior_functional_acceptance')
                or not approval.get('known_limits') or not report.get('cp_demo')
                or not report.get('maintenance_checks_passed')):
            raise ValueError('Maintenance acceptance must bind this build, historical baseline and scoped verification.')
        allowed_dirs = ('wing-gradle-plugin/', 'scripts/', 'gradle/', 'cp-demo/', 'integration-smoke/', '.github/', 'releases/')
        allowed_files = {'wing-version.properties', 'build.gradle.kts', 'settings.gradle.kts', '.gitignore'}
        changed = git('diff', '--name-only', 'v1.0.1', 'HEAD').splitlines()
        if any(path not in allowed_files and not path.startswith(allowed_dirs) for path in changed):
            raise ValueError('Runtime source changed: scoped plugin-maintenance acceptance cannot approve this release.')
        print(f'Maintenance release gates passed for {version}; prior runtime acceptance is inherited, no new device testing asserted.')
        return
    if public_beta:
        # Public-beta authorization is not a claim that untested runtime cases passed.
        approval = json.loads((root / 'build/reports/delivery/public-beta-acceptance.json').read_text())
        if (approval.get('version') != version or approval.get('source_commit') != commit
                or approval.get('distribution_sha256') != report['sha256']
                or approval.get('scope') != 'public_beta' or not approval.get('approved_by')
                or not approval.get('authorization') or not approval.get('known_limits')
                or not approval.get('prior_functional_acceptance') or not report.get('cp_demo')):
            raise ValueError('Public-beta approval must bind the verified release and disclose remaining runtime limits.')
        print(f'Public-beta release gates passed for {version} at {commit[:12]}; full runtime certification is not asserted.')
        return
    # Human-reviewed runtime evidence is separate from a CI build's synthetic fixture.
    runtime = json.loads((root / 'build/reports/delivery/runtime-acceptance.json').read_text())
    required = ['first_launch_attribution', 'rewarded', 'interstitial', 'app_open',
                'firebase_revenue', 'appsflyer_revenue', 'upgrade_preserves_ledger',
                'minified_consumer', 'supported_devices']
    if tuple(map(int, version.split('-')[0].split('.'))) >= (1, 1, 0):
        required += ['push_background_data', 'push_offline_bootstrap', 'gcd_runtime_forwarding',
                     'direct_deep_link', 'deferred_deep_link', 'udl_gcd_dedup']
    if runtime.get('version') != version or not runtime.get('approved_by') or runtime.get('tested_distribution_sha256') != report['sha256']:
        raise ValueError('Runtime acceptance must identify the version, reviewer and tested artifact.')
    for name in required:
        item = runtime.get('checks', {}).get(name, {})
        if item.get('passed') is not True or not item.get('evidence'):
            raise ValueError(f'Missing runtime acceptance evidence: {name}')
    print(f'Release gates passed for {version} at {commit[:12]}. Repository must reject redeploys.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--public-beta', action='store_true', help='Use explicit public-beta acceptance with disclosed runtime limits; default requires full runtime evidence.')
    parser.add_argument('--maintenance', action='store_true', help='Use artifact-bound plugin-only acceptance; runtime source changes are rejected.')
    args = parser.parse_args()
    try:
        check(public_beta=args.public_beta, maintenance=args.maintenance)
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError) as error:
        raise SystemExit(f'Wing release blocked: {error}')
