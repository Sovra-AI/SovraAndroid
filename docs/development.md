# Development

This guide covers building the app from source, the tests that gate a commit, and where code
lives. Engineering rules for humans and coding agents are in [AGENTS.md](../AGENTS.md).

## Prerequisites

| Needs | Notes |
| --- | --- |
| JDK 17+ | For Gradle and the Android Gradle Plugin |
| Android SDK and NDK | compileSdk 37; `scripts/build-rust.sh` uses `ANDROID_HOME` and the newest NDK unless `ANDROID_NDK_HOME` is set |
| Rust through rustup | `rustup target add aarch64-linux-android x86_64-linux-android` |
| `cargo-ndk` | `cargo install cargo-ndk` |
| Transport checkout | Holds the shared transport crate; point `RUST_CRATE` at its `modules/sovra-remote/rust`, or check it out next to this repo as `../sovra-remote-transport` (or `../SovraiOS`) |

## Build and run

```sh
# Finds ../sovra-remote-transport (or ../SovraiOS) by itself; otherwise set RUST_CRATE.
scripts/build-rust.sh                           # arm64-v8a: phones and Apple-silicon emulators
ABIS="arm64-v8a x86_64" scripts/build-rust.sh   # also Intel emulators
./gradlew :app:installDebug                     # id ai.sovra.remote.native
```

The script builds the shared Iroh transport with `cargo-ndk`, copies `libsovra_remote_ffi.so` into
`app/src/main/jniLibs/`, and generates the Kotlin bindings into `app/src/main/java/uniffi/`
with the host-only generator in `tools/uniffi-bindgen/` and the renames in `uniffi.toml`.
Rerun it after the transport crate changes.

Debug builds use the application id `ai.sovra.remote.native`; release builds use
`ai.sovra.remote`.

## Checks

