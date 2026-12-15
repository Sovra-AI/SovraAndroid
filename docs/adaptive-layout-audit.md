# Adaptive layout audit

This is an in-progress audit of both native phone apps, including tablets, landscape,
split windows and larger text. A passing screenshot capture is not proof that the
whole journey works.

## Source baseline

- Desktop: `Sovra-AI/SovraHarness`, latest inspected `8fc555e8` (0.16.2 release preparation commit; see latest refresh below).
- Android: updated to `a26f344` (0.3.0 history navigation and app version Settings card); task commit `1c5c372`.
- iOS: `Sovra-AI/SovraiOSNative`, updated to `15f17f5` (0.3.0 history navigation and app version Settings card); task commit `bd6fc42`.
- Shared transport pin: `fc1ae11bf59cb85b8b373c601e8639f90d90ef7d`.

The desktop owns the accessible controls and remote protocol. The phones render
native screens and send revision-guarded actions. Layout changes must preserve
drafts, selection and the connection, and must not replay remote mutations.

The latest open desktop PRs are #118, #115, #114, #111, #103, #101 and #96.
Their current changes and compatibility with the 0.16.2 phone protocol are reviewed
below. Both mobile repositories currently have no open PRs. Android #18 and native
iOS #10 have landed; both task branches include those changes.

## Findings and evidence

| Finding | State |
| --- | --- |
| Android navigation uses display configuration instead of the available pane. | Changed to measure after safe-area padding. A 320 dp pane under a reported 1200 dp display passes an instrumented bottom-navigation regression. |
| Wide Android connection screens omit the starting safe inset when the rail is hidden. | Insets moved to the common shell. Cutout-specific runtime assertion remains outstanding. |
| Android rail height decisions use display height. | Changed to the actual rail constraints. Short-height and large-text interaction checks remain outstanding. |
| iPad gallery can skip landscape when programmatic rotation is refused. | Fixed in the iOS task worktree: an external simulator controller rotates the device; the gallery requires matching scene and window dimensions. The 13-inch iPad produced 2752 × 2064 landscape captures. |
| Android wide chat has a centred reading column but no adjacent history, unlike iOS. | Open UX review. Do not widen prose merely to occupy blank space. |
| Both Code screens reserve at least 120 points/dp for approval cards even with very little remaining height. | Reproduced on iOS in a 180-point pane: the composer extended 51 points below its pane. Android's corresponding probe also failed because the composer was not displayed. Both now reserve measured composer height and scroll the full approval card when choices no longer fit. All three focused iPhone 16 Pro tests pass. All four Android probes pass at normal and 200% text, including scrolling to the last approval choice. |

Android checks after the shell change: 116 unit tests pass; instrumentation sources
compile; debug and test APKs build; the narrow-pane navigation test passes on API 36.
Both tablet gallery tests passed on 2560 × 1600 pixels at 240 dpi; 33 PNGs were retained under `build/adaptive-review/gallery`. Chat, Settings, pairing and Code approval captures were visually inspected. It is not a substitute
for small phones, real rotation, text scaling, or live Development MCP verification.

Additional iOS evidence: the long-action regression initially measured a 386.5-point
button inside a 240-point pane. After bounding FlowLayout measurement and allowing
multiline action labels it passed. The full 13-inch iPad test run then passed 148
tests with zero failures and one opt-in skip, including portrait and actual landscape
galleries (`build/ipad-adaptive.xcresult` in the iOS worktree). A subsequent probe
for Code inside a 640 × 240 pane passed, together with the long-label regression.
Live Development MCP completed iPad onboarding into pairing at 1376 × 1032 points
with accessibility-extra-large text; the primary scan action remained onscreen.

Android's matching multiline-button regression and narrow-pane regression both pass
on API 36. At 1280 × 720 pixels, 240 dpi and 200% text, the Code gallery passed;
the general gallery initially failed because its script did not scroll to a form
field. After adding that scroll and scrolling to Advanced settings, it passed too.
All 33 captures are retained under `build/adaptive-review/short-landscape/gallery`.
Chat, Code approval and the focused remote form were visually inspected. Live
Development MCP opened Settings, scrolled to Advanced settings and opened it,
then inspected the resulting controls at the same size and text scale. These
captures do not yet prove software-keyboard avoidance.

