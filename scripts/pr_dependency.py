"""Check the phone PR body before publishing and before reserving a build."""
import re
import sys
from pathlib import Path


def dependency(body):
    sections = re.split(r"(?m)^## Desktop dependency[ \t]*\r?$", body)
    if len(sections) != 2:
        raise ValueError("Expected one Desktop dependency section")
    line = re.split(r"(?m)^#{1,2} ", sections[1], 1)[0].strip().removeprefix("- ")
    if line in ("None", "Existing main"):
        return line
    match = re.fullmatch(
        r"Linked change — https://github\.com/Sovra-AI/SovraHarness/"
        r"(?:pull/[1-9]\d*|commit/([a-f0-9]{40})) at ([a-f0-9]{40})", line)
    if not match or match[1] and match[1] != match[2]:
        raise ValueError("Choose one dependency. Linked changes need the harness URL and exact SHA.")
    return line


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("Usage: pr_dependency.py BODY_FILE or - for stdin")
    try:
        data = sys.stdin.buffer.read() if sys.argv[1] == "-" else Path(sys.argv[1]).read_bytes()
        print(dependency(data.decode("utf-8-sig")))
    except (ValueError, OSError) as error:
        sys.exit(str(error))
