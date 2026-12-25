"""Exercise PR sizing against a fake adb without touching running devices."""
import os
from pathlib import Path
import runpy
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch


class ScreenTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.script = self.root / "scripts/pr-screen"
        self.script.parent.mkdir()
        shutil.copy2(Path(__file__).with_name("pr-screen"), self.script)
        self.override = None
        self.boot = "boot"

    def adb(self, command, **kwargs):
        self.assertEqual(command[1:4], ["-s", "emulator-5554", "shell"])
        args = command[4:]
        if args == ["getprop", "ro.kernel.qemu"]:
            return "1"
        if args == ["cat", "/proc/sys/kernel/random/boot_id"]:
            return self.boot
        if args == ["wm", "density"]:
            return "Physical density: 320"
        if args == ["wm", "size"]:
            return "Physical size: 1080x2400" + (f"\nOverride size: {self.override}" if self.override else "")
        self.assertEqual(args[:2], ["wm", "size"])
        self.override = None if args[2] == "reset" else args[2]
        return ""

    def call(self, mode, device="emulator-5554"):
        with patch.dict(os.environ, SOVRA_ANDROID_DEVICE=device), \
                patch.object(sys, "argv", [str(self.script), mode]), \
                patch("subprocess.check_output", self.adb), patch("builtins.print"):
            runpy.run_path(str(self.script))

    def test_sizes_and_restore(self):
        for size, pixels in [("small", "640x1600"), ("medium", "1200x2000"), ("large", "1680x2400")]:
            self.call(size)
            self.assertEqual(self.override, pixels)
        self.call("restore")
        self.assertIsNone(self.override)

    def test_restore_existing_override(self):
        self.override = "900x1400"
        self.call("small")
        self.call("restore")
        self.assertEqual(self.override, "900x1400")

    def test_reject_phone_and_external_resize(self):
        with self.assertRaisesRegex(SystemExit, "owned emulator"):
            self.call("small", "physical-phone")
        self.assertIsNone(self.override)
        self.call("small")
        self.override = "1000x2000"
        with self.assertRaisesRegex(SystemExit, "changed outside"):
            self.call("restore")
        self.assertEqual(self.override, "1000x2000")

    def test_restarted_device_keeps_its_settings(self):
        self.call("medium")
        self.boot = "new-boot"
        with self.assertRaisesRegex(SystemExit, "restarted"):
            self.call("restore")
        self.assertEqual(self.override, "1200x2000")


if __name__ == "__main__":
    unittest.main()
