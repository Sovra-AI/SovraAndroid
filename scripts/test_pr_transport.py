"""Exercise the pinned checkout selection using local disposable repositories."""
from pathlib import Path
import subprocess
import tempfile
import unittest

from pr_transport import pinned_crate


class TransportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        parent = Path(temp.name)
        self.root = parent / "mobile"
        self.root.mkdir()
        self.base = parent / "sovra-remote-transport"
        self.crate = self.base / "modules/sovra-remote/rust"
        self.crate.mkdir(parents=True)
        self.git("init", "-q")
        (self.crate / "Cargo.toml").write_text("fixture")
        self.git("add", ".")
        self.git("-c", "user.name=Test", "-c", "user.email=test@example.org",
                 "-c", "commit.gpgsign=false", "commit", "-qm", "test")
        self.sha = self.git("rev-parse", "HEAD")
        self.pin = self.root / "transport-revision.txt"
        self.pin.write_text(self.sha + "\n")

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.base), *args], text=True).strip()

    def test_prefer_pin_and_honor_explicit_choice(self):
        self.assertEqual(pinned_crate(self.root, None), str(self.crate.resolve()))
        pin = self.root.parent / ("sovra-remote-transport-pin-" + self.sha[:7])
        self.git("clone", "-q", str(self.base), str(pin))
        (self.crate / "Cargo.toml").write_text("local changes")
        self.assertEqual(pinned_crate(self.root, None), str(pin.resolve() / "modules/sovra-remote/rust"))
        with self.assertRaises(ValueError):
            pinned_crate(self.root, str(self.crate))
        self.assertEqual((self.crate / "Cargo.toml").read_text(), "local changes")

    def test_stale_dirty_and_invalid_inputs_fail_before_any_build(self):
        for sha in ("main", "f" * 40):
            self.pin.write_text(sha)
            with self.assertRaises(ValueError):
                pinned_crate(self.root, None)
        self.pin.write_text(self.sha)
        (self.crate / "local.rs").write_text("untracked")
        with self.assertRaises(ValueError):
            pinned_crate(self.root, None)
