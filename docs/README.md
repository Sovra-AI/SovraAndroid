# Documentation

SovraAndroid is the native Android app for controlling Sovra on your computer. These guides
describe the current checkout. Start with the [project README](../README.md) for
installation and the [changelog](../CHANGELOG.md) for release history.

The desktop owns the phone-control protocol. Its contract is
[SovraHarness `docs/remote-control.md`](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md).
The native iPhone and iPad app with the same screens is
[SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative). The shared Rust transport
crate (`modules/sovra-remote/rust`) lives in [SovraiOS](https://github.com/Sovra-AI/SovraiOS).

## Start here

- [Project README](../README.md): a short overview, and how to build the app.
- [Using the app](using-the-app.md): pairing, every page, photos and voice, notifications, and privacy.
- [Development](development.md): prerequisites, builds, tests, and the project layout.

## Develop and test

- [Contributing](../CONTRIBUTING.md): issues, branches, pull requests, and required checks.
- [Development](development.md): the Rust transport, Gradle builds, and generated files.
- [Google Play release](play-store.md): the signed bundle, the upload key, and the Play Console steps.
- [Test the running app through MCP](development-mcp.md): let a coding assistant inspect and
  operate the debug build on a phone or emulator.
- [Test parity](test-parity.md): each SovraiOS Jest test and the Android test that covers it.
- [Documentation maintenance](documentation.md): writing and checking these guides.

## Understand the implementation

- [Architecture](architecture.md): layers, protocol rules, pairing and secrets, and tests.

See [Security](../SECURITY.md) for vulnerability reporting and
[Code of Conduct](../CODE_OF_CONDUCT.md) for participation expectations.
