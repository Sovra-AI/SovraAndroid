"""Check a phone PR's desktop requirement before reserving any build slot."""
import argparse
from pathlib import Path
import re
import subprocess
import sys

SHA = r"[a-f0-9]{40}"
LINKED = re.compile(
    r"Linked change — https://github\.com/Sovra-AI/SovraHarness/"
    rf"(?:pull/([1-9][0-9]*)|commit/({SHA})) at ({SHA})")


def dependency(body):
    sections = re.split(r"(?m)^## Desktop dependency[ \t]*\r?$", body)
    if len(sections) != 2:
        raise ValueError("Expected one Desktop dependency section")
    line = re.split(r"(?m)^#{1,2} ", sections[1], 1)[0].strip().removeprefix("- ")
    if line in ("None", "Existing main"):
        return line
    match = LINKED.fullmatch(line)
    if not match or match[2] and match[2] != match[3]:
        raise ValueError("Choose one dependency. Linked changes need the harness URL and exact SHA.")
    return line


def revision(endpoint, field):
    # Never pass a URL, hostname or expression supplied by a PR to gh.
    value = subprocess.check_output(
        ["gh", "api", "--hostname", "github.com", "repos/Sovra-AI/SovraHarness/" + endpoint,
         "--jq", field], timeout=30, text=True).strip()
    if not re.fullmatch(SHA, value):
        raise ValueError("Could not verify the harness revision. Check the link and PR state.")
    return value


def verify(body):
    requirement = dependency(body)
    if requirement == "None":
        return requirement
    if requirement == "Existing main":
        return requirement + " at " + revision("commits/main", ".sha")
    number, commit, expected = LINKED.fullmatch(requirement).groups()
    if number:
        actual = revision("pulls/" + number, 'select(.state == "open" or .merged) | .head.sha')
    else:
        actual = revision("commits/" + commit, ".sha")
    if actual != expected:
        raise ValueError(f"Harness revision changed from {expected} to {actual}. Recheck the dependency.")
    return requirement


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("body", help="PR Markdown file or - for stdin")
    parser.add_argument("--verify", action="store_true", help="check the exact published harness revision")
    args = parser.parse_args()
    try:
        data = sys.stdin.buffer.read() if args.body == "-" else Path(args.body).read_bytes()
        check = verify if args.verify else dependency
        print(check(data.decode("utf-8-sig")))
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