Before queueing a PR build, run `python3 scripts/pr-ci --preflight` in the
reviewed candidate. It checks the JDK, NDK and target architecture without
building the app. It also locates a clean transport crate matching the exact
commit in `transport-revision.txt`. An explicit RUST_CRATE must match. With
no override it checks a sibling `sovra-remote-transport-pin-<first seven SHA digits>`
then the regular sibling checkouts. It never switches or edits a checkout.
The build repeats this quick check. Follow [Desktop dependency](../AGENTS.md#desktop-dependency)
for the separate question of whether a running desktop is needed.

Set ANDROID_HOME and JAVA_HOME for the Android SDK and Gradle JDK.
For a running emulator, set SOVRA_ANDROID_DEVICE to its serial. A physical
device or mismatched ABIS value stops the build. To build before booting
the emulator, leave SOVRA_ANDROID_DEVICE unset. The default is the native
architecture of the build host. Set `ABIS=x86_64` or `ABIS=arm64-v8a` when
the planned image has a different architecture. Keep these choices through
the build. The PR APK contains only the selected architecture. Regular debug
and release builds still support both.

For trusted PRs run `scripts/pr-ci` with Bash and Python 3.9+ on macOS or
Linux. On the shared Mac queue it through the heavy runner. On Windows
install Git for Windows and use `py -3 scripts/pr-ci --preflight` then
`py -3 scripts/pr-ci`. Set GIT_BASH to Git's `bin/bash.exe` if installed in a
custom location. The same Bash transport script and Gradle wrapper run on
all platforms. The wrapper reserves the Cargo cache
while generating bindings. It uses `Sovra/PR/android` under `~/Library/Caches`
on macOS, the XDG cache directory on Linux or LOCALAPPDATA on Windows.
A busy cache fails early.
Set an absolute CARGO_TARGET_DIR for a private cache.

Gradle uses its build and configuration caches for the debug APK. The wrapper
omits release signing variables from the debug build. Install it once with
`adb -s "$SOVRA_ANDROID_DEVICE" install -r app/build/outputs/apk/debug/app-debug.apk`.
Complete [the three MCP checks](development-mcp.md#pr-checks) on this emulator.

### Optional checks outside PR processing

```sh
./gradlew :app:testDebugUnitTest              # protocol and screen-reader tests (JVM)
./gradlew :app:connectedDebugAndroidTest      # UI test on a device or emulator
```

`app/src/sharedTest/` holds `FakeDesktop`, the in-memory desktop shared by the unit tests and
the device tests. `ScreenGalleryTest` uses it to render every remote screen in light and dark
and save PNGs for review without a paired computer. It runs only when asked:

```sh
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e gallery true -e class ai.sovra.remote.ui.ScreenGalleryTest \
  ai.sovra.remote.native.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/ai.sovra.remote.native/files/gallery/
```

`ConnectionGalleryTest` does the same for every state of the connection (connecting, cannot
reach, phone control off, busy, update needed, not recognised, and the banner over content):
pass `-e gallery connection -e class ai.sovra.remote.ui.ConnectionGalleryTest`.

`WorkflowsGalleryTest` captures the workflow pages, every way a try can end, every kind of
question and the plan card, against a test computer that answers with the desktop's own example
messages. Pass
`-e gallery workflows -e class ai.sovra.remote.ui.WorkflowsGalleryTest`. Add `-e look dark` for the
dark theme and `-e name small` to put a word in front of each picture's name, so that pictures of
several sizes can be kept side by side. Set the size of the screen first with
`scripts/pr-screen small`, `medium` or `large`, and larger text with
`adb shell settings put system font_scale 2.0`. Set both back afterwards.

To walk through the same pages with Development MCP, add
`-e hold true -e class ai.sovra.remote.ui.WorkflowsGalleryTest#waitsForDevelopmentMcp`. The app
opens on **More** and stays open for up to 15 minutes, until this command ends it:

```sh
adb shell run-as ai.sovra.remote.native touch files/workflows-mcp/finished
```

It then writes every press that reached the test computer to `workflows-mcp.txt` in the app's
external files folder, so that you can see that each one was sent once.

To see both versions of the glass (`ui/Glass.kt`) by hand, switch battery saver on and off, or
**Allow window-level blurs** in Android's developer options.

Use these tests for focused development. The connected test installs and then uninstalls the debug app, so pair it again
afterwards. These checks run locally;
there is no GitHub pipeline.

## Software keyboard and rotation regression

On an explicitly owned emulator, enable its software keyboard and queue
`CI=true SOVRA_ANDROID_DEVICE=emulator-<port> python3 scripts/test-adaptive-keyboard.py`
with the shared-Mac heavy runner. Set `ANDROID_HOME` to the installed SDK.
The caller owns emulator startup, shutdown and deletion. The script builds and
installs the debug app and instrumentation tests; never use it on a personal device.

Development MCP types an unfinished Code request, rotates the real MainActivity,
opens Review request, scrolls to the approval choices, refocuses the draft, rotates
back, and taps the conversation area above the composer to dismiss the keyboard.
Native assertions wait for settled IME insets and verify no **Hide keyboard** button
is shown, along with the draft, visible text, 44 dp targets and zero desktop mutations. Only the
computer is a fixture. The test skips unless this driver explicitly enables it.
Full-screen images, app captures, geometry and logs land in `build/adaptive-keyboard/`.
Inspect the screenshots too: a passing check using transient keyboard geometry is
not evidence that the settled layout is usable. This does not replace the ordinary
unit gate or broader device, text-size, theme and real-computer checks.

## Stack

| Concern | Choice |
| --- | --- |
| App | Kotlin 2.5, Jetpack Compose (BOM 2026.12.00), AGP 9.5, compileSdk 37 (minor 1), minSdk 26, targetSdk 36 |
| QR scanning | CameraX and ZXing |
| Secure storage | Android Keystore AES key encrypting the phone key in private preferences |
| Transport | Shared Rust crate `modules/sovra-remote/rust` from [SovraiOS](https://github.com/Sovra-AI/SovraiOS) (Iroh 1.4.1 QUIC, same version as the desktop), bound with uniffi's Kotlin generator |
| Tests | JUnit for the protocol and screen readers ([test parity](test-parity.md)); Compose UI tests on a device: the first-run tour, and a screen gallery on request |

Dependency versions live in [gradle/libs.versions.toml](../gradle/libs.versions.toml).

## Layout

| Path | What |
| --- | --- |
| `uniffi.toml` | Kotlin-only renames for the shared transport's bindings (`close` and `message` clashes). |
| `tools/uniffi-bindgen/` | Host-only generator for the Kotlin bindings. |
| `app/src/main/java/ai/sovra/remote/protocol/` | Pure Kotlin protocol: wire contract, pairing ticket, client, and the readers for Sovra's screens. |
| `app/src/main/java/ai/sovra/remote/notify/` | Notification planning (`Plan.kt`), Android notification posting, and the opt-in `KeepConnectedService`. |
| `app/src/main/java/ai/sovra/remote/data/` | Storage, the native transport, caches (`MapTileCache`, `MediaCache`), audio player, and app state. |
| `app/src/main/java/ai/sovra/remote/ui/` | Compose screens and the Material 3 Expressive Sovra theme (`Theme.kt`, `Layout.touch = 48.dp`). |
| `app/src/test/` | JUnit tests and the desktop fixtures. |
| `app/src/androidTest/` | Compose UI tests that need a device or emulator. |
| `scripts/build-rust.sh` | Builds the transport and generates bindings. |
