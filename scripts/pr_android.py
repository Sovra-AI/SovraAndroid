"""Resolve the SDK and the one emulator selected for Android PR checks."""
import os
from pathlib import Path
import platform
import re
import subprocess
import sys


def sdk_path():
    explicit = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if explicit:
        return Path(explicit).expanduser()
    if sys.platform == "win32":
        return Path(os.environ.get("LOCALAPPDATA") or Path.home() / "AppData/Local") / "Android/Sdk"
    return Path.home() / ("Library/Android/sdk" if sys.platform == "darwin" else "Android/Sdk")


def adb_program():
    path = sdk_path() / "platform-tools" / ("adb.exe" if sys.platform == "win32" else "adb")
    return str(path) if path.is_file() else "adb"


def emulator_shell(serial, *args):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("Set SOVRA_ANDROID_DEVICE to an owned emulator serial.")
    return subprocess.check_output([adb_program(), "-s", serial, "shell", *args],
                                   timeout=15, text=True).strip()


def require_emulator(serial):
    if emulator_shell(serial, "getprop", "ro.kernel.qemu") != "1":
        raise ValueError("Refusing to use a physical device for PR verification.")


def selected_abi(serial, override):
    if override is not None and override not in ("arm64-v8a", "x86_64"):
        raise ValueError("Set ABIS to one architecture, arm64-v8a or x86_64.")
    if serial:
        require_emulator(serial)
        actual = emulator_shell(serial, "getprop", "ro.product.cpu.abi")
        if actual not in ("arm64-v8a", "x86_64"):
            raise ValueError(f"Unsupported emulator architecture on {serial}.")
        if override and override != actual:
            raise ValueError(f"{serial} needs {actual}. Correct ABIS or unset it.")
        return actual
    if override:
        return override
    # A build can precede emulator startup. Choose a native image unless
    # the caller explicitly requested another architecture.
    host = platform.machine().lower()
    if host in ("arm64", "aarch64"):
        return "arm64-v8a"
    if host in ("amd64", "x86_64"):
        return "x86_64"
    raise ValueError("Set ABIS to the intended emulator architecture.")
