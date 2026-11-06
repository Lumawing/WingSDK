import importlib.util
import json
import hashlib
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('gate', Path(__file__).parents[1] / 'check_release.py')
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


class ReleaseGateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / 'wing-version.properties').write_text('sdkVersion=1.0.0')
        out = self.root / 'build/distributions'; out.mkdir(parents=True)
        self.report_path = out / 'WingSDK-1.0.0-verification.json'
        (out / 'package.zip').write_bytes(b'verified fixture artifact')
        self.report = dict(version='1.0.0', source_commit='commit', source_dirty=False,
                           development_checks_passed=True, strict_missing_class_check_passed=True,
                           tests=dict(tests=1, failures=0, errors=0, skipped=0), archive='package.zip',
                           sha256=hashlib.sha256((out / 'package.zip').read_bytes()).hexdigest())
        self.report_path.write_text(json.dumps(self.report))
        runtime = self.root / 'build/reports/delivery'; runtime.mkdir(parents=True)
        self.runtime_path = runtime / 'runtime-acceptance.json'
        checks = ['first_launch_attribution', 'rewarded', 'interstitial', 'app_open', 'firebase_revenue',
                  'appsflyer_revenue', 'upgrade_preserves_ledger', 'minified_consumer', 'supported_devices']
        self.runtime = dict(version='1.0.0', approved_by='fixture reviewer', tested_distribution_sha256=self.report['sha256'],
                            checks={k: dict(passed=True, evidence='fixture evidence') for k in checks})
        self.runtime_path.write_text(json.dumps(self.runtime))
        def git(args, **kwargs):
            return '' if args[1] == 'status' else 'commit'
        mock = patch.object(gate.subprocess, 'check_output', side_effect=git)
        mock.start(); self.addCleanup(mock.stop)

    def test_complete_matching_evidence_passes(self):
        gate.check(self.root)

    def test_optional_capability_release_requires_its_own_runtime_evidence(self):
        (self.root/'wing-version.properties').write_text('sdkVersion=1.1.0')
        self.report['version'] = '1.1.0'
        (self.root/'build/distributions/WingSDK-1.1.0-verification.json').write_text(json.dumps(self.report))
        self.runtime['version'] = '1.1.0'
        self.runtime_path.write_text(json.dumps(self.runtime))
        with self.assertRaisesRegex(ValueError, 'push_background_data'):
            gate.check(self.root)
        for name in ['push_background_data', 'push_offline_bootstrap', 'gcd_runtime_forwarding',
                     'direct_deep_link', 'deferred_deep_link', 'udl_gcd_dedup']:
            self.runtime['checks'][name] = dict(passed=True, evidence='fixture evidence')
        self.runtime_path.write_text(json.dumps(self.runtime))
        gate.check(self.root)

    def toolchain_policy(self):
        path = self.root / 'wing-gradle-plugin/src/main/resources/wing-compatibility.json'
        path.parent.mkdir(parents=True)
        rows = [dict(agp='8.10.1', gradle='8.11.1', java=17),
                dict(agp='8.13.2', gradle='8.13', java=21)]
        path.write_text(json.dumps(dict(toolchains=rows)))
        return path, rows

    def test_advertised_toolchain_requires_verification(self):
        self.toolchain_policy()
        with self.assertRaisesRegex(ValueError, 'Every advertised toolchain'):
            gate.check(self.root)

    def test_toolchain_evidence_must_cover_exact_policy(self):
        path, rows = self.toolchain_policy()
        evidence = dict(policy_sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
                        tuples=[dict(**r, passed=True) for r in rows])
        self.report['toolchain_matrix'] = evidence
        self.report_path.write_text(json.dumps(self.report))
        gate.check(self.root)
        evidence['tuples'][1]['passed'] = False
        self.report_path.write_text(json.dumps(self.report))
        with self.assertRaisesRegex(ValueError, 'Every advertised toolchain'):
            gate.check(self.root)

    def test_changed_toolchain_policy_invalidates_evidence(self):
        path, rows = self.toolchain_policy()
        self.report['toolchain_matrix'] = dict(policy_sha256='previous policy',
            tuples=[dict(**r, passed=True) for r in rows])
        self.report_path.write_text(json.dumps(self.report))
        with self.assertRaisesRegex(ValueError, 'Every advertised toolchain'):
            gate.check(self.root)

    def test_vendor_missing_classes_block_release(self):
        self.report['strict_missing_class_check_passed'] = False
        self.report_path.write_text(json.dumps(self.report))
        with self.assertRaises(ValueError): gate.check(self.root)

    def test_stale_runtime_acceptance_cannot_approve_another_archive(self):
        self.runtime['tested_distribution_sha256'] = 'old'
        self.runtime_path.write_text(json.dumps(self.runtime))
        with self.assertRaises(ValueError): gate.check(self.root)

    def test_missing_runtime_case_blocks_release(self):
        self.runtime['checks']['app_open']['passed'] = False
        self.runtime_path.write_text(json.dumps(self.runtime))
        with self.assertRaises(ValueError): gate.check(self.root)

    def test_changed_archive_blocks_release(self):
        (self.root / 'build/distributions/package.zip').write_bytes(b'changed')
        with self.assertRaises(ValueError): gate.check(self.root)

    def test_development_version_cannot_be_published(self):
        (self.root / 'wing-version.properties').write_text('sdkVersion=0.1.7-dev')
        with self.assertRaises(ValueError): gate.check(self.root)

    def beta_approval(self):
        self.report['cp_demo'] = 'packaged demo compiled'
        self.report_path.write_text(json.dumps(self.report))
        path = self.runtime_path.with_name('public-beta-acceptance.json')
        approval = dict(version='1.0.0', source_commit='commit', distribution_sha256=self.report['sha256'],
                        scope='public_beta', approved_by='test owner', authorization='release for public beta',
                        known_limits=['16 KB runtime not verified'], prior_functional_acceptance='user reports tests completed')
        path.write_text(json.dumps(approval))
        return path, approval

    def test_explicit_beta_does_not_require_fabricated_runtime_passes(self):
        self.beta_approval()
        self.runtime_path.unlink()
        gate.check(self.root, public_beta=True)

    def test_beta_does_not_satisfy_default_full_release_gate(self):
        self.beta_approval()
        self.runtime['checks']['supported_devices']['passed'] = False
        self.runtime_path.write_text(json.dumps(self.runtime))
        with self.assertRaises(ValueError): gate.check(self.root)

    def test_beta_rejects_old_artifact_approval(self):
        path, approval = self.beta_approval()
        approval['distribution_sha256'] = 'old'
        path.write_text(json.dumps(approval))
        with self.assertRaises(ValueError): gate.check(self.root, public_beta=True)

    def test_beta_requires_limit_disclosure(self):
        path, approval = self.beta_approval()
        approval['known_limits'] = []
        path.write_text(json.dumps(approval))
        with self.assertRaises(ValueError): gate.check(self.root, public_beta=True)

    def test_fixture_cannot_be_released_even_for_beta(self):
        self.beta_approval()
        self.report['fixture'] = True
        self.report_path.write_text(json.dumps(self.report))
        with self.assertRaises(ValueError): gate.check(self.root, public_beta=True)

    def maintenance_approval(self):
        (self.root/'releases').mkdir()
        baseline = self.root/'releases/1.0.1.json'; baseline.write_text('{}')
        self.report.update(cp_demo='consumer verified', maintenance_checks_passed=True)
        self.report_path.write_text(json.dumps(self.report))
        approval = dict(version='1.0.0', source_commit='commit', distribution_sha256=self.report['sha256'],
                        baseline_sha256=hashlib.sha256(baseline.read_bytes()).hexdigest(), authorization='user requested plugin upgrade',
                        prior_functional_acceptance='user tested 1.0.1', known_limits=['No new device tests'])
        path=self.runtime_path.with_name('maintenance-acceptance.json'); path.write_text(json.dumps(approval))
        return path, approval

    def test_maintenance_acceptance_allows_only_build_changes(self):
        self.maintenance_approval()
        def git(args, **kwargs):
            return '' if args[1]=='status' else 'wing-gradle-plugin/src/Plugin.kt\ncp-demo/settings.gradle.kts' if args[1]=='diff' else 'commit'
        with patch.object(gate.subprocess, 'check_output', side_effect=git): gate.check(self.root, maintenance=True)

    def test_maintenance_acceptance_rejects_runtime_changes(self):
        self.maintenance_approval()
        def git(args, **kwargs):
            return '' if args[1]=='status' else 'wing-core/src/Engine.kt' if args[1]=='diff' else 'commit'
        with patch.object(gate.subprocess, 'check_output', side_effect=git):
            with self.assertRaisesRegex(ValueError, 'Runtime source changed'): gate.check(self.root, maintenance=True)

    def test_maintenance_acceptance_requires_bound_baseline(self):
        path, approval=self.maintenance_approval(); approval['baseline_sha256']='old'; path.write_text(json.dumps(approval))
        with self.assertRaises(ValueError): gate.check(self.root, maintenance=True)


if __name__ == '__main__': unittest.main()
