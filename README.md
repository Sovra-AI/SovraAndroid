<p align="center">
  <img src="assets/branding/sovra-logo.svg" alt="Sovra logo" width="150">
  <br>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/Sovra-AI/SovraHarness/main/docs/assets/readme/headline-dark.svg">
    <img src="https://raw.githubusercontent.com/Sovra-AI/SovraHarness/main/docs/assets/readme/headline-light.svg" alt="Sovra. Your AI. Your computer. Your rules." width="760">
  </picture>
</p>

<p align="center">
  Use Sovra on your computer from your Android phone.<br>
  <b>Pair once. After that, the app connects by itself, end-to-end encrypted.</b>
</p>

<table align="center" role="presentation">
  <tr>
    <td align="center" bgcolor="#1b1c22">
      <sub><strong>🟣 GITHUB MAIN · APP VERSION</strong></sub><br>
      <strong>0.23.0</strong><br>
      <sub>Build from source</sub>
    </td>
  </tr>
</table>
<p align="center"><a href="#build-from-source">Build the app from source</a> · <a href="CHANGELOG.md">What changed</a></p>
<p align="center">
  <sub>Scan a code from Sovra on your computer. Works on Wi-Fi or mobile data.</sub>
</p>

<br>

<table>
  <tr>
    <td width="25%" align="center" valign="top">
      <a href="#chat-from-your-phone"><img src="docs/assets/readme/icon-chat.svg" alt="Chat from your phone" width="48"></a><br>
      <b>Chat from your phone</b><br>
      <sub>Talk to Sovra on your computer, from anywhere.</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <a href="#follow-your-code"><img src="docs/assets/readme/icon-code.svg" alt="Follow your code" width="48"></a><br>
      <b>Follow your code</b><br>
      <sub>Watch, allow and steer coding sessions.</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <a href="#keep-projects-moving"><img src="docs/assets/readme/icon-projects.svg" alt="Keep projects moving" width="48"></a><br>
      <b>Keep projects moving</b><br>
      <sub>Notes, meetings and to-dos on the go.</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <a href="#private-by-design"><img src="docs/assets/readme/icon-private.svg" alt="Private by design" width="48"></a><br>
      <b>Private by design</b><br>
      <sub>Straight to your computer. No Sovra server.</sub>
    </td>
  </tr>
</table>

<br>

<p align="center">
  <img src="docs/assets/readme/icon-chat.svg" alt="Chat from your phone" width="48">
</p>

## Chat from your phone

Read and write chats as you would on your computer, with frosted-glass controls, a
floating bird button and no top bar. Add a photo, dictate a message, switch models
or type `/` to pick a skill. Empty chats suggest what Sovra can do, and messages
can show inline media cards, phone-local audio playback and interactive
OpenStreetMap places cards. Manage workflows from **More → Workflows**.

- **Deep research** in Chat shows progress while the computer works. Choose it in Skills, or send `/deep-research` with a question. Tap **View research steps** to expand any step, or **Sources** to see web pages across all steps. **Read** means Sovra opened the page. **Search result** means the page appeared in a search. Tap a page to open it on your phone. **Partial report** means some steps could not finish. Use **Read report** or **Start of report** to jump to the beginning of a long answer. These controls need a compatible version of Sovra on the computer.

If the connection drops, keep the app open. It reconnects by itself and never sends
the same message twice.

