"""Resolve the pinned mobile transport without changing any checkout."""
import os
from pathlib import Path
import re
import subprocess
import sys


def pinned_crate(root, override):
    sha = (root / "transport-revision.txt").read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise ValueError("Expected the full transport commit in transport-revision.txt.")
    if override:
        candidates = [Path(override).expanduser().resolve()]
    else:
        names = (f"sovra-remote-transport-pin-{sha[:7]}", "sovra-remote-transport",
                 "SovraiOS", "SovraReactNative")
        candidates = [root.parent / name / "modules/sovra-remote/rust" for name in names]
    for crate in candidates:
        if not (crate / "Cargo.toml").is_file():
            continue
        git = ["git", "--no-optional-locks", "--no-replace-objects", "-C", str(crate)]
        if subprocess.check_output(git + ["rev-parse", "HEAD"], timeout=15).strip() != sha.encode():
            continue
        if subprocess.check_output(git + ["status", "--porcelain", "--untracked-files=normal"], timeout=15):
            continue
        return str(crate.resolve())
    raise ValueError(f"Set RUST_CRATE to modules/sovra-remote/rust in a clean checkout of {sha}.")


if __name__ == "__main__":
    try:
        print(pinned_crate(Path(__file__).resolve().parents[1], os.environ.get("RUST_CRATE")))
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
