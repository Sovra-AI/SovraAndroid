"""Exercise PR sizing against a fake adb without touching running devices."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class ScreenTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.script = self.root / "scripts/pr-screen"
        self.script.parent.mkdir()
        shutil.copy2(Path(__file__).with_name("pr-screen"), self.script)
        adb = self.root / "platform-tools/adb"
        adb.parent.mkdir()
        adb.write_text("""#!/bin/sh
set -eu
test "$1 $2 $3" = "-s emulator-5554 shell"
shift 3
case "$*" in
  'getprop ro.kernel.qemu') echo 1 ;;
  'cat /proc/sys/kernel/random/boot_id') echo boot ;;
  'wm size') echo 'Physical size: 1080x2400'; if test -f override; then echo "Override size: $(cat override)"; fi ;;
  'wm density') echo 'Physical density: 320' ;;
  'wm size reset') rm -f override ;;
  'wm size '*) echo "$3" > override ;;
  *) exit 1 ;;
esac
""")
        adb.chmod(0o755)
        self.override = self.root / "override"

    def call(self, mode, device="emulator-5554"):
        return subprocess.run([str(self.script), mode], cwd=self.root,
                              env=dict(os.environ, ANDROID_HOME=str(self.root),
                                       SOVRA_ANDROID_DEVICE=device),
                              capture_output=True, timeout=10)

    def test_sizes_and_restore(self):
        for size, pixels in [("small", "640x1600"), ("medium", "1200x2000"), ("large", "1680x2400")]:
            self.assertEqual(self.call(size).returncode, 0)
            self.assertEqual(self.override.read_text().strip(), pixels)
        self.assertEqual(self.call("restore").returncode, 0)
        self.assertFalse(self.override.exists())

    def test_restore_existing_override(self):
        self.override.write_text("900x1400")
        self.assertEqual(self.call("small").returncode, 0)
        self.assertEqual(self.call("restore").returncode, 0)
        self.assertEqual(self.override.read_text().strip(), "900x1400")

    def test_reject_phone_and_external_resize(self):
        self.assertNotEqual(self.call("small", "physical-phone").returncode, 0)
        self.assertFalse(self.override.exists())
        self.assertEqual(self.call("small").returncode, 0)
        self.override.write_text("1000x2000")
        self.assertNotEqual(self.call("restore").returncode, 0)
        self.assertEqual(self.override.read_text().strip(), "1000x2000")


if __name__ == "__main__":
    unittest.main()
