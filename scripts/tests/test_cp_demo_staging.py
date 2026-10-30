import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_delivery import stage_cp_demo


class CpDemoStagingTest(unittest.TestCase):
    def test_release_copy_uses_candidate_without_requiring_private_cp_options(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            (home/'settings.gradle').write_text("maven { url = uri('https://wing-maven.cn-sh2.ufileos.com/') }")
            (home/'gradle.properties').write_text('android.useAndroidX=true\nwingSdkVersion=1.0.2\n')
            repo = home/'staged-maven'
            stage_cp_demo(home, repo, '1.0.3-rc.1')
            self.assertIn(repo.resolve().as_uri(), (home/'settings.gradle').read_text())
            self.assertEqual('android.useAndroidX=true\nwingSdkVersion=1.0.3-rc.1\n',
                             (home/'gradle.properties').read_text())

    def test_ambiguous_pin_cannot_silently_test_the_published_version(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            settings = "maven { url = uri('https://wing-maven.cn-sh2.ufileos.com/') }"
            (home/'settings.gradle').write_text(settings)
            (home/'gradle.properties').write_text('wingSdkVersion=1.0.2\nwingSdkVersion=1.0.1\n')
            with self.assertRaisesRegex(RuntimeError, 'exactly one'):
                stage_cp_demo(home, home/'staged-maven', '1.0.3-rc.1')
            self.assertEqual(settings, (home/'settings.gradle').read_text())


if __name__ == '__main__':
    unittest.main()
