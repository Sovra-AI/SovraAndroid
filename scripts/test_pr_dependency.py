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


if __name__ == "__main__":
    unittest.main()
