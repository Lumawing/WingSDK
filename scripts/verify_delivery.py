#!/usr/bin/env python3
"""Build and inspect a versioned delivery. No publishing, signing, or device access."""
import argparse
import hashlib
import io
import json
import re
import subprocess
import tempfile
import time
import zipfile
import shutil
from pathlib import Path
import xml.etree.ElementTree as ET
from verify_integration_matrix import run_matrix, verify_fcm_parity
from verify_toolchains import run_toolchains

ROOT = Path(__file__).resolve().parents[1]
VERSION = (ROOT / "wing-version.properties").read_text().strip().split("=", 1)[1]
OUT = ROOT / "build/distributions"
LOGS = ROOT / "build/reports/delivery"


def source_identity():
    revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    changes = subprocess.check_output(['git', 'diff', 'HEAD', '--binary'], cwd=ROOT)
    untracked = subprocess.check_output(['git', 'ls-files', '--others', '--exclude-standard', '-z'], cwd=ROOT).decode().split('\0')
    hasher = hashlib.sha256(changes)
    for name in sorted(n for n in untracked if n):
        hasher.update(name.encode()); hasher.update((ROOT/name).read_bytes())
    return revision, hasher.hexdigest(), bool(changes or any(untracked))


def fixture(path):
    firebase = {
        "project_info": {"project_id": "wing-ci-fixture", "project_number": "123456789"},
        "client": [{"client_info": {"mobilesdk_app_id": "1:123456789:android:abcdef123456",
                    "android_client_info": {"package_name": "com.xyzytest.testtesttest"}},
                    "api_key": [{"current_key": "fake-ci-api-key"}]}]
    }
    config = {"product_id": "G1017", "package": "com.xyzytest.testtesttest", "platform": "android",
              "firebase": {"content": json.dumps(firebase)}, "appsflyer_dev_key": "fake-ci-af-key",
              "admob_app_id": "ca-app-pub-3940256099942544~3347511713",
              "topon": {"app_id": "fake-ci-app", "app_key": "fake-ci-topon-key", "placements": []},
              "required_events": ["ad_impression", "ad_impression_001"],
              "af_revenue_deduction_percent": 20, "af_ecpm_threshold": 5}
    path.write_text(json.dumps({"fetched_at": int(time.time() * 1000), "config": config}))


def gradle(label, args, extra):
    log = LOGS / f"{label}.log"
    print(f"{label}: running (log: {log.relative_to(ROOT)})", flush=True)
    with log.open("w") as stream:
        result = subprocess.run([str(ROOT / "gradlew"), *args, *extra, "--console=plain"],
                                cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT)
    if result.returncode:
        # Do not print arbitrary build logs, which can contain product-specific data.
        raise RuntimeError(f"{label} failed; inspect {log}")
    print(f"{label}: passed", flush=True)
    return log.read_text(errors="replace")


def scan_archive(data, sensitive, location="distribution"):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for name in archive.namelist():
            if name.endswith("/"):
                continue
            if name.endswith(("wing/config.json", "wing/firebase-bootstrap.json", "google-services.json")) or "/.wing/" in name:
                raise RuntimeError(f"Product snapshot in {location}/{name}")
            body = archive.read(name)
            if name.endswith((".aar", ".jar", ".zip")):
                scan_archive(body, sensitive, f"{location}/{name}")
            elif any(value in body for value in sensitive):
                raise RuntimeError(f"Known product credential in {location}/{name}")


def test_totals():
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    roots = [ROOT / name / "build/test-results" for name in
             ("wing-core", "wing-adapter-firebase", "wing-adapter-appsflyer", "wing-adapter-topon", "wing-gradle-plugin")]
    for directory in roots:
        files = list(directory.rglob("TEST-*.xml"))
        if not files:
            raise RuntimeError(f"Missing test results: {directory}")
        for path in files:
            suite = ET.parse(path).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, 0))
    if totals["failures"] or totals["errors"] or totals["skipped"]:
        raise RuntimeError(f"Tests not fully passed: {totals}")
    return totals


