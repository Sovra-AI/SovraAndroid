<div align="center">

<img src="assets/branding/sovra-logo.svg" alt="Sovra logo" width="96">

<h1>SovraAndroid</h1>

<p><strong>Use Sovra on your computer from your Android phone.</strong><br>Native Kotlin and Jetpack Compose, with a Rust transport shared with iOS.</p>

<p>
  <a href="https://github.com/Sovra-AI/SovraAndroid/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/Sovra-AI/SovraAndroid/actions/workflows/ci.yml/badge.svg"></a>
  <img alt="Android" src="https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3DDC84?logo=android&logoColor=white">
  <a href="#license"><img alt="License: Sustainable Use (fair-code)" src="https://img.shields.io/badge/license-Sustainable%20Use%20(fair--code)-7c3aed"></a>
</p>

<p>
  <a href="#quick-start">Getting started</a> ·
  <a href="docs/README.md">Documentation</a> ·
  <a href="https://github.com/Sovra-AI/SovraHarness">SovraHarness</a> ·
  <a href="https://github.com/Sovra-AI/SovraiOS">SovraiOS</a> ·
  <a href="CONTRIBUTING.md">Contributing</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

<img src="assets/store/play-phone-pair.png" alt="The app's first screen: Use Sovra from your phone, with three steps and a Scan the code button" width="300">

</div>

