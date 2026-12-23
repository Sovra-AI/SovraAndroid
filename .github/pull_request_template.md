## What

<!-- One or two sentences. -->

## Why

<!-- The problem this solves. -->

## Desktop dependency

<!-- Keep one line. For a linked change, replace both placeholders. -->
- None — Android UI only. No desktop job.
- Existing main — reuse an authorized, verified running desktop for a live connection.
- Linked change — `desktop PR or commit URL` at `full desktop commit SHA`.

## Validation

<!-- Commands run and results; include failures or unavailable checks. For UI
changes, say which device or emulator you used. Mark inapplicable items N/A. -->

## Checklist

- [ ] Android MCP on the same emulator at small, medium and large widths
- [ ] Expected and observed outcomes recorded for all three sizes and original size restored
- [ ] `CHANGELOG.md` updated under **Unreleased**
- [ ] `README.md` updated if a user-visible feature, tab, or command changed
- [ ] Protocol changes match the desktop contract and are mirrored in SovraiOS
- [ ] Tests cover the change (bug fix ⇒ regression test first)
- [ ] No secrets, keys, pairing links, or machine-specific paths
