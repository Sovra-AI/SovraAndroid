# Documentation

SovraAndroid is the native Android app for controlling Sovra on your computer. These guides
describe the current checkout. Start with the [project README](../README.md) for
installation and the [changelog](../CHANGELOG.md) for release history.

The desktop owns the phone-control protocol. Its contract is
[SovraHarness `docs/remote-control.md`](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md);
the native iPhone and iPad app with the same screens is SovraiOSNative, which is not yet
public.

## Photos and voice in Chat

Tap **+** and choose **Take photo** or **Photo library**. Choosing a photo adds a resized copy to the open chat on your paired computer. You can remove it, add a question, or send the photo on its own. If the photo needs a picture-reading model, Sovra opens the model picker. Use **Show more** below the list to reach further models, then tap a model's name to use it for pictures. **Choose a picture model** reopens it from the draft. Your photo stays in the draft. Both the phone and computer need a version with phone photo support. **Files, helpers and thinking** opens the options offered by the computer.

Tap the microphone and speak. Review the words in the message box and tap **Send** when ready. Cancel dictation to keep the original draft.

## Start here

- [Project README](../README.md): a short overview, and how to build the app.
- [Using the app](using-the-app.md): pairing, every page, notifications, and privacy.
- [Development](development.md): prerequisites, builds, tests, and the project layout.

## Develop and test

- [Contributing](../CONTRIBUTING.md): issues, branches, pull requests, and required checks.
- [Development](development.md): the Rust transport, Gradle builds, and generated files.
- [Google Play release](play-store.md): the signed bundle, the upload key, and the Play Console steps.
- [Test the running app through MCP](development-mcp.md): let a coding assistant inspect and
  operate the debug build on a phone or emulator.
- [Test parity](test-parity.md): each SovraiOS test and the Android test that covers it.
- [Documentation maintenance](documentation.md): writing and checking these guides.

## Understand the implementation

- [Architecture](architecture.md): layers, protocol rules, pairing and secrets, and tests.

See [Security](../SECURITY.md) for vulnerability reporting and
[Code of Conduct](../CODE_OF_CONDUCT.md) for participation expectations.

Tap a picture or filename under a sent chat message to open it on your phone. Your paired computer supplies the file. If your phone cannot preview the format, you can save a copy. Older attachments may open as their saved picture or extracted text.