Pair once by scanning a code shown by [SovraHarness](https://github.com/Sovra-AI/SovraHarness)
on your computer. After that, opening the app connects to that computer by itself, on the
same Wi-Fi or over mobile data, end-to-end encrypted.

> **License:** Source on `main` is available under Sovra's Sustainable Use License.
> This is fair-code: source-available, and not an OSI open-source license.
> Enterprise files have separate terms. See [License](#license).

## What you can do

<table>
  <tr>
    <td width="25%" valign="top"><b>Chat</b><br>Read the conversation as bubbles with Sovra's formatting, write a message that is typed through Sovra's real chat box, pick <code>/</code> skills, and press <b>Stop</b>.</td>
    <td width="25%" valign="top"><b>Chats</b><br>Browse every chat in Sovra's sidebar, search, show older chats, or start a new one.</td>
    <td width="25%" valign="top"><b>Skills</b><br>Search Sovra's <code>/</code> skills; picking one starts a message with it.</td>
    <td width="25%" valign="top"><b>More</b><br>Every other part of Sovra (Team, Schedules, Models, Settings…) and the pages a <code>/</code> command opens, rebuilt as phone screens. No pictures of the computer.</td>
  </tr>
</table>

A short tour runs the first time the app opens; Settings → **Show the tour again** replays it.
Phones get a bottom tab bar; tablets and wide windows get a side rail and a readable column.

The app controls the Sovra window only, not your operating system, files, or shell. It
matches the native iPhone and iPad app (SovraiOSNative, not yet public) screen for screen.

## Quick start

No Play Store build or APK release is published yet; [build from source](#build-from-source).

<table>
  <tr>
    <td width="33%" valign="top"><b>1. Show the code</b><br>On your computer, in Sovra: <b>Skills → Use Sovra from your phone</b> (or <code>/remote-control</code>).</td>
    <td width="33%" valign="top"><b>2. Scan it</b><br>In the app, press <b>Scan the code</b>, or open the <code>sovra://remote-control</code> link on the phone. The code works once and expires after five minutes.</td>
    <td width="33%" valign="top"><b>3. Just open the app</b><br>Next time it connects by itself. Your phone stays paired.</td>
  </tr>
</table>

If the app says **Turn on phone control** or **Open Sovra on your computer**, run the skill
again: phone access switches off whenever Sovra restarts. To revoke a phone, choose
**Forget** for it in Sovra on your computer. **Settings → Forget this computer** on the
phone only removes the computer from the phone.

### Build from source

You need JDK 17+, the Android SDK (compileSdk 37) and NDK, Rust through rustup, and
`cargo-ndk`. The Rust transport lives in [SovraiOS](https://github.com/Sovra-AI/SovraiOS)
(`modules/sovra-remote/rust`), one crate for both apps, so clone it alongside (or set
`RUST_CRATE` to that folder):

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

Debug builds use the id `ai.sovra.remote.native`, so they sit beside a development build of
the SovraiOS code on Android; release builds use `ai.sovra.remote`. See
[Development](docs/development.md).

## Status and data boundaries

The app is under active development. Read the [changelog](CHANGELOG.md) for changes and
the [documentation](docs/README.md) for current behavior.

<details>
<summary><b>What the app can reach, and what it keeps</b></summary>

- The phone talks only to the computer it paired with. It uses Iroh QUIC with that
  computer's key pinned, directly or through Iroh's encrypted relays, so relays and address
  lookup see connection metadata but not content.
- The pairing link is a single-use bearer invitation. The app never logs or stores it and
  drops it from the launching intent once read.
- The phone key is encrypted with an Android Keystore key and excluded from backups and
  device transfer.
- The app works only while it is open on screen. It cannot wake a closed app or a sleeping
  computer, and there are no push notifications.
- Replies are read from the labels Sovra gives each message, so they show as text with
  Sovra's formatting. Desktops without those labels fall back to the plain text inside the
  conversation.

See [Security](SECURITY.md) for reporting and the
[desktop phone-control contract](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md)
for the protocol.

</details>

## Development

| Command | Purpose |
| --- | --- |
| `scripts/build-rust.sh` | Build the shared Rust transport and generate the Kotlin bindings |
| `./gradlew :app:testDebugUnitTest` | Protocol tests against the desktop fixtures; must pass before every commit |
| `./gradlew :app:connectedDebugAndroidTest` | UI tests on a device or emulator (the first-run tour) |
| `./gradlew :app:installDebug` | Debug build and install on a device or emulator |

See [CONTRIBUTING.md](CONTRIBUTING.md) for the pull request workflow and
[AGENTS.md](AGENTS.md) for engineering rules.

### Architecture

Protocol decisions are pure Kotlin in `protocol/` and are unit-tested. The shared Rust
crate only moves bytes. Compose screens render state from `data/RemoteStore`.

```mermaid
flowchart LR
  ui["ui: Compose screens"] --> store["data: RemoteStore, Storage"]
  store --> client["protocol: RemoteClient"]
  client --> native["shared Rust transport (SovraiOS)"]
  native -->|"Iroh QUIC, sovra/remote-control/1"| desktop["SovraHarness desktop"]
```

Read [Architecture](docs/architecture.md) for the layers and the rules the client enforces.

## Documentation

| Guide | Covers |
| --- | --- |
| [Development](docs/development.md) | Prerequisites, builds, tests, and the project layout |
| [Architecture](docs/architecture.md) | Layers, protocol rules, pairing, and secrets |
| [Test parity](docs/test-parity.md) | Each SovraiOS test and the Android test that covers it |
| [Documentation index](docs/README.md) | All guides |

## Contributing and support

Bug reports, feature requests, documentation improvements, and code contributions are
welcome. Search [existing issues](https://github.com/Sovra-AI/SovraAndroid/issues) before
opening a new one, and follow [CONTRIBUTING.md](CONTRIBUTING.md) when submitting a pull
request. Include your app commit, device and Android version, desktop version, and
reproduction steps; remove pairing links, credentials, and personal data from logs and
screenshots.

Follow the [Code of Conduct](CODE_OF_CONDUCT.md) in project spaces. Report
vulnerabilities using [SECURITY.md](SECURITY.md), without posting exploit details in
public issues.

## License

[LICENSE](LICENSE) is Sovra's Sustainable Use License, Version 1.0, with Sovra as the
licensor. This is a fair-code license with use and distribution restrictions, not an OSI
open-source license. It applies to source on `main`; the license excludes other branches.
Files with `.ee.` in their name or `.ee` in their directory name are covered separately by
[LICENSE_EE.md](LICENSE_EE.md). Third-party components, such as the Gradle wrapper, retain
their own licenses.