The iOS all-device gate selected 19 distinct screen sizes on iOS 27.2,
using one disposable simulator at a time. Both iPad mini sizes and iPad 9 completed;
the A17 Pro result confirms 149 passed, zero failed and one opt-in skip. The
remaining device results still need review. The fourth run (iPad Air 11-inch M4)
was deliberately interrupted to prioritize newly added 180-point/dp pane tests
before finishing the expensive sweep. The runner and its simulator were stopped;
this is not a passed all-device gate. Each result and gallery is kept under
`build/devices/27.2/` in the iOS worktree; the script owns simulator cleanup.

An additional Android draft-preservation regression switches the real remote
screen between 320 and 800 dp repeatedly and checks that its text survives without
remote input. It passes at normal and 200% text. A second new probe requires the
Code composer and full-sized Stop action to remain visible inside a 640 × 180 dp
pane containing an approval. iOS has an equivalent composer-bounds probe at
180 points in addition to the passing 240-point test. These focused probes pass;
finish software-keyboard and broader device checks before declaring this audit done.

iOS evidence for the short-pane fix: `build/short-pane-baseline.xcresult` reports
two passes and one failure (composer bottom 593, pane limit 542). After the fix,
`build/short-pane-fixed.xcresult` reports three passes and zero failures. These
are rendered layout probes, not yet a live software-keyboard interaction. Android
results are `build/adaptive-layout-fixed.txt` and `build/adaptive-layout-large-text.txt`.
The updated Android Code gallery also passed at 1280 × 720 pixels, 240 dpi and
200% text with the corner-cutout simulation enabled. Its 14 captures are under
`build/adaptive-review/code-fixed/gallery`; the approval capture was reviewed.
This is not a cutout-specific assertion for the blocked connection page. The
earlier all-device results precede this Code layout change and need refreshing.

The exact #112 head `8fe54aea471c1492a7f6232dd386d07dd13be12c` fixtures are staged
under Android `build/pr112-resources/fixtures/code/`. The scratch Gradle init script
`build/pr112-check.init.gradle` prepends them to the unit-test resource classpath,
allowing a compatibility run without changing the shipped fixtures. The run
completed: 28 of 29 Code tests passed. The sole failure is the exact settings-list
expectation: the PR adds `(Agent, Project default)`, which the parser correctly
includes. The shipped fixture expectation is retained; it should be updated when
the new desktop fixture becomes canonical. Results are preserved in
`build/pr112-unit-results.xml`. No missing Code actions were reported by the tests.

PR code review confirms #112 documents terminal input as computer-only; #103 adds
a regression refusing read-aloud activation from phones. #111's remote data change
is in its fixture test, not a wire-schema change. No new phone permission is implied
by these PRs. Code fixture compatibility and the other affected UI journeys remain
part of the final audit.

## Remaining acceptance work

### Upstream refresh

