"""Exercise the Android PR build controller without a device or build tools."""
import contextlib
import io
import os
from pathlib import Path
import runpy
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile

import pr_android


class ArchitectureTest(unittest.TestCase):
    def test_build_before_boot_uses_host_or_explicit_image_without_adb(self):
        with patch("subprocess.check_output") as invoke:
            for host, abi in [("arm64", "arm64-v8a"), ("aarch64", "arm64-v8a"),
                              ("AMD64", "x86_64"), ("x86_64", "x86_64")]:
                with patch("platform.machine", return_value=host):
                    self.assertEqual(pr_android.selected_abi(None, None), abi)
            with patch("platform.machine", return_value="unknown"):
                with self.assertRaises(ValueError):
                    pr_android.selected_abi(None, None)
                self.assertEqual(pr_android.selected_abi(None, "x86_64"), "x86_64")
            for bad in ("", "x86", "arm64-v8a x86_64"):
                with self.assertRaises(ValueError):
                    pr_android.selected_abi(None, bad)
            with self.assertRaises(ValueError):
                pr_android.selected_abi("usb-phone", None)
            invoke.assert_not_called()

    def test_pinned_emulator_controls_architecture(self):
        serial = "emulator-5554"
        with patch("subprocess.check_output", side_effect=["1\n", "x86_64\n"]) as adb:
            self.assertEqual(pr_android.selected_abi(serial, None), "x86_64")
            for request, key in zip(adb.call_args_list, ("ro.kernel.qemu", "ro.product.cpu.abi")):
                self.assertEqual(request.args[0][1:], ["-s", serial, "shell", "getprop", key])
        for replies, override in [(["0"], None), (["1", "x86"], None),
                                  (["1", "arm64-v8a"], "x86_64")]:
            with patch("subprocess.check_output", side_effect=replies), self.assertRaises(ValueError):
                pr_android.selected_abi(serial, override)


class BuildTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.cache = self.root / "private cache"
        self.ndk = self.root / "ndk/27/source.properties"
        self.ndk.parent.mkdir(parents=True)
        self.ndk.touch()
        self.controller = runpy.run_path(str(Path(__file__).with_name("pr-ci")))
        self.main = self.controller["main"]
        self.build = Mock()
        self.verify = Mock()
        self.addCleanup(os.chdir, os.getcwd())
        stack = contextlib.ExitStack()
        self.addCleanup(stack.close)
        stack.enter_context(contextlib.redirect_stdout(io.StringIO()))
        stack.enter_context(patch.dict(os.environ, dict(
            ANDROID_HOME=str(self.root), CARGO_TARGET_DIR=str(self.cache), ABIS="x86_64",
            SOVRA_UPLOAD_KEYSTORE="fixture", SOVRA_UPLOAD_ALIAS="test",
            SOVRA_UPLOAD_PASSWORD="fixture"), clear=True))
        stack.enter_context(patch.dict(self.main.__globals__, pinned_crate=Mock(return_value=str(self.root)),
                                      check_jdk=Mock(), run=self.build, verify_apk=self.verify))
        stack.enter_context(patch.object(sys, "platform", "linux"))

    def test_preflight_is_read_only_and_rejects_missing_ndk(self):
        self.main(["--preflight"])
        self.ndk.unlink()
        with self.assertRaisesRegex(ValueError, "NDK"):
            self.main(["--preflight"])
        self.assertFalse(self.cache.exists())
        self.build.assert_not_called()
        self.verify.assert_not_called()

    def test_check_compiler_version(self):
        for line in ("javac 17.0.1", "Tool notice\njavac 21"):
            with patch("subprocess.check_output", return_value=line):
                self.controller["check_jdk"]()
        for line in ("javac 11.0.15", "bad compiler"):
            with patch("subprocess.check_output", return_value=line), self.assertRaises(ValueError):
                self.controller["check_jdk"]()

    def test_one_debug_apk_no_signing_inputs(self):
        with patch.dict(self.main.__globals__, reserve=Mock()):
            self.main([])
        transport, gradle = self.build.call_args_list
        self.assertEqual(transport.args[1:], ("scripts/build-rust.sh",))
        env = transport.kwargs["env"]
        self.assertEqual(env["ABIS"], "x86_64")
        self.assertFalse(any(key.startswith("SOVRA_UPLOAD_") for key in env))
        self.assertEqual(gradle.args[1:], ("./gradlew", "--build-cache", "--configuration-cache",
                         "--max-workers=2", "-PsovraPrAbi=x86_64", ":app:assembleDebug"))
        self.verify.assert_called_once_with(Path("app/build/outputs/apk/debug/app-debug.apk"), "x86_64")

    def test_windows_shell_sdk_cache_and_lock(self):
        bash = self.root / "Git Folder/bin/bash.exe"
        bash.parent.mkdir(parents=True)
        bash.touch()
        del os.environ["ANDROID_HOME"], os.environ["CARGO_TARGET_DIR"]
        os.environ.update(LOCALAPPDATA=str(self.root), ANDROID_NDK_HOME=str(self.ndk.parent),
                          GIT_BASH=str(bash))
        adb = self.root / "Android/Sdk/platform-tools/adb.exe"
        adb.parent.mkdir(parents=True)
        adb.touch()
        with patch.object(sys, "platform", "win32"), patch.dict(sys.modules, msvcrt=Mock()) as modules:
            self.assertEqual(pr_android.adb_program(), str(adb))
            self.main([])
            self.assertTrue((self.root / "Sovra/PR/android/.pr-ci.lock").exists())
            modules["msvcrt"].locking.assert_called_once()
            transport, gradle = self.build.call_args_list
            self.assertEqual(transport.args[1], str(bash))
            self.assertEqual(gradle.args[1], str(bash))
            self.assertEqual(transport.kwargs["pass_fds"], ())
            modules["msvcrt"].locking.side_effect = OSError("busy")
            with self.assertRaisesRegex(ValueError, "reserve PR cache"):
                self.main([])
            self.assertEqual(self.build.call_count, 2)

    def test_apk_excludes_stale_architectures_and_requires_transport(self):
        apk = self.root / "debug.apk"
        lib = "libsovra_remote_ffi.so"
        for paths in [[], ["x86_64/libother.so"], ["arm64-v8a/" + lib],
                      ["x86_64/" + lib, "arm64-v8a/" + lib], ["x86_64/" + lib]]:
            with ZipFile(apk, "w") as archive:
                for path in paths:
                    archive.writestr("lib/" + path, b"fixture")
            if paths == ["x86_64/" + lib]:
                self.controller["verify_apk"](apk, "x86_64")
            else:
                with self.assertRaises(ValueError):
                    self.controller["verify_apk"](apk, "x86_64")
