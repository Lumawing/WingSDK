#!/usr/bin/env python3
"""Exercise each advertised tuple using an independent Groovy CP project and minified APKs."""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path
from verify_integration_matrix import run_matrix, ROOT

POLICY = ROOT / 'wing-gradle-plugin/src/main/resources/wing-compatibility.json'


def java_major(home):
    output = subprocess.check_output([str(home/'bin/java'), '-version'], stderr=subprocess.STDOUT, text=True)
    import re
    match = re.search(r'version "(\d+)', output)
    return int(match.group(1)) if match else None


def find_java(major):
    override = os.environ.get(f'WING_TEST_JAVA_{major}')
    if override:
        return Path(override).resolve()
    candidates = [os.environ.get(f'JAVA_HOME_{major}_X64'), os.environ.get('JAVA_HOME')]
    if sys.platform == 'darwin':
        result = subprocess.run(['/usr/libexec/java_home', '-v', str(major)], capture_output=True, text=True)
        if result.returncode == 0:
            candidates.append(result.stdout.strip())
        candidates.append('/Applications/Android Studio.app/Contents/jbr/Contents/Home')
    executable = shutil.which('java')
    if executable:
        candidates.append(str(Path(executable).resolve().parent.parent))
    for candidate in candidates:
        if candidate and (Path(candidate)/'bin/java').is_file():
            try:
                if java_major(Path(candidate)) == major:
                    return Path(candidate).resolve()
            except subprocess.CalledProcessError:
                continue
    raise RuntimeError(f'JDK {major} not found. Set WING_TEST_JAVA_{major} to its installation directory.')


def run_toolchains(repository, snapshot, offline=False, init_script=None):
    policy = json.loads(POLICY.read_text())
    results = []
    for item in policy['toolchains']:
        java_home = find_java(item['java'])
        gradle = Path(os.environ.get('WING_TEST_GRADLE_' + item['gradle'].replace('.', '_'),
            str(ROOT/'gradlew') if item['gradle'] == '8.11.1' else str(ROOT/f'build/toolchains/gradle-{item["gradle"]}/bin/gradle')))
        if not (java_home/'bin/java').is_file() or not gradle.is_file():
            raise RuntimeError(f'Missing test tools for {item}. Set WING_TEST_JAVA_<major> and WING_TEST_GRADLE_<version_with_underscores>.')
        env = dict(os.environ, JAVA_HOME=str(java_home))
        output = subprocess.check_output([str(gradle), '--version'], env=env, cwd=ROOT, text=True)
        if f'Gradle {item["gradle"]}\n' not in output:
            raise RuntimeError('Test Gradle executable does not match the advertised version.')
        if java_major(java_home) != item['java']:
            raise RuntimeError('Test Java executable does not match the advertised version.')
        rows = run_matrix(repository, snapshot, offline, agp=item['agp'], compile_sdk=policy['compileSdkMin'],
            java_home=java_home, gradle_executable=gradle, cases=[('java','groovy',False)],
            init_script=init_script, minified=True, java_target=8,
            label=f'tools-{item["agp"]}-{item["gradle"]}-jdk{item["java"]}-')
        results.append(dict(**item, passed=True, builds=rows))
    return dict(policy_sha256=hashlib.sha256(POLICY.read_bytes()).hexdigest(), tuples=results)


if __name__ == '__main__':
    p = argparse.ArgumentParser()
    p.add_argument('--repository', required=True); p.add_argument('--snapshot', required=True)
    p.add_argument('--offline', action='store_true'); p.add_argument('--init-script')
    args = p.parse_args()
    report = ROOT/'build/reports/delivery/toolchain-matrix.json'
    report.unlink(missing_ok=True)
    result = run_toolchains(args.repository,args.snapshot,args.offline,args.init_script)
    report.parent.mkdir(parents=True,exist_ok=True)
    report.write_text(json.dumps(result,indent=2)+'\n')
    print(json.dumps(result,indent=2))
