import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class BuildEntryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='wing cp ')
        self.addCleanup(self.temp.cleanup)
        self.home = Path(self.temp.name)
        shutil.copy2(ROOT / 'delivery/wing-build', self.home / 'wing-build')
        (self.home / 'gradle.properties').write_text('wingSdkVersion=1.3.0\n')
        (self.home / 'gradlew').write_text('''#!/bin/sh
set -eu
printf '%s|%s\\n' "$*" "$(cat gradle.properties)" >> calls
if [ "$1" = wingUpdate ]; then
    if [ "${UPDATE_FAIL:-0}" = 1 ]; then exit 17; fi
    printf 'wingSdkVersion=1.3.1\\n' > gradle.properties
elif [ "${BUILD_FAIL:-0}" = 1 ]; then exit 19
fi
''')

    def run_entry(self, *args, **env):
        return subprocess.run(['sh', str(self.home / 'wing-build'), *args], cwd='/',
                              env=dict(os.environ, **env), capture_output=True, text=True)

    def test_update_then_new_build_reads_new_pin(self):
        result = self.run_entry('clean', ':app:assembleRelease')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(['wingUpdate|wingSdkVersion=1.3.0',
                          'clean :app:assembleRelease|wingSdkVersion=1.3.1'],
                         (self.home / 'calls').read_text().splitlines())

    def test_failed_update_never_starts_build(self):
        self.assertEqual(17, self.run_entry(UPDATE_FAIL='1').returncode)
        self.assertEqual('wingUpdate|wingSdkVersion=1.3.0\n', (self.home / 'calls').read_text())
        self.assertEqual('wingSdkVersion=1.3.0\n', (self.home / 'gradle.properties').read_text())

    def test_default_task_and_build_failure_are_preserved(self):
        self.assertEqual(19, self.run_entry(BUILD_FAIL='1').returncode)
        self.assertEqual('assembleRelease|wingSdkVersion=1.3.1', (self.home / 'calls').read_text().splitlines()[-1])

    def test_offline_does_not_update(self):
        self.assertEqual(0, self.run_entry('--offline', ':app:assembleDebug').returncode)
        self.assertEqual('--offline :app:assembleDebug|wingSdkVersion=1.3.0\n', (self.home / 'calls').read_text())

    def test_rejects_overrides_other_projects_and_maintenance_tasks(self):
        for arg in ['-PwingSdkVersion=9.0.0', '-p', '--project-dir=elsewhere', ':wingRollback', 'wingUpdate', 'assemble;echo']:
            with self.subTest(arg=arg):
                self.assertEqual(2, self.run_entry(arg).returncode)
                self.assertFalse((self.home / 'calls').exists())


if __name__ == '__main__':
    unittest.main()
