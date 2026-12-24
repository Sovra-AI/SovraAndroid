"""Verify the handoff between create-pr and the phone PR worker."""
from pathlib import Path
import unittest

from pr_dependency import dependency


class DependencyTest(unittest.TestCase):
    def test_handoff(self):
        sha = "a" * 40
        url = "https://github.com/Sovra-AI/SovraHarness/"
        template = (Path(__file__).resolve().parents[1] /
                    ".github/pull_request_template.md").read_text()
        before = template.split("## Desktop dependency")[0]
        after = template.split("## Validation")[1]

        def body(value):
            return before + "## Desktop dependency\n\n- " + value + "\n\n## Validation" + after

        linked = f"Linked change — {url}pull/123 at {sha}"
        commit = f"Linked change — {url}commit/{sha} at {sha}"
        for value in ("None", "Existing main", linked, commit):
            self.assertEqual(dependency(body(value)), value)
            self.assertEqual(dependency(body(value).replace("\n", "\r\n")), value)
        for invalid in (template, before, body("None") * 2, body("None\n- Existing main"),
                        body(linked[:-1]), body(commit[:-1] + "b"), body(""),
                        body(linked.replace("Sovra-AI", "unknown"))):
            with self.assertRaises(ValueError):
                dependency(invalid)


class RevisionTest(unittest.TestCase):
    def check(self, line, sha=None, endpoint=None):
        from unittest.mock import patch
        from pr_dependency import verify
        with patch("subprocess.check_output", return_value=sha) as gh:
            result = verify("## Desktop dependency\n- " + line)
            if endpoint:
                gh.assert_called_once()
                self.assertIn("repos/Sovra-AI/SovraHarness/" + endpoint, gh.call_args.args[0])
            else:
                gh.assert_not_called()
            return result

    def test_independent_never_contacts_harness(self):
        self.assertEqual(self.check("None"), "None")

    def test_resolve_exact_revision(self):
        sha = "a" * 40
        prefix = "Linked change — https://github.com/Sovra-AI/SovraHarness/"
        self.assertEqual(self.check("Existing main", sha, "commits/main"), "Existing main at " + sha)
        for link, endpoint in (("pull/101", "pulls/101"), ("commit/" + sha, "commits/" + sha)):
            line = f"{prefix}{link} at {sha}"
            self.assertEqual(self.check(line, sha, endpoint), line)
            for changed in ("b" * 40, "", "null"):
                with self.assertRaises(ValueError):
                    self.check(line, changed)

    def test_no_silent_fallback_or_untrusted_requests(self):
        import subprocess
        from unittest.mock import patch
        from pr_dependency import verify
        with patch("subprocess.check_output", side_effect=subprocess.TimeoutExpired("gh", 30)) as gh:
            with self.assertRaises(ValueError):
                verify("## Desktop dependency\nLinked change — https://example.org at " + "b" * 40)
            gh.assert_not_called()
            with self.assertRaises(subprocess.TimeoutExpired):
                verify("## Desktop dependency\nExisting main")


if __name__ == "__main__":
    unittest.main()
