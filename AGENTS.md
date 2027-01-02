# SovraAndroid — agent rules

Native Kotlin/Compose twin of [SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative)
(iPhone and iPad). Its shared Rust transport crate (`modules/sovra-remote/rust`) lives in
[SovraiOS](https://github.com/Sovra-AI/SovraiOS) (see [Development](docs/development.md)).
The desktop contract is canonical:
[SovraHarness `docs/remote-control.md`](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md).
Keep behaviour aligned with `SovraiOSNative` across both mobile apps.

## Creating a PR

Use [create-pr](.agents/skills/create-pr/SKILL.md) to check for parallel harness
work, record exact dependencies, verify the published body, report results and
release task-owned resources. The watcher installer also installs this skill.

## PR watcher

Use [start-adriod-pr-watcher](.agents/skills/start-adriod-pr-watcher/SKILL.md) in an active coding
session. It syncs main, pauses for one ready PR and runs this repository's
PR workflow through the agent. It resumes after verifying the merge on GitHub
and local main. Keep the session open. On failure inspect the paused PR.
Target 30 minutes from pickup. Record queue, build, MCP, review and merge times.
Report any blocker at the deadline and preserve all required checks.

## PR resource cleanup

Track processes and temporary paths created for this PR. Use a private scratch
directory outside build caches. On success, failure, cancellation or handoff,
clean up before resuming or returning. Stop only your own test apps, bridges,
servers, simulators, emulators and background jobs. Restore changed device
settings. Remove owned one-off exports, screenshots, recordings, temporary
app data and disposable build outputs once no longer needed. Retain evidence
required for review or diagnosis and any files needed to resume paused work.

Keep reusable Cargo targets, Gradle caches, Xcode DerivedData, simulators'
base images, dependency downloads, models and shared sessions. Never run a
blanket clean or remove a directory of uncertain ownership. Preserve watcher
state, user files, worktrees and branches under repository rules. Verify cleanup,
check available memory and disk, and report remaining PR-only resources and why.

## Pull request verification

Test only the Android debug APK through Development MCP on one owned emulator.
Run the changed workflow at small (320 dp), medium (600 dp) and large (840 dp)
widths. Restore the original size even on failure. No physical phone, iOS run,
desktop test suite, Gradle test suite or additional device sweep is part of PR
verification. Build once and install once.

Follow [Development MCP](docs/development-mcp.md). For each size inspect,
act on current controls and inspect the actual result with a bounded wait. Record
the revision and outcome. Once these checks pass, proceed to review and merge when
authorized. Respect approvals and branch protections. Do not repeat the tests
unless the candidate changes. Other tests below are for development outside PR processing.

## Desktop dependency

Record one choice under **Desktop dependency** in the PR before scheduling work.
From trusted main pipe `gh pr view NUMBER --json body --jq .body` into
`python3 scripts/pr_dependency.py --verify -` before booking a slot and before
merging. Verify the result against the diff. Reassess changes and stop on errors.
Run `python3 scripts/pr-ci --preflight` on the reviewed candidate before
booking a slot. This checks the pinned transport, JDK, NDK and architecture.
Set SOVRA_ANDROID_DEVICE for a running owned emulator, or ABIS to build
before booting a non-native image. Use `py -3` on Windows. Build mobile
before launching a new long-running companion.

- **None** — Android UI only. Use just the emulator and never queue desktop work.
- **Existing main** — if the journey needs a live connection, reuse an authorized
  running harness verified against desktop `main`. Report a missing session.
- **Linked change** — include a desktop PR or commit link and the full desktop
  commit SHA. Verify the link and revision. Build only that exact revision in
  isolation when the integration requires it and no matching build is available.

Never stop shared sessions or run the desktop test suite for an Android PR.

## Commands

```bash
scripts/pr-ci --preflight             # inspect the build inputs outside the queue
scripts/pr-ci                         # one emulator architecture and one APK for MCP
scripts/build-rust.sh                 # Rust transport + Kotlin bindings (needs NDK, cargo-ndk)
./gradlew :app:testDebugUnitTest      # optional development unit tests
./gradlew :app:installDebug
```

## Rules

- **Protocol logic is pure Kotlin in `protocol/`** and takes a `PhoneTransport`. The Rust
  crate only moves bytes; decisions in Rust can't be unit-tested here.
- **Never replay input.** Only `stale_observation` may be retried. Mutations need a revision
  from an inspection taken immediately before, in the same session.
- **Never log, store or route the pairing link.** No analytics, no saved state, no clipboard
  leftovers; the activity drops it from its intent once read.
- Wire changes: copy the desktop fixtures into `app/src/test/resources/fixtures/` and keep
  `ProtocolTest` byte-equal. Keep `iroh` pinned to the desktop's version.
- The Rust transport lives only in SovraiOS's `modules/sovra-remote/rust`; change it
  there. `app/src/main/java/uniffi/` and `app/src/main/jniLibs/` are generated; never commit them.
- Colours only from `ui/Theme.kt` (Material 3 Expressive tokens). 48 dp touch targets (`Layout.touch`) and a
  label on every control.
- **Test new behaviour in the running app** through the development MCP
  ([docs/development-mcp.md](docs/development-mcp.md)): launch, inspect, act on a target from
  that inspection, inspect again. Development control stays in `app/src/debug/`, off unless
  adb starts it with a token, and able to do only what the wire allows: no code execution, no
  files, no keys, no pairing links.
- Commits use gitmoji (`✨ feat(chat): …`) and update `CHANGELOG.md` under `[Unreleased]`.