Fetched all three repositories again after the initial review. Android remains
`e468a19` and iOS Native remains `8cbbda8`. Harness main is now `51186d19`:
the intervening commits optimize duplicate CI runs (#113) and document a future
Microsoft Foundry connection. Neither changes the mobile wire or screen contract.

The refreshed #112 head is `7ab64c94b468fab50a3eeac7042b70dc13c6bedd`.
Compared with the fixture-tested head, it sorts suggested services by name before
truncating them; the phone fixtures are unchanged. #105 is now
`355b29f671b71f9f42f9a4914ea924a67fb400bf`: its follow-up labels the full proposed
GitHub file content for accessibility and clears `/connections` arguments from
the desktop composer after using them as a search. The approval permission policy
is unchanged. #103, #101, #96 and #94 retain the previously reviewed heads.
The open mobile history PRs are Android #18 at `80c2928` and **SovraiOSNative** #10
at `89a3412`; the similarly named SovraiOS repository is not this native app.

### Live iOS keyboard evidence

The fixture-backed full remote shell now has an opt-in Development MCP keyboard
driver, `scripts/test-adaptive-keyboard.py`, in the iOS worktree. It types a Code
draft with a pending approval, rotates the actual iPhone 16 Pro simulator through
portrait, landscape and portrait again, then dismisses the keyboard. The normal
keyboard run `build/adaptive-keyboard/6eb141d151c5/result.xcresult` passed. Editor
bottom / keyboard top were 522/546 points in both portrait stages and 154/178 in
landscape. Recorded MCP bounds also confirm full 44-point Stop and Hide keyboard
buttons above the keyboard. The draft remained intact and no desktop mutation
was sent. Full simulator screenshots confirm that an ordinary keyboard was open.

Earlier runs exposed the system swipe-typing tutorial rather than the ordinary
keyboard; one native assertion run even passed while screenshots still showed
that tutorial. Those results are not ordinary-keyboard evidence. The driver now
sets `com.apple.keyboard.preferences` / `DidShowContinuousPathIntroduction` only
on the explicitly owned simulator and captures the full screen as well as the app.
The simulator preference change is test setup, not shipped application behavior.

The iOS shell additionally hides the project toolbar when too little height remains
and offers Hide keyboard beside Stop/Send. The landscape capture revealed an empty
approval strip, now replaced with a visible Review request action beside the draft.
It dismisses the keyboard and restores the original card without approving anything.
The card remains in the view tree to preserve an unfinished answer while hidden.

The expanded live run `build/adaptive-keyboard/6b1c19f0e44c/result.xcresult` passed
all six stages: portrait, landscape, Review request, keyboard reopened in landscape,
portrait again, and keyboard hidden. MCP scrolled the restored card and verified
full-sized Allow, Decline and Tell it what to do instead controls above the composer.
The complete native test confirmed draft preservation and zero remote mutations.
The full-screen landscape and scrolled-review captures were visually inspected.
Earlier recovery attempts failed because the test expected unscrolled choices to
fit, then because SwiftUI's heading lacked a UIKit scroll parent. The final test
inspects the restored heading and uses the supported main-scroll-view operation.
This iOS change still needs Android parity review and refreshed full gates; this
single-device, default-text check is not proof for every size or accessibility scale.

### Outstanding coverage

Android's new `AdaptiveKeyboardTest` and Development MCP driver use the real
MainActivity, Code shell, keyboard and rotation with a fixture computer. The first
run (`build/adaptive-keyboard/edce5a709ad8`) returned green while its full-screen
capture showed the composer behind the keyboard: a transient rotation inset was
zero. That result is rejected as keyboard-avoidance evidence. The strengthened
test waits for a nonzero IME inset and one second of layout settling. Its baseline
`build/adaptive-keyboard/00aecef6a997/instrumentation.log` fails in landscape:
keyboard top 394 pixels, composer and Stop bounds both zero. The screenshot agrees.
Android now has the matching toolbar-yield and Review request implementation.
The first fix still squeezed Stop to 33 dp (`d8d0303fe240`); the shell now also uses
a single-row header and tighter spacing when the keyboard leaves little height.
The corrected rotation test passed at `039993678016`. The full six-stage recovery
journey then passed at normal text (`6b62622de9c8`) and 200% text (`4682099f6506`):
open Review request, scroll to the choices, resume typing, rotate back and dismiss
the keyboard, with full-sized controls, at least one complete readable draft line,
all text preserved and zero remote mutations. Full-screen captures were reviewed.
The latest unit gate is also green: 116 tests, zero failures, errors or skips.
The broader matrix is still running and must not be inferred from these focused checks.

For both apps, check pairing and recovery, Chat, history, Skills, More, Settings,
Code projects/files/viewer/settings, approvals and questions, and plugin workspaces.
Include empty, loading, working, failure/retry and success states.

- Small portrait and short landscape; tablet portrait and landscape; narrow split window.
- Default and large text; light and dark themes; cutouts and system navigation.
- Keyboard-open composer and forms, visible Send/Stop/Allow/Cancel actions, scroll reachability.
- Preserve unfinished text, current selection and connection through resizing and rotation.
- Readable line lengths with useful extra panes where the underlying workflow supports them.
- Actual Development MCP inspect/action/result checks, plus platform-required test gates.
- Recheck upstream and relevant open PRs before final review; record exact tested revisions.

The overall optimization goal remains incomplete until these checks and any resulting
fixes are finished on both platforms.

### Five-size Android matrix: additional findings (14 December)

The matrix in `build/adaptive-matrix` uses 320×480 dp at 200% text,
360×640 dp at default text, 640×360 dp at 200%, and tablet portrait/landscape
at default/200% text. Existing checks passed in the first two cases, but visual
review caught issues that those checks did not cover:

- Bottom navigation truncates **Chats** to **Cha…** at 320 dp/200%, making it
  harder to distinguish from Chat.
- The reconnect banner places its action beside the message even when this
  squeezes the message into a column of individual words.
- Settings truncates **System** in its appearance selector. The individual
  segmented targets also use a 40 dp minimum, below the 44 dp contract.
- The short landscape onboarding test fails because the decorative illustration
  fills the visible page while its title and explanation start below the fold.
- Tablet portrait's workspace continuity check times out waiting for requested
  orientation. This is unresolved; the failure does not establish draft loss.

Added targeted regressions for the first three findings before their fixes.
The existing onboarding journey test supplies the fourth regression. Keep the
matrix's failed results visible; screenshot generation alone is not a passing
journey check. Tablet chat currently keeps a readable column but has no adjacent
history pane; that design decision remains open.

Targeted baseline (`build/adaptive-regressions-baseline`): 6 tests, 3 failures,
reproducing Chats truncation, the reconnect message's excessive line count, and
System truncation. The first correction passes reconnect and onboarding journey
checks on both small portrait and short landscape. Navigation and appearance
assertions are being refined to check actual ellipsis and line bounds, with only
one physical pixel of rounding tolerance: Compose's aggregate overflow flag also
reports fractional metrics beyond an integral layout size. Final visual/MCP checks
remain required.

Tablet rotation investigation: this app targets API 36. Android 16 ignores app
orientation requests on large screens; see
[Android orientation guidance](https://developer.android.com/develop/adaptive-apps/guides/app-orientation-aspect-ratio-resizability).
The test now rotates the display through instrumentation, restores the original
rotation settings, and retains the same actual-orientation, browser-identity,
draft/focus/scroll and single-open assertions. This change still needs its tablet
rerun; it does not change app orientation policy.

Follow-up captures (`build/adaptive-regressions-captures`): the stacked System,
Dark and Light options are fully readable. The text-layout test initially compared
centered line coordinates against intrinsic text width; it now compares the
line's own width, while still rejecting ellipsis. Chats was genuinely still
ellipsized after changing its text role, so unused horizontal bottom-bar padding
has been removed and the result is being checked. The captured test-only selector
is positioned at the root without safe insets; the actual Settings screen supplies
its normal safe-area container.

Targeted rerun (`build/adaptive-regressions-orientation`) passes all 9 tests in
all four configurations: small portrait at 200%, short landscape at 200%, tablet
portrait at default text and tablet landscape at 200%. This includes the selected
Chats label, the full appearance touch targets, reconnect action, onboarding,
Code approval access, chat draft retention and workspace browser/draft/focus/scroll
continuity. The corrected display-rotation test passes on both tablet sizes.
The unit gate remains green (116 tests). These targeted results do not replace
the pending updated galleries, native MCP checks for the newest controls, iOS
parity checks or the complete iOS device sweep.

Upstream moved during validation: Android `e254eeb` and iOS `d217d0f` add an App
version/build card in Settings. The iOS delta is seven UI lines plus its changelog;
there is no transport or navigation contract change. These commits are not yet
integrated into the task branches. Refresh the task bases before final validation
and include the new Settings card in the screen review.

iOS appearance baseline: `build/adaptive-controls-baseline3/result.xcresult`
reproduces a 46-point selector including six points of outer padding, leaving
40-point controls instead of 44. The first two baseline attempts failed to find
SwiftUI accessibility nodes because automation was not enabled in a unit test;
those are test-setup failures, not product evidence. The final regression measures
the rendered selector directly. The iOS correction uses a layout that measures
full labels, keeps equal-width choices in a row when they fit, and stacks them
otherwise. Focused verification is running; live MCP remains outstanding.

The iOS correction passes all four `AdaptiveControlsTest` cases on iPhone 16 Pro
with the simulator set to `accessibility-large`:
`build/adaptive-controls-fixed/result.xcresult` reports 4 passed, 0 failed, 0
skipped. This covers selector minimum geometry, long action wrapping and Code
composer bounds at 180 and 240 points. The owned baseline/fixed simulators were
shut down and deleted after each run. The next verification is the real keyboard
journey at enlarged text, not another synthetic pane-size assertion.


Post-rebase checkpoint: Android `1c5c372` is based on `a26f344`; iOS `bd6fc42`
is based on `15f17f5`. Both are local task-branch commits, not pushed or merged.
The Android conflict resolution preserves the upstream rule that only successful
history navigation switches to Chat. New layout notes remain under Unreleased;
upstream 0.3.0 notes and version numbers were preserved.

iOS enlarged-text keyboard run `5d415e725a40` failed at approval review. The
composer and Stop remained above the keyboard, but the un-targeted Development
scroll selected another scroll region and did not move the approval card. Three
new scroll-selection regressions fail on the old behavior and pass after excluding
hidden, clipped and non-overflowing content (`build/adaptive-scroll-baseline` and
`build/adaptive-scroll-fixed`). Short-pane scroll steps are bounded to a quarter
of the visible viewport, up to the existing 44-point maximum. The live driver now
checks each approval choice fully inside the actual visible card as it scrolls;
it no longer assumes all wrapped rows fit simultaneously. The updated full
keyboard journey is queued/running and must pass before this finding is closed.

Closed the enlarged-text iOS keyboard finding after rebase: run `e65e3d9bde71`
passes all six MCP-driven stages on iPhone 16 Pro/iOS 27.2 at
`accessibility-large` (recorded body font: 33 points). The XCTest bundle reports
1 passed, 0 failed, 0 skipped. The approval viewport is 146–224 points; Allow,
Decline and Tell it what to do instead each become fully visible as separate
48-point controls during scrolling. Stop remains 44×44. Draft preservation and
zero remote mutations pass through repeated rotation and refocusing. Landscape,
approval and portrait captures were visually reviewed. The owned simulator was
shut down and deleted; the separate paired-output simulator belongs to another
session and was left alone. Rotation-controller Python tests also pass (3 tests).

The post-rebase Android unit gate passes: `:app:testDebugUnitTest`, 121 tests,
0 failures/errors/skips, including the merged history-navigation regressions.

Remaining after this checkpoint: finish the wide-tablet chat/history decision;
review and match iOS recovery-banner behavior; exercise the newest appearance and
navigation controls through live MCP; regenerate/review the updated Android
screen matrix; run the mandatory full iPhone and 19-size iOS sweep; refresh the
remaining desktop PR compatibility checks and release status. The complete
screen-size audit is still in progress. Free disk is roughly 10 GiB, so the full
gates require the shared-Mac resource policy; no other session's files or running
simulator were removed to make room.

Tablet history follow-up: both apps now read the desktop's `data` records rather
than relying on the computer's visible sidebar. iOS `RemoteStore.fetchChats()` and
Android's records reader retain the last usable list through transient failures.
Both tablet Chat layouts can show history beside the current conversation when the
available pane and text scale leave enough room. The Android matrix and native MCP
resizing journey remain final checks for the new pane; do not infer full coverage
from a wider screenshot alone.

### Desktop refresh to 0.16.1

Fetched `origin/main` at `50d9ad90181b3c2e33c785ac3c5572cb3659eba9`.
#112 (Code service resources), #105 (connection search and GitHub approvals) and
#94 (advanced sign-in) have landed. The remote-control wire/data source has no
diff from the previously reviewed `51186d19`. The 15 changed Code observations
are byte-identical to the previously checked #112 head `7ab64c94`.
Both mobile worktrees now carry those exact current-main observations; their
settings expectations include the additional `Agent: Project default` picker.
Android's full unit gate against those checked-in observations passed: 121 tests,
zero failures, errors or skips. iOS Code, protocol, adaptive-control and development
scroll regressions also passed: 42 tests, zero failures or skips, in
`build/adaptive-current-checks/result.xcresult`.

#116 additionally lets the chat helper open Code based on meaning, including
requests missed by the earlier word check. Both phone shells already watch the
transition into Code and switch from Chat, suppressing the normal return-to-chat
flow during that transition. This is source evidence; a real paired journey with
the latest desktop remains outstanding.

The latest open desktop PRs are #118 (detected dictation language), #115 (GitHub
address parsing and inline feedback), #114 (private/local plugins), #111 (updates),
#103 (read aloud), #101 (visible Chrome) and #96 (trust boundaries/New Chat focus).
No open PRs were listed for either mobile repository. The PR file lists show no
remote wire edits, but desktop journeys and mobile compatibility are separate
questions. Outstanding evidence in the PR descriptions includes #96's live New
Chat focus check; #101's current-head CI and browser journey; #103's current-head
CI and live playback; #114's signed-in private-GitHub journey; and #118's current
full CI and live verification. These are recorded as review follow-ups, not as
claims that the phone changes break those features.
The 0.16.1 commit is not proof that release publishing or installation succeeded.

### Live Settings and recovery follow-up

iOS baseline `build/adaptive-controls-live/64ebd3d8a6d5` exercised appearance
choices at accessibility-large text (body 33 points), then failed the narrow
recovery assertion: the message had 152 points of a 280-point banner, while
Try now wrapped onto two lines in an 84 × 93-point button. The screenshot
agrees. The new layout measures the message and action and stacks them when
their natural row does not fit. The baseline is not a passing journey.

The fixed live run `build/adaptive-controls-live/e8dcbdb42d65` passed (1 native
test, zero failures or skips). The message gets 225 points; Try now is a
129 × 56-point button on its own line. The screenshot was reviewed. Development
MCP pressed the real button, and the native test confirmed exactly one callback
and zero computer mutations. It also confirmed that Dark, Light and System were
saved by the real Settings screen. Both owned simulators were shut down and
deleted. This proves the focused journey at accessibility-large, not the full
screen-size or maximum-Dynamic-Type matrix.

The same journey also passed at the largest Dynamic Type setting
(`accessibility-extra-extra-extra-large`, measured body font 53 points):
`build/adaptive-controls-live/08e82d3f55cf`, 1 native test, no failures or skips.
The message has 228 points and the action is 181 × 74 points. Settings persisted
all three choices and retry fired once without a computer mutation. Its screenshot
was reviewed. The 42 selected regressions above ran afterward on that simulator;
the wrapper then shut it down and deleted it. This remains a focused check, not a
full window-size sweep. Two superseded accessibility-probe result bundles were
removed from this worktree to reclaim space; their summaries and run logs remain
under `build/adaptive-controls-baseline2` and `build/adaptive-controls-baseline3`.

### Tablet history implementation and full-gate follow-up

Android work in progress now adds the desktop records reader for chat lists,
including strict decoding, local accent-insensitive search, per-activation support
detection and a renewed session before falling back on older computers. A wide
Chat pane puts history beside its existing readable conversation column. The
history width and minimum conversation width grow with text size; the composer
stays at one composition location as history yields. Initial loading and retry
states avoid presenting a failed read as an empty list. The current unit suite passes all 128 tests, and the instrumented APK builds.
The live history driver now supports tablet resizing and 200% text.

The default-text tablet journey passed through Development MCP in
`build/history-mcp/689e7a0b3280` (one native test, no failures). It searched records
while the desktop sidebar was collapsed, kept the exact unfinished message through
640 × 960 and 2560 × 1600 pixel windows, opened the chosen chat, and retained history
with a visible error when opening failed. Native assertions verified no computer
input during local search or resizing. The app capture after returning wide was
reviewed; a full emulator capture at that instant still showed a stale resized
frame, so it is not visual proof of the settled display. A preceding attempt
(`6cc70915d263`) failed because Development MCP observed zero focused elements;
the unchanged rerun passed. The cause of that transient failure is not established.
The same full live journey passed at 200% text in
`build/history-mcp/2a90a5d1d39b` (one native test, zero failures). Its tablet history
column remained readable at 2560 × 1600, local search returned only Quiet café,
and the unfinished composer text survived resizing and chat navigation. Both the
app and full emulator screenshots were reviewed. The first five-size instrumented matrix completed. Small portrait and phone
portrait passed all 11 tests. Short landscape, tablet portrait and tablet landscape
reported failures. In short landscape the last onboarding page showed its action
but clipped its heading; this led to making the bottom controls independently
scrollable. The tablet cases timed out before the production workspace browser
appeared because the test assumed the fixed portrait display would rotate in
response to an app orientation request. The fixture now picks a portrait request
on compact displays and keeps tablet rotation in the test's real display controls.
The opt-in keyboard journey was skipped because this gallery run did not supply
its native MCP signal. The full matrix is queued again after these fixes.

The new full iOS sweep started on `d20f411`, using one disposable simulator at a
time. iPad mini A17 Pro passed 159 tests with four opt-in skips (keyboard MCP,
recovery MCP, Duo workspace transitions and history MCP). Its landscape Chat
and Settings images were reviewed. iPad mini A20 Pro also completed successfully.
The 9th-generation iPad failed `WorkspaceDevTest` at line 18: its five-second
HTML-readiness assertion expired during WebKit startup; the later control and
stale-target assertions passed. The fourth size was interrupted so this failed
gate could be fixed. Its owned simulator was deleted; this is not a passing
19-size gate.

The iOS test fixture now waits for the actual navigation delegate completion,
reports navigation errors, keeps a 30-second deadline, and verifies the loaded
input before testing controls. It has not yet been rerun. The complete native
matrix remains required after validation of this fixture correction.

### Latest harness refresh (14 December)

GitHub main is now `8fc555e8fd15cfecc67dbb2a9f8fb24548a1fdad`, the
0.16.2 release preparation commit. Its only preceding change since the reviewed
0.16.1 base is `bfae2bb6` (simpler MCP setup and listing servers from chat, #117).
The compare contains no remote-control wire or phone fixture changes. PR #117
is reported closed with no merge commit in its PR metadata; the implementation
is nevertheless on main under the commit above. The latest published GitHub Release
is still v0.14.0 (13 December); main at 0.16.2 is not evidence of a published
download. The published v0.14.0 source already has the same `DataQuery::Chats`
request and response fields used by both phone apps; the open #111 PR adds a
separate Notifications query, which these clients do not send. The installed
`/Applications/SovraHarness.app` is 0.11.0 and has no
Development MCP process. It is already running, so this audit did not replace it
or start a second desktop GUI; a live phone pairing against the current desktop
source remains unverified.

Open PR #118 (`20038dfb`) adds detected dictation language and voice controls.
Its changed files cover voice core/runtime and desktop Chat/Code/composer views;
no remote-control wire file is listed. The latest PR query on 14 December shows
#118 CI pending/BLOCKED, #115 and #103 CI passing/CLEAN, #114 CI failing/BLOCKED,
#111 pending/DIRTY, and #101 CI passing/DIRTY and #96 CI failing/DIRTY. PR #111
adds a separate Notifications data query and fixture; it does not change the
Chats request used by either phone. The other listed desktop PRs add private/local
plugins, read-aloud, visible Chrome browsing, and trust-boundary/focus changes.
No open PRs were found in either mobile repository. Status came from read-only
GitHub CLI queries, not the issue connector.


The full Android gallery exposed an onboarding title clipped in short landscape;
the gallery's primary action remained visible. The footer now scrolls in its own
pane, keeping navigation available while allowing the page indicators/action to
move into view. The six-profile Android matrix now passes: small portrait (640 ×
960, 200% text), phone portrait (720 × 1280), short landscape (1280 × 720, 200%),
tablet portrait (1600 × 2560), tablet landscape (2560 × 1600), and tablet landscape
at 200% text. Each profile captured the applicable screen gallery; short landscape
has 50 captures because the compact layout cannot reach the Code settings choice
row in the screenshot driver. Tablet
screenshots show readable Code approval and Settings at 200% text, and the tablet
Chat history/composer journey passed at both default and 200% text via Development
MCP.

The iPad 9 WebKit regression passed on iOS 27.2 with real navigation completion.
The full one-simulator-at-a-time sweep then passed on all 19 distinct iPhone/iPad
screen sizes. Each profile passed 159 tests with 0 failures and 4 expected skips;
the consolidated outcomes are in `build/devices/27.2/summary.json`. The first
11-inch M5 run exposed a slow WKWebView navigation in the test fixture, which had
been unattached to a window. The fixture now loads in a visible test window with a
90-second bound; a rebuilt full M5 run passed, with navigation completing in 4.5
seconds. `PRESERVE_GALLERY=1` lets a focused rerun retain the other size captures.
