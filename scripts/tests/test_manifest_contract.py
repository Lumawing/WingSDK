import unittest
import xml.etree.ElementTree as ET
import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location('matrix', Path(__file__).parents[1] / 'verify_integration_matrix.py')
matrix = importlib.util.module_from_spec(spec)
spec.loader.exec_module(matrix)
manifest_contract_digest = matrix.manifest_contract_digest


class ManifestContractTest(unittest.TestCase):
    def digest(self, text):
        return manifest_contract_digest(ET.fromstring(text))

    def test_order_and_split_queries_are_equivalent(self):
        left = '<manifest><queries><package name="a"/></queries><queries><package name="b"/></queries><uses-permission name="net"/><application/></manifest>'
        right = '<manifest><application/><uses-permission name="net"/><queries><package name="b"/><package name="a"/></queries></manifest>'
        self.assertEqual(self.digest(left), self.digest(right))

    def test_added_permission_provider_or_changed_attribute_is_detected(self):
        baseline = '<manifest><application><provider name="old" exported="false"/></application></manifest>'
        for changed in (
            baseline.replace('<application>', '<uses-permission name="notification"/><application>'),
            baseline.replace('</application>', '<provider name="new"/></application>'),
            baseline.replace('exported="false"', 'exported="true"'),
        ):
            self.assertNotEqual(self.digest(baseline), self.digest(changed))

    def test_intent_filters_are_not_combined(self):
        combined = '<manifest><queries><intent><action name="a"/><category name="b"/></intent></queries></manifest>'
        separate = '<manifest><queries><intent><action name="a"/></intent><intent><category name="b"/></intent></queries></manifest>'
        self.assertNotEqual(self.digest(combined), self.digest(separate))

    def test_internal_switch_cannot_change_fcm_dependencies_or_manifest(self):
        internal = dict(push_fixture=True, internal_push=True, third_party_coordinates=['messaging'],
                        manifest_contract_sha256={'alphaDebug': 'a', 'alphaRelease': 'b'})
        external = dict(internal, internal_push=False)
        matrix.verify_fcm_parity(internal, external)
        for override in (dict(internal_push=True), dict(push_fixture=False),
                         dict(third_party_coordinates=[]), dict(manifest_contract_sha256={'alphaDebug': 'a'})):
            with self.subTest(override=override), self.assertRaises(RuntimeError):
                matrix.verify_fcm_parity(internal, dict(external, **override))
