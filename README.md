<p align="center">
  <img src="assets/branding/sovra-logo.svg" alt="Sovra logo" width="160">
</p>

<h1 align="center">SovraAndroid</h1>

<p align="center">
  Use Sovra on your computer from your Android phone.<br>
  Native Kotlin and Jetpack Compose, with a Rust transport shared with iOS.
</p>

<p align="center">
  <a href="#quick-start">Getting started</a>
  ·
  <a href="docs/README.md">Documentation</a>
  ·
  <a href="https://github.com/Sovra-AI/SovraHarness">SovraHarness</a>
  ·
  <a href="https://github.com/Sovra-AI/SovraiOS">SovraiOS</a>
  ·
  <a href="CONTRIBUTING.md">Contributing</a>
  ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

Pair once by scanning a code shown by [SovraHarness](https://github.com/Sovra-AI/SovraHarness)
on your computer. After that, opening the app connects to that computer by itself, on the
same Wi-Fi or over mobile data, end-to-end encrypted.

> **License:** Source on `main` is available under Sovra's Sustainable Use License.
> This is fair-code: source-available, and not an OSI open-source license.
> Enterprise files have separate terms. See [License](#license).

## What you can do

- **Run a project from Chat.** With [project chat on your computer](https://github.com/Sovra-AI/SovraHarness/pull/148),
  try `@Kitchen project help`. Save a note with `@Kitchen add note Budget: Allow 500`
  or `/note @Kitchen Budget: Allow 500`. If the computer declines the request,
  check its explanation and edit your draft before trying again. You can keep
  typing while you wait. Your edits stay in Chat.
- **Turn a note into a follow-up.** Send `@Kitchen create meeting: Weekly`, then
  `@Kitchen link note Budget to meeting Weekly` to copy the note once.
  Send `@Kitchen add note to meeting Weekly: Action: Call Malik`, then
  `@Kitchen add actions from meeting Weekly` to put the task on the board.
  Get everyone's permission and start any recording on the computer.
- Open **More → Projects**, select a project and switch between its **Chats**,
  **Artifacts**, **Meetings**, and **Tools** tabs. Wide screens (`>= 560 dp`)
  show the projects list beside the workspace, and wide project chats keep the
  same 4-tab project pane beside your conversation (with **All chats** to switch
  back to regular history). On compact screens, the project bar above Chat
  opens **Chats**, **Artifacts**, **Meetings**, or **Tools** directly.
  - **Chats:** search project chats or tap **New project chat**.
  - **Artifacts:** filter by type, read inline with **Part N** indicators,
    **Next part** / **Previous part**, and **Copy text** (hidden when content
    is empty or holds a pairing link).
  - **Meetings:** view, create, edit, resolve conflicts, and add board cards
    directly inside the project without losing an unsaved draft.
  - **Tools:** run quick lookups (**Project board**, **Project status**,
    **Files & sources**, **Project notes**, **Reminders**, **Recordings**),
    stage quick drafts (**Add a to-do**, **Write a quick note**) without
    auto-sending, or open project controls on your computer.
- Open **More → Artifacts** for the whole library. Search by name or filter
  by project and type. On wide screens, select an artifact on the left to read
  it inline on the right. Tap a result to read saved text, a note, a meeting,
  extracted file text or a folder listing. Use **Next part** for longer text.
  Recording details are visible here. Play recordings on the computer.
- To reuse saved work, tap **Add to project** or **Manage projects**. Choose
  a project and confirm the change. **Remove link** keeps the saved work.
  A project always includes work from its own chats. If the connection drops,
  refresh before trying again. On older versions, tap the computer icon to
  reach the existing computer controls.
- Open **More → Meetings**, choose a project and tap **New meeting**. Type a title
  and notes. Tap **Add action**, or write “Alex will send the quote” on a line of
  its own. Review the suggested cards, then tap **Save and add cards**. Turn off
  the board switch to save just the notes. Previously skipped actions stay off
  when you reopen the meeting. Open a saved meeting to edit it or
  check the status of its cards.
- For a reminder, write “Todo: Call Malik tomorrow at 9am” in the notes. Times
  follow your computer. Turn on notifications on your phone to receive alerts.
  From Chat you can also type `@`, choose a project and finish the message with
  “Add todo to call Malik tomorrow at 9am”. For a one-word project, try
  `@Kitchen add todo to call Malik tomorrow at 9am`. Tap **Send** when ready.
  If the computer can’t open the project or needs you to remove an attachment,
  the phone shows the reason and keeps your draft in the original chat. If
  delivery is uncertain, check the computer before sending again.
- A lost save reply offers **Check save**. If someone changed the notes, compare
  their version with your draft before choosing which to keep. Save your draft
  before closing the app or switching computers.
- In Chat, type **group** and press **Send** or Enter. You can also ask “Can you see the group I created?” The guide lists your Sovra groups on the paired computer. Tap **Open Groups** to go there directly. Older computers may offer editable examples such as **Invite someone**. Review the message and tap **Send** when ready. To ask about a WhatsApp or Telegram group, name the app.
- Type `/` in Chat to browse all enabled skills on your connected computer. Type `/find` to look for **Find and open a file**. The skill must be installed and enabled on that computer.

- **Find and open a file** with `/find-and-open ticket.pdf`. Connect the folder on your computer first. Tap the filename in Artifacts to open it in an installed app or save a copy.

- **Chat:** tap the bubble to start a fresh conversation. Read the conversation as bubbles with Sovra's formatting, write a message that
  is typed through Sovra's real chat box, pick `/` skills, and tap **Stop**. Tap **+** to take a photo, choose from your photo library, or open the computer’s files, helpers and thinking controls. Tap the microphone to dictate into your draft, then review it and tap **Send**.
  Tap **Change** beside the current model to scroll through your choices. Type a model
  or provider name and tap **Search** to search all connected models.
  Clear the search to see the full list again. Tap a model to switch or **Cancel change**
  to keep the current one. Your unfinished message stays in Chat. With older desktop
  versions, search filters the names already loaded. Tap **Show more models** to load more.
- **Code:** follow Sovra's coding helper as it works in a project on your computer: what
  you asked, what it wrote, and each step with the change or output behind it. Allow or
  decline a step, answer its questions, send the next request, **Stop** it, **Undo
  changes**, **Run** the project, read the files and what changed in them, and start in
  one of your projects. Tap the project at the top to see other folders and their sessions.
  **New project** lets you browse or create a folder on the computer. If you have a request
  waiting, check the folder before tapping **Start here**. When the keyboard leaves little room,
  **Review request** reveals the approval without losing your unfinished message.
  Use **Show details** to inspect the exact step. **Allow** approves one step.
  **More choices** reveals any wider permissions the computer offers, with an explanation
  of which future steps they cover. **Fewer choices** closes them without answering.
  Visual progress appears inside the Code conversation as a page or picture changes.
  Tap **Open website** to use a finished HTML app on your phone. A wide Code screen
  shows the result beside the conversation. You can also save a copy.
  A session's goal shows above the message box with **Pause**, **Resume** or **Clear**. When
  you give a session with a goal more words, Code asks whether to **Add to its current goal**
  or **Start it as a separate goal**. **More** (the gear above the conversation) shows the
  session's name (tap it to rename), folder, and any branch, goal and worktree reported by
  the computer. **How it works** shows who does the coding,
  the model, how much it thinks and how much it asks, each a row you tap to change. A change
  made while the helper works says when it takes hold, right under its row. **Saving your
  work** says what changed since the last save and offers **Save a checkpoint…** and **Try
  an idea on a new branch…**. **Advanced** opens with one tap for everything else, and
  **Archive this session** sits apart and says that its work is kept.
- **Project Git** is available from **Sessions** after you choose one project on an updated
  computer. Tap **Git** to see the current branch, worktrees and who’s working in each.
  Tap **Review changes** to see the commits and files that would come into the current
  branch. Add a checklist if you need one. You can ask a helper in an idle session on that branch
  to check it, read the reply in Sessions, then review the branch again. Confirm that
  you’ve followed the checklist before **Merge now**. Only committed changes count.
  **Pull updates** asks separately before downloading from the tracked branch and
  updating the project if it can move forward without a merge. Neither action pushes.
- Tap **Sessions** at the top of any page to see your coding conversations.
  Each session has a helper. Tap **All projects** or the current project
  to switch folders. The list shows that folder’s sessions and shared goals. **See all** brings
  back requests in other projects. A fresh **New session** form suggests the selected project.
  Each card shows where the session works, its branch and how many files changed when available.
  Tap the folder row for the full project and worktree paths. Allow or
  decline a step, answer a question, send a message, stop one, or start another.
  Each card shows your last message, what the helper is changing and its formatted reply.
  Tap **Send now** to send a waiting message. If work stopped early, the card explains why.
  A session working in its own copy of the project asks you to confirm **Bring into project**, says what
  stands in the way and which files, and offers to fit its work to the project or update its
  copy. **Save these changes…** saves the project's unsaved changes only after you confirm
  the computer's own question, which lists every file.
  Sessions started on one shared goal are grouped under "Goal: …", above the others.
  The conversation shows the session number, title, helper and goal.
  Choose **Antigravity** under **New session → Helper** or **Code → More → Who does the coding**
  when your computer says it’s ready. If it appears under **Not ready yet**, set up
  [Google Antigravity CLI](https://antigravity.google/docs/cli/acp/) on the paired computer.
  If an older desktop cannot switch an existing session’s helper from your phone, choose
  it on the computer or update Sovra there.
  **New session** says what is missing while **Start** is unavailable, and keeps what you wrote
  and chose when the computer cannot start the session, with the computer's reason. What you
  wrote on Sessions is still there when you leave the page and come back.
  Tap **New project** to browse the computer, then **Open this folder** or **New project here**.
  **Choose a folder…** does the same inside **New session**. New session also lists helpers that are not ready yet, and
  says when a project cannot give sessions their own copy yet.
- **Sovra's window closed on the computer:** Sovra and its sessions keep running there, and
  Sessions and the bell keep working on the phone: allow a step, answer, message, stop or start
  a session. The other pages say "Sovra’s window is closed on your computer. Your sessions are
  still running.", with a **See your sessions** button, and come back by themselves when the
  window opens; pull down to look again at once. **Open** on a card is unavailable meanwhile,
  because it shows the session in that window.
- **What needs you:** opening the app shows it at the top of the page, with one **Open** button
  that goes straight to the session's question or step.
- **Notifications:** the bell shows the computer's notifications, and the phone can show them
  as its own. Tap one to go to that session.
- **Chats:** browse and search the computer's saved chat list even when its sidebar
  is closed. On wide screens, history sits beside the conversation; it yields as
  the window narrows or text grows. Older computers use the sidebar-based list.
- In **Skills**, pick a chat skill or tap **Help and examples** beside a workspace. In Chat, type just the skill name or a command such as `/groups`, then tap **Send** to see its guide. Tap **Help** beside a selected skill to reopen the guide. Opening it preserves an unfinished draft.
- Tap **Use skill** to select a skill. A grey example in the empty message box disappears when you type. The example is never sent. Skills that only open a page take you there directly. Send or remove attached files before opening a page. Clear any unfinished text before choosing an example that fills the message box.
- Some skills need a helper on the paired computer. Keep Sovra open there and tap **Install** or **Connect** in the guide. Follow the progress or finish setup on the computer if prompted. If updates stop, tap **Check status** to see what happened.
- **More:** every other part of Sovra (Projects, Schedules, Models, Settings…) and the pages a
  `/` command opens, such as `/help`, rebuilt as phone screens: text, buttons as rows,
  switches as switches, and a typing bar for text boxes. No pictures of the computer.
  From 560 dp wide, the list stays beside mirrored pages. Projects and Artifacts use the full pane. On smaller screens, tap
  **Options** to return to the list.

Chat shows team progress, helper names, and research or work steps as they update on a compatible computer.

To check a project document, first link the folder on the computer. In the project's
conversation on your phone, ask “What is the deadline in the linked documents?”
When the computer supplies references, match a number such as `[1]` to the filename and
lines under **Document references**. The names identify the source without opening the file
or granting the phone access to a folder. If you see a note asking you to check the passages,
the reply didn’t specify which passages support each claim. **Copy answer and references** copies the complete
reply to the phone’s clipboard, including the references. If the reply ends in an ellipsis
and the references are missing, pull down to refresh or check the conversation on your computer.

Pull down on Chat, Code, Chats, Skills, More, or the connection page to ask the computer
for a new view. Settings, the tour, pairing, and an open workspace do not, because a pull
would not load a new list and reloading a workspace would drop unsaved writing.

A short tour runs the first time the app opens; Settings → **Show the tour again** replays it.
Phones get a bottom tab bar; tablets and wide windows get a side rail and a readable column.
An open plugin workspace keeps its unfinished notes and reading position when you
rotate or resize the phone. Saved workspace data remains on your paired computer.

The app controls the Sovra window only, not your operating system, files, or shell: on the
Code tab it reads and presses what Sovra's own Code page shows. It
matches the native iPhone and iPad app (SovraiOSNative, not yet public) screen for screen.

## Quick start

### Use the app

No Play Store build or APK release is published yet; [build from source](#build-from-source).

1. In Sovra on your computer, open **Settings**, enter a **Computer name** like **Work** or **Personal** and choose **Save name**.
2. Choose **Use Sovra from your phone**. If you don’t see a code, choose **Start phone control** or **Pair another phone**.
3. On your phone, tap **Scan the code** or open the `sovra://remote-control` link.
   The code works once and expires after five minutes.
4. Next time, open the app and it connects by itself. Phone access stays on across
   restarts of Sovra until the last phone disconnects.

When a reply starts, Chat shows “Sovra is thinking…” until the computer
shares a progress message. If the connection drops, keep the app open. It keeps the last view and
tries to reconnect automatically, even if you switch tabs during a refresh.
A reply that finishes on the computer can appear when the connection returns.
If the phone lost confirmation of a message or tap, check the chat or session
before trying again. Sovra won’t send that input twice on its own.

You can change the name any time in **Settings** on the computer.
Your phone picks up the new name the next time it connects.

On your phone, tap the computer name at the top and choose **Add a computer**.
Scan the code on the other computer. Tap the name again and choose **Switch to Work**
or **Switch to Personal**. These choices are also in **Settings**. Even if the
selected computer is offline, you can switch back.

Only the selected computer opens. Each computer keeps its own chats and work.
Unsent Chat, Code and session text stays separate while the app is running. Computers
with the same name get a number, like **Work (2)**.

Choose **Settings → Disconnect** on your phone (it asks first and says what it does) or
**Disconnect** beside its name on the computer. To reconnect, scan a fresh code. If the computer cannot confirm
removal, the phone clears its local pairing and asks you to check the computer.
Disconnect the phone there if it is still listed.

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

- The phone talks only to the computer it paired with. It uses Iroh QUIC with that
  computer's key pinned, directly or through Iroh's encrypted relays, so relays and address
  lookup see connection metadata but not content.
- The pairing link is a single-use bearer invitation. The app never logs or stores it and
  drops it from the launching intent once read.
- The phone key is encrypted with an Android Keystore key and excluded from backups and
  device transfer.
- Notifications come from your computer over the paired connection, not from a push service.
  **Turn on notifications** is one switch: Android asks for permission, and the phone stays
  connected so they arrive with the app closed too. It says so in a quiet notification with a
  **Stop** button. It uses some battery, Android may delay notifications while the phone
  sleeps, and no other phone can use Sovra on that computer meanwhile.
- With it off, what needs you is at the top of the app when you open it, and the app connects
  only while it is on screen. It cannot wake a sleeping computer.
- Replies are read from the labels Sovra gives each message, so they show as text with
  Sovra's formatting. Desktops without those labels fall back to the plain text inside the
  conversation.

See [Security](SECURITY.md) for reporting and the
[desktop phone-control contract](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md)
for the protocol.

## Development

| Command | Purpose |
| --- | --- |
| `scripts/build-rust.sh` | Build the shared Rust transport and generate the Kotlin bindings |
| `scripts/pr-ci --preflight` | Check [build inputs and emulator architecture](docs/development.md#checks) before queueing. On Windows use `py -3 scripts/pr-ci --preflight` with Git for Windows. |
| `scripts/pr-ci` | Build one architecture for [small, medium and large MCP checks](docs/development-mcp.md#pr-checks) on one emulator |
| `./gradlew :app:testDebugUnitTest` | Optional protocol tests against desktop fixtures |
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

## Screens from your computer

A screen you build in Sovra on your computer with `/build-ui` runs only there. On the
phone, the questions Sovra asks before building arrive as a message you can answer in your
own words, and a saved screen opens as a short description of what it shows. Open it in
Sovra on your computer to use it.

## Installed plugin workspaces

Install and approve a workspace plugin in Sovra on your computer. On your paired
phone, open **Skills** and choose its workspace. The same installed page and saved
data are available without another installation. The computer must be running with
phone access enabled. Close and Reopen ask only when the page has something unsaved; a failed
connection keeps your draft and never automatically retries a write. The plugin
template's market example offers candlesticks, volume, a watchlist and notes using
clearly labelled fictional sample prices.

The native build pins its shared transport in `transport-revision.txt`. Builds verify that
revision before generating bindings.

In Chat, use `/deep-research` followed by a question to read the report. Review WhatsApp and Telegram drafts with **Send** or **Cancel**. Open **Expired drafts** and choose **Review again** for a fresh review. Terminal requests show their own permission choices.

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
