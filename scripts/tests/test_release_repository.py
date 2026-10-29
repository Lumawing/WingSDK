import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import release_repository as release


class RepositoryTest(unittest.TestCase):
    def test_incomplete_release_is_rejected(self):
        with self.assertRaises(ValueError): release.manifest('1.0.2', {})

    def test_complete_release_inventory(self):
        paths = release.required_paths('1.0.2')
        files = {path: path.encode() for path in paths}
        result = release.manifest('1.0.2', files)
        self.assertEqual(26, len(result['artifacts']))
        self.assertEqual('1.0.2', result['version'])

    def test_missing_objects_allowed_before_upload_but_block_verification(self):
        with patch.object(release, 'download', return_value=None):
            self.assertFalse(release.collision_check('https://example.com', {'a': b'expected'}))
            with self.assertRaises(ValueError): release.collision_check('https://example.com', {'a': b'expected'}, True)

    def test_identical_existing_files_are_accepted(self):
        with patch.object(release, 'download', return_value=b'expected'):
            self.assertTrue(release.collision_check('https://example.com', {'a': b'expected'}, True))

    def test_different_existing_bytes_block_overwrite(self):
        with patch.object(release, 'download', return_value=b'old-version'):
            with self.assertRaisesRegex(ValueError, 'refusing overwrite'):
                release.collision_check('https://example.com', {'a': b'new-version'})

    def test_prepare_calls_gate_before_network_or_output(self):
        with patch.object(release, 'check', side_effect=ValueError('Unapproved release')), patch.object(release, 'download') as request:
            with self.assertRaisesRegex(ValueError, 'Unapproved'): release.prepare()
            request.assert_not_called()

    def test_rc_cannot_promote(self):
        with patch.object(release, 'check'), patch.object(release, 'release_version', return_value='1.0.2-rc.1'), patch.object(release, 'verify') as verify:
            with self.assertRaisesRegex(ValueError, 'RC'): release.promote()
            verify.assert_not_called()

    def test_promotion_preserves_old_index_and_requires_download_verification(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            metadata = b'manifest'
            old = dict(schema=1, releases=[dict(version='1.0.1', recommended=False, manifestSha256='baseline')])
            with patch.object(release, 'check'), patch.object(release, 'release_version', return_value='1.0.2'), \
                 patch.object(release, 'verify', return_value={'wing/releases/1.0.2.json': metadata}) as verify, \
                 patch.object(release, 'download', return_value=json.dumps(old).encode()):
                release.promote(root)
                verify.assert_called_once()
            output = root/'build/manual-upload/1.0.2-promotion/wing/releases/stable.json'
            index = json.loads(output.read_text())
            self.assertEqual(old['releases'][0], index['releases'][0])
            self.assertEqual(release.digest(metadata), index['releases'][1]['manifestSha256'])

    def test_failed_download_verification_never_produces_promotion(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.object(release, 'check'), patch.object(release, 'release_version', return_value='1.0.2'), \
                 patch.object(release, 'verify', side_effect=ValueError('Missing artifact')):
                with self.assertRaises(ValueError): release.promote(root)
            self.assertFalse((root/'build/manual-upload').exists())

    def test_anonymous_checks_reject_http_and_embedded_credentials(self):
        for url in ['http://example.com', 'https://user:secret@example.com']:
            with self.assertRaises(ValueError): release.download(url, 'artifact')

    def test_withdraw_changes_recommendation_only(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            old = dict(schema=1, releases=[dict(version='1.0.2', recommended=True, manifestSha256='fixed')])
            with patch.object(release, 'download', return_value=json.dumps(old).encode()): release.withdraw('1.0.2', root)
            index = json.loads((root/'build/manual-upload/withdraw-1.0.2/wing/releases/stable.json').read_text())
            self.assertFalse(index['releases'][0]['recommended'])
            self.assertEqual('fixed', index['releases'][0]['manifestSha256'])
