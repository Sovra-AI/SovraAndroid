## What

<!-- One or two sentences. -->

## Why

<!-- The problem this solves. -->

## Desktop dependency

<!-- Keep one line only and remove this comment. Replace NUMBER and FULL_SHA. -->
- None
- Existing main
- Linked change — https://github.com/Sovra-AI/SovraHarness/pull/NUMBER at FULL_SHA

## Validation

<!-- Commands run and results; include failures or unavailable checks. For UI
changes, say which device or emulator you used. Mark inapplicable items N/A. -->

## Checklist

- [ ] Android MCP on the same emulator at small, medium and large widths
- [ ] Expected and observed outcomes recorded for all three sizes and original size restored
- [ ] `CHANGELOG.md` updated under **Unreleased**
- [ ] `README.md` updated if a user-visible feature, tab, or command changed
- [ ] Protocol changes match the desktop contract and are mirrored in SovraiOSNative (and shared transport in SovraiOS when touched)
- [ ] Tests cover the change (bug fix ⇒ regression test first)
- [ ] No secrets, keys, pairing links, or machine-specific paths