def stage_cp_demo(home, repository, version):
    """Only the temporary release-test copy consumes staged artifacts; the real CP demo stays public."""
    settings = home / 'settings.gradle'
    pin = home / 'gradle.properties'
    text = settings.read_text()
    public_url = 'https://wing-maven.cn-sh2.ufileos.com/'
    if text.count(public_url) != 1:
        raise RuntimeError('Expected exactly one documented Wing Maven URL in the CP demo.')
    properties, count = re.subn(r'(?m)^wingSdkVersion=[^\r\n]+', 'wingSdkVersion=' + version, pin.read_text())
    if count != 1:
        raise RuntimeError('Expected exactly one documented Wing version pin in the CP demo.')
    settings.write_text(text.replace(public_url, Path(repository).resolve().as_uri()))
    pin.write_text(properties)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--fixture", action="store_true", help="CI build fixture; resulting APK is not for runtime acceptance")
    parser.add_argument("--offline", action="store_true", help="Use cached dependencies and product snapshot")
    parser.add_argument("--strict-release", action="store_true", help="Fail on any R8 missing class, including the known baseline")
    args = parser.parse_args()
    source_before = source_identity()
    LOGS.mkdir(parents=True, exist_ok=True)
    OUT.mkdir(parents=True, exist_ok=True)
    # A failed new run must not leave a stale success report beside its artifacts.
    (OUT / f"WingSDK-{VERSION}-verification.json").unlink(missing_ok=True)
    (OUT / f"WingSDK-{VERSION}-local-maven.zip.sha256").unlink(missing_ok=True)
    with tempfile.TemporaryDirectory(prefix="wing-delivery-") as temp:
        temp = Path(temp)
        extra = ["--offline"] if args.offline else []
        if args.fixture:
            ci_snapshot = temp / "fixture.json"
            fixture(ci_snapshot)
            extra += [f"-PwingSnapshot={ci_snapshot}"]
        # Force a fresh R8 run, so missing-class evidence cannot disappear behind UP-TO-DATE.
        gradle("clean-demo", [":sample-app:clean"], extra)
        log = gradle("build", [":wing-core:testDebugUnitTest", ":wing-adapter-firebase:testDebugUnitTest", ":wing-adapter-appsflyer:testDebugUnitTest",
                     ":wing-adapter-topon:testDebugUnitTest", ":wing-gradle-plugin:test",
                     ":sample-app:assembleDebug", ":sample-app:assembleRelease", ":wing-core:lintDebug",
                     ":wingsdk:lintDebug", ":sample-app:lintDebug", "packageWingLocal"], extra)
        package = OUT / f"WingSDK-{VERSION}-local-maven.zip"
        sensitive = []
        for snapshot in (ROOT / ".wing/config").glob("*.json"):
            config = json.loads(snapshot.read_text())["config"]
            sensitive += [config["appsflyer_dev_key"].encode(), config["topon"]["app_key"].encode()]
            for client in json.loads(config["firebase"]["content"])["client"]:
                sensitive += [key["current_key"].encode() for key in client.get("api_key", [])]
        scan_archive(package.read_bytes(), sensitive)
        with zipfile.ZipFile(package) as archive:
            names = archive.namelist()
            maven = [name for name in names if name.startswith("maven-repository/") and not name.endswith("/")]
            if any(f"/{VERSION}/" not in name for name in maven):
                raise RuntimeError("Mixed Maven versions in package")
            if len([name for name in maven if name.endswith(".aar")]) != 6:
                raise RuntimeError("Expected six Android libraries")
            archive.extractall(temp / "consumer")
        consumer_extra = list(extra)
        if not args.fixture:
            # Reuse the exact validated product snapshot, including for the first release build.
            consumer_extra += [f"-PwingSnapshot={ROOT / '.wing/config/release.json'}"]
        consumer = gradle("consumer", ["-p", "integration-smoke", ":app:clean", ":app:assembleDebug", ":app:assembleRelease",
                          f"-PwingSdkVersion={VERSION}", f"-PwingMavenRepository={temp / 'consumer/maven-repository'}"], consumer_extra)
        # The CP demo follows the live guide and has no private repository override.
        # Test this candidate by changing only the disposable copy, never the real demo.
        shutil.copytree(ROOT / 'cp-demo', temp / 'consumer/cp-demo',
                        ignore=shutil.ignore_patterns('build', '.gradle', '.wing', 'local.properties', '*.iml', '.idea'))
        stage_cp_demo(temp / 'consumer/cp-demo', temp / 'consumer/maven-repository', VERSION)
        if (ROOT/'local.properties').is_file():
            sdk_lines = [line for line in (ROOT/'local.properties').read_text().splitlines() if line.startswith('sdk.dir=')]
            (temp/'consumer/cp-demo/local.properties').write_text('\n'.join(sdk_lines)+'\n')
        cp_extra = ["--offline"] if args.offline else []
        if args.fixture:
            init = temp / "fixture.init.gradle"
            init.write_text("allprojects { pluginManager.withPlugin('com.lumawing.sdk') { "
                            "extensions.getByName('wingSdk').snapshotFile.set(file(" + json.dumps(str(ci_snapshot)) + ")) } }")
            cp_extra += ["--init-script", str(init)]
        cp_demo = gradle("cp-demo", ["-p", str(temp / "consumer/cp-demo"), ":app:assembleDebug",
                        ":app:assembleRelease", ":app:lintDebug"], cp_extra)
        matrix = run_matrix(temp / 'consumer/maven-repository', ci_snapshot if args.fixture else ROOT / '.wing/config/release.json', args.offline)
        push_matrix = run_matrix(temp / 'consumer/maven-repository', ci_snapshot if args.fixture else ROOT / '.wing/config/release.json', args.offline,
                                 cases=[('java', 'groovy', False), ('kotlin', 'kts', False)], label='push-', minified=True, push=True)
        host_fcm, = run_matrix(temp / 'consumer/maven-repository', ci_snapshot if args.fixture else ROOT / '.wing/config/release.json', args.offline,
                               cases=[('java', 'groovy', False)], label='host-fcm-', minified=True, push=True, push_switch=False)
        verify_fcm_parity(next(row for row in push_matrix if row['language'] == 'java'), host_fcm)
        push_matrix.append(host_fcm)
        toolchains = run_toolchains(temp / 'consumer/maven-repository', ci_snapshot if args.fixture else ROOT / '.wing/config/release.json', args.offline)
        # Preserve the tested APK before the temporary independent checkout is removed.
        shutil.copy2(temp / "consumer/cp-demo/app/build/outputs/apk/debug/app-debug.apk",
                     OUT / f"WingSDK-{VERSION}-cp-demo-debug.apk")
        missing = sorted(set(re.findall(r"Missing class ([\w.$]+)", log + consumer + cp_demo)))
        baseline = json.loads((ROOT / "scripts/release-warning-baseline.json").read_text())
        unknown = sorted(set(missing) - set(baseline))
        digest = hashlib.sha256(package.read_bytes()).hexdigest()
        package.with_suffix(".zip.sha256").write_text(f"{digest}  {package.name}\n")
        if source_identity() != source_before:
            raise RuntimeError('Source changed during verification; no release report was produced.')
        report = {"source_commit": source_before[0],
                  "source_dirty": source_before[2], "version": VERSION, "tests": test_totals(), "fixture": args.fixture,
                  "archive": package.name, "sha256": digest, "bytes": package.stat().st_size,
                  "consumer": "Java debug + minified release from extracted ZIP",
                  "cp_demo": "Standalone Java CP integration: debug + minified release + lint against extracted Maven artifacts",
                  "missing_classes": missing, "unexpected_missing_classes": unknown,
                  "development_checks_passed": not unknown,
                  "strict_missing_class_check_passed": not missing,
                  "other_r8_warnings": sorted(set(re.findall(r"R8: (?!Missing class)([^\n]+)", log + consumer + cp_demo))),
                  "runtime_acceptance": "not run", "production_approved": False}
        python_tests = subprocess.run(['python3', '-m', 'unittest', 'discover', '-s', 'scripts/tests'], cwd=ROOT, capture_output=True, text=True)
        (LOGS/'release-tests.log').write_text(python_tests.stdout + python_tests.stderr)
        if python_tests.returncode: raise RuntimeError('Release gate tests failed')
        report.update(integration_matrix=matrix, push_integration_matrix=push_matrix, toolchain_matrix=toolchains, maintenance_checks_passed=True)
        (OUT / f"WingSDK-{VERSION}-verification.json").write_text(json.dumps(report, indent=2) + "\n")
        print(json.dumps(report, indent=2), flush=True)
        if unknown or (args.strict_release and missing):
            raise RuntimeError("Release dependency review required; see verification report")


if __name__ == "__main__":
    main()