[Chat guide →](docs/using-the-app.md#chat)

<p align="center">
  <img src="docs/assets/readme/icon-code.svg" alt="Follow your code" width="48">
</p>

## Follow your code

See each step Sovra's coding helper takes. Allow or decline it, answer its questions,
send the next request or **Stop** it.

**Sessions** lists every coding conversation. **Git** lets you review changes and merge.

[Code and sessions →](docs/using-the-app.md#code-and-sessions)

<p align="center">
  <img src="docs/assets/readme/icon-projects.svg" alt="Keep projects moving" width="48">
</p>

## Keep projects moving

Open **More → Projects** for a project's boards, chats, files and notes, meetings and
artifacts on one page. Tap a board to add tasks and tick them off. Or type straight into Chat:

```text
@Kitchen add a task to call Malik tomorrow at 9am
```

[Projects, boards, artifacts and meetings →](docs/using-the-app.md#projects-boards-artifacts-and-meetings)

Open **More → Knowledge** to find anything Sovra knows about you, your files and people, and to
add, correct or remove a detail. [Knowledge →](docs/using-the-app.md#knowledge)

<p align="center">
  <img src="docs/assets/readme/icon-private.svg" alt="Private by design" width="48">
</p>

## Private by design

The phone talks only to the computer it paired with, end-to-end encrypted. Relays
see connection details but not content.

The pairing code works once. The app never logs or stores it.

[Privacy and data →](docs/using-the-app.md#privacy-and-data)

## More features

<table>
  <tr>
    <td width="33%" valign="top"><b>Skills</b><br>Pick a skill or open a <a href="docs/using-the-app.md#installed-plugin-workspaces">plugin workspace</a> from your computer.</td>
    <td width="33%" valign="top"><b>Notifications</b><br>Tap the bird to see <a href="docs/using-the-app.md#notifications-and-what-needs-you">what needs you</a>. Turn on alerts with one switch.</td>
    <td width="33%" valign="top"><b>Many computers</b><br><a href="docs/using-the-app.md#more-than-one-computer">Add a computer</a> and switch between Work and Personal.</td>
  </tr>
  <tr>
    <td width="33%" valign="top"><b>Connections, Workflows & Groups</b><br>Check <a href="docs/using-the-app.md#connections">connections</a>, run <a href="docs/using-the-app.md#workflows">workflows</a>, and share notes in <a href="docs/using-the-app.md#groups">Sovra groups</a>.</td>
    <td width="33%" valign="top"><b>Documents</b><br><a href="docs/using-the-app.md#check-a-project-document">Ask about linked files</a> and see the references.</td>
    <td width="33%" valign="top"><b>Phones, foldables and tablets</b><br>A Material 3 Expressive layout with a tab bar on phones and a side rail on wider windows.</td>
  </tr>
</table>

## Start in three steps

1. In Sovra on your computer, open **Settings → This computer**, name the computer, choose **Save name** and choose **Use Sovra from your phone**.
2. On your phone, tap **Scan the code**. The code works once and expires after five minutes.
3. Next time, just open the app. It connects by itself.

[Pairing guide →](docs/using-the-app.md#pair-your-phone)

## Good to know

- No Play Store build or APK is published yet. [Build from source](#build-from-source).
- Sovra must be open on your computer. The app can't wake a sleeping computer.
- The app controls the Sovra window only, not your computer's files or shell.
- **Settings → Disconnect** removes the phone. Scan a fresh code to reconnect.

## Guides

[Using the app](docs/using-the-app.md) · [Development](docs/development.md) · [Architecture](docs/architecture.md) · [Test through MCP](docs/development-mcp.md) · [Test parity](docs/test-parity.md) · [Google Play release](docs/play-store.md) · [Every guide](docs/README.md)

<details id="build-from-source">
<summary><b>Build from source</b></summary>

<br>

SovraAndroid is a native Kotlin and Jetpack Compose app matching
[SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative) on iPhone and iPad. Its
shared Rust transport lives in [SovraiOS](https://github.com/Sovra-AI/SovraiOS) and
connects to [SovraHarness](https://github.com/Sovra-AI/SovraHarness) on your computer.

You need JDK 17+, the Android SDK (compileSdk 37) and NDK, Rust through rustup, and
`cargo-ndk`. The Rust transport crate (`modules/sovra-remote/rust`) is shared from
`SovraiOS`, so clone it alongside (or set `RUST_CRATE` to that folder):

```sh
git clone https://github.com/Sovra-AI/SovraAndroid.git
git clone https://github.com/Sovra-AI/SovraiOS.git
cd SovraAndroid
cargo install cargo-ndk
rustup target add aarch64-linux-android x86_64-linux-android
scripts/build-rust.sh                           # Iroh transport for arm64-v8a + Kotlin bindings
ABIS="arm64-v8a x86_64" scripts/build-rust.sh   # also Intel emulators
./gradlew :app:installDebug                     # debug build on a device or emulator
```

The build pins its shared transport in `transport-revision.txt` and verifies that
revision before generating bindings. Debug builds use the id `ai.sovra.remote.native`,
so they sit beside a development build of the SovraiOS code on Android; release builds
use `ai.sovra.remote`.

| Command | Purpose |
| --- | --- |
| `scripts/build-rust.sh` | Build the shared Rust transport and generate the Kotlin bindings |
| `scripts/pr-ci --preflight` | Check [build inputs and emulator architecture](docs/development.md#checks) before queueing. On Windows use `py -3 scripts/pr-ci --preflight` with Git for Windows. |
| `scripts/pr-ci` | Build one architecture for [small, medium and large MCP checks](docs/development-mcp.md#pr-checks) on one emulator |
| `./gradlew :app:testDebugUnitTest` | Optional protocol tests against desktop fixtures |
| `./gradlew :app:connectedDebugAndroidTest` | UI tests on a device or emulator (the first-run tour) |
| `./gradlew :app:installDebug` | Debug build and install on a device or emulator |

**How it fits together.** Protocol decisions are pure Kotlin in `protocol/` and are
unit-tested. The shared Rust crate only moves bytes. Compose screens render state
from `data/RemoteStore`.

```mermaid
flowchart LR
  ui["ui: Compose screens"] --> store["data: RemoteStore, Storage"]
  store --> client["protocol: RemoteClient"]
  client --> native["shared Rust transport (SovraiOS)"]
  native -->|"Iroh QUIC, sovra/remote-control/1"| desktop["SovraHarness desktop"]
```

- [Development](docs/development.md) and [Architecture](docs/architecture.md)
- [Test parity](docs/test-parity.md): each SovraiOS test and the Android test that covers it
- [Contributing](CONTRIBUTING.md) and the [engineering rules](AGENTS.md)
- [Test the running app through MCP](docs/development-mcp.md)
- [Desktop phone-control contract](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md): the protocol the app speaks

## Creating a PR

Use [create-pr](.agents/skills/create-pr/SKILL.md) to check for parallel harness
work, record exact dependencies, verify the published body, report results and
release task-owned resources. The watcher installer also installs this skill.

## PR watcher

Use [start-adriod-pr-watcher](.agents/skills/start-adriod-pr-watcher/SKILL.md) in an active coding
session. It syncs main, pauses for one ready PR and runs this repository's
PR workflow through the agent. It resumes after verifying the merge on GitHub
and local main. Keep the session open. On failure inspect the paused PR.
Run `python3 scripts/install_pr_watchers.py` here for this platform, or run it
once in [SovraHarness](https://github.com/Sovra-AI/SovraHarness/tree/main/.agents/skills)
for all three watchers, create-pr, do-pr and sovra-release. On Windows use
`py -3 scripts/install_pr_watchers.py`. Reopen Codex, Claude Code, Antigravity,
OpenCode or Grok. Installation starts no watchers. Use the matching checkout
to run each one. Status shows the remaining time against a 30-minute target.

</details>

## Help and contributing

Found a bug? Search [existing issues](https://github.com/Sovra-AI/SovraAndroid/issues) first,
then include your app commit, device and Android version, desktop version and the steps.
Remove pairing links, credentials and personal data from logs and screenshots.
Helping out? Read [Contributing](CONTRIBUTING.md), the [Code of Conduct](CODE_OF_CONDUCT.md),
and [Security](SECURITY.md). Report vulnerabilities privately, not in public issues.

## License

SovraAndroid is free to use, with limits on commercial use. [LICENSE](LICENSE) is Sovra's Sustainable Use License, Version 1.0, a fair-code license, not an OSI open-source license.

It applies only to source on `main`. Files with `.ee.` in the name, or `.ee` in the folder, are under [LICENSE_EE.md](LICENSE_EE.md). Third-party components, such as the Gradle wrapper, keep their own licenses.

<br>

<p align="center">
  <img src="assets/branding/sovra-logo.svg" alt="Sovra logo" width="56"><br>
  <sub>Your AI. Your computer. Your rules.</sub>
</p>
