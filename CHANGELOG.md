# Changelog

All notable changes to SovraAndroid are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and versions follow
[Semantic Versioning](https://semver.org/). No store release is published yet.

Add entries under **Unreleased** as part of the change that introduces them.

## [Unreleased]

- **Code on the phone puts the conversation first.** The project's name and one round button float over it. The button opens everything in the project: **Files**, **Review changes**, **See it running**, **Git**, **Terminal** and **More**, each with a line that says what it is for. Finished steps in a row fold into one line such as **Read 4 files**. A finished request shows a card with **Open it**, **See changes** and **Undo**. What needs your OK says in plain words what the helper wants to do. Attach, undo, run, the AI model and how much the helper may do are behind **+** in the message box. You can now send the helper more words while it works. Files and settings take one tap more than before on a phone. On a wide screen they still take one, and stand beside the conversation.
- **Git in Code is the full Git page.** Branches, worktrees, **Review merge** and **Pull updates** are on your phone, as in **Sessions → Git**, and nothing moves on your computer.
- **Code finds its way back.** When your computer shows Git, its sessions, New session or your running project in its place, your phone brings the conversation back there. Before, you could be stuck. A session you open from **Sessions** now shows on your computer too, and a project you choose stays chosen.
- **Projects** in Code lists each project once and says which one needs you. Tap one to see its sessions. A request that waits for a project says what starts it and what only opens a project.
- **Runs on …** opens a page of its own for a project with a board: choose another board or computer, or set its address. **Rename** is behind the round button. **Review changes** also opens when Sovra's window on the computer is very narrow.
- An answer in your own words goes only to the step you wrote it for, and comes back to you when it did not reach the computer. What you typed stays with its session when you look at another page and when Android closes the app for a while, also when another session is open by the time you are back. You can always read what you allow, also with large text or in a low window, with **Stop** in reach.

- **Disconnect** says when words for Knowledge or meeting notes are not saved yet, as they are deleted from the phone.
- **Knowledge has a page of its own.** Open **More → Knowledge** for what Sovra knows, on one calm page: what waits for you, what is saved about you, your folders, the people you know, and how things connect. **Find anything…** looks through all of it while you type, best match first, and the tabs under it show one kind. It works while Sovra’s window on your computer is closed, and **Open Knowledge** is on the page that says so.
- **You can change what Sovra knows from your phone.** Tell it something new, correct a detail, or remove one; removing asks first. Sovra then stops using the detail, and its words and the chat it came from stay on your computer. **Open the chat** goes to that chat, in its project if it has one. Answer **Yes, save it** or **No** to what Sovra noticed, turn **Remember things from my chats** on or off, and read a folder again or stop that.
- **What you write for Knowledge is not lost.** It stays as **Not saved yet** when you go back, turn the phone, lose the connection or close the app. A change is sent once. If the answer is lost, the phone looks whether your words arrived and asks you before they are sent again. If a detail changed on the computer meanwhile, your words stay under what it says there now. An earlier version has **See what it says now**. If it was removed there, you can save your words as something new, and that detail opens.
- **Knowledge shows what is so now.** When you come back to the app or the connection is back, the page reads again what you see, and your place and your words stay. What was corrected or removed on the computer leaves the lists and the results, and older questions follow once you have answered the first ones.
- Folders are still added on your computer, and so is writing to somebody from **People**. The phone says so and has **Open on your computer**, which shows the page as before. While Sovra’s window there is closed, that button, **Open the chat** and **Open this project** are grey and the page says why. With an older Sovra on the computer, Knowledge says that it needs an update and has the same button.
- **Artifacts is a gallery.** The first page of each item looks out of a soft frame: lines of a letter, ticks on a list, rows of a table. Files, folders, recordings, pictures and web pages show their sign. Its name, when it was edited and its project stand below. Notes, files and folders show no time, because the computer only knows when their project changed. Two tiles sit side by side on a phone, four or six where there is room, one at very large text. On a wide screen the gallery has the whole width. With an open item beside it, the tiles become rows. Previews wait behind what you do, and go on by themselves when the connection is back.
- **Make something new, right from Artifacts.** One tap for a document, checklist, table, web page, picture, diagram or code opens Chat with the start of a sentence for you to finish. Nothing is sent. Words you typed are not replaced without asking. If a project’s chat is open, an ordinary new chat opens instead. **Other** only opens Chat.
- The kinds in **Artifacts** are tabs you swipe through under the search box, and the folder button beside the search box filters by project. The chosen project shows as “In Kitchen” under the search box, with a cross to clear it.
- An open item shows headings and lists laid out, at a comfortable reading width. **Copy** and **Projects** sit in a bar at the bottom on a phone and at the top beside the list. You can select text across paragraphs.
- In **Artifacts** the search, its tabs and the bar of an open item are of frosted glass, and the tiles and the text run on under them. In a low window or at large text a bar goes away as you read on and comes back when you scroll back.
- **Artifacts** keeps its place when you fold or turn the phone, and when you come back from an item.
- Refreshed `README.md`, `docs/`, `CONTRIBUTING.md`, `SECURITY.md`, `AGENTS.md`, and `.github/pull_request_template.md` to match SovraAndroid `0.23.0` (Material 3 Expressive and frosted-glass UI, floating bird button, searchable Settings, 5-tab Projects including **Boards**, Workflows, Groups, inline media and audio playback, OpenStreetMap places cards, deep research, and updated Kotlin 2.5 / `compileSdk 37` / `48 dp` touch target details). Distinguished [SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative) (native iPhone/iPad app) from [SovraiOS](https://github.com/Sovra-AI/SovraiOS) (shared Rust transport). Removed obsolete `docs/adaptive-layout-audit.md` and outdated screenshot `assets/store/play-phone-pair.png` (fresh store screenshots should be captured on an Android emulator or device host).
- **Settings** now has a search field. Type “dark”, “Wi-Fi” or a computer name to find a setting. Search reveals matching advanced options and clearing it restores your previous view. Longer labels and explanations wrap at large text sizes.
- **No bar at the top any more, and an empty chat that shows what Sovra can do.** Tap the bird for **Notifications**, **Sessions**, **AI model**, **Add a computer**, **Settings** and **Switch**. The bird shows how the phone is connected and, beside it, how much is new: unread notifications and sessions that wait for you. In Chat on a phone it floats at the top with **New chat**, goes away while you read on and comes back when you scroll up a little. It stays there only while something waits for you, not for news. On other pages it is beside the heading, and on wide windows at the top of the side rail. When a session needs you or the connection is lost, a short line in Chat says so, with one button.
- An empty chat says one thing Sovra can do. **Try it** puts the start of a message in the message box and sends nothing. **Something else** shows another idea, and each new chat starts on the next one, also with a computer that does not say which chat is open. Ideas for skills you switched off on your computer are left out. What needs you is said before any idea. **Later** puts that off, also while you are in Settings, until something new waits. While your computer cannot be reached, the empty chat says so and what to check.
- In Chat and Code the round buttons, the message box and the tab bar are of frosted glass, and the conversation runs on under them. Beside them its words fade out softly instead of ending at a hard edge. The newest message always stops above the message box, also with the keyboard open or a long draft. Files that are attached stand inside the message box. The glass turns solid before Android 12, with battery saver, when blur is switched off, on phones with little memory, and with high-contrast text on Android 16 and later. The tab bar is one rounded bar on every page.
- The model in use no longer takes a card above the message box. Change it with the bird, then **AI model**. Wide windows show its name quietly in the message box.
- Softer colours and round shapes. Most cards, rows and message boxes stand apart by tone instead of lines and shadows, in light and dark. Search boxes and other boxes to type in keep a clear edge. What waits for your OK stands on a light warm amber, in the dark theme on a deep one.
- **A project is one page.** Boards, chats, files and notes, meetings and artifacts stand under plain headings instead of four tabs. Everything takes one line: its name and one short word at the end, such as the day of a chat or the kind of an artifact. **See all** leads to the rest. **Add** and **Ask about this project** are always in reach, also beside a chat. With room for two panes, what you open stands beside the page.
- **Boards are the first thing on a project's page.** Each board is one line with its name, the dot of its colour and what is left on it, such as “3 tasks left”. Tap it to open it, and tap **New board** below to make another. A project can have up to 20. An open board shows **To do**, **In progress** and **Done**, side by side where there is room, with the names of all boards above them to go from one to the next. Tick a task off there, or open it to change its words, its reminder, its column or its board. You choose a reminder from a calendar and a clock instead of typing it. The three dots have **Name and colour** and **Delete this board**, which first tells you to move the tasks you need. Until your only board has had a task, the page says what a board is. Where you archive a task, it says that archived tasks can be brought back. An older computer still answers the two questions about boards and reminders in the chat.
- **What you write in a task is not lost.** It is still there as **Not saved yet** after you go back, open another project, switch computers or delete its board, for as long as the app runs. The name of a board stays in its box when the computer refuses it, and the phone asks before the name of another board replaces it. A change is sent once; if the answer is lost, the phone looks up what happened. If a task or a board is no longer on the computer, the phone reads the boards again and says what you can do. A new colour for a board no longer undoes a name that was changed on the computer. A new board never gets the ID of a deleted one, so the same name can be used again.
- TalkBack says when a task has moved, and how much is left on each board.
- What the phone writes for you and its examples say **task**, not “todo”, for example “Add a task to call Malik tomorrow at 9am”.
- The tasks of a meeting go to the board you choose, and to the first one if that is gone. The button says **Save and add tasks**.
- **Projects no longer mix.** The tasks of one project never show in another, also when an answer comes late. A search does not carry over to another project, and an unsaved meeting is always shown with the project it belongs to, once, as **Not saved yet**. Leaving it asks first: **Keep writing**, **Keep for later**, and last **Discard changes**. The phone no longer reports a lost connection when you leave a page while it loads.
- **Meeting notes you have not saved are not lost.** The phone keeps them when Android closes the app and when you switch to another computer, one meeting for each computer. They are still there as **Not saved yet** when you come back. They are removed when you save, discard them or disconnect that computer. Notes with a pairing link in them are kept only while the app is open.
- **Back leads to where you came from.** From a chat you opened on a project's page it leads to that page, where it closed the app before. From **Boards**, **Meetings** or **Artifacts** opened by the bar over a project's chat it leads back to that chat. The phone also keeps your place in **Projects** and **Artifacts** when it turns to the dark theme and when you come back from **Settings**.
- With very large text, a notice in a project stands under the back button and the title, and you can always reach its button.
- While the connection is lost, lists that are already loaded stay easy to read.
- A meeting without tasks no longer says “0 cards”. With no projects yet, a wide window says what a project is for.
- In **Projects**, **Artifacts** and **Meetings** the bird is in the heading row, as on the other pages with a heading. A long project name goes under the buttons, where more of it can be read.
- The bar over a project's chat has **Boards**, **Meetings** and **Artifacts**. The project's name there opens its page at the top.
- A meeting you have not saved no longer stands in the way in **More**. Tapping **More** again, or a command like `/help`, shows the list or the page you asked for and keeps your words. **Meetings** in **More** says **Not saved yet** and takes you back to them, and leaving the meeting there offers **Keep for later** too.
- With large text on a small phone the names in the tab bar keep one size and no longer touch each other, and the short line about what needs you is said to its end. In an empty chat the idea and **Try it** are in view without scrolling.
- The list of skills after `/` ends below the buttons at the top, also on a small phone with the keyboard open.
- In **More** the title and the bird stay in place while the list moves, and with large text its names are no longer split in two.
- While your computer cannot be reached, tap the bird to see when the phone tries again, or press **Try now** there. From Chat the bird also shows all that a session asks and the goal it works on.
- Follow deep research in Chat, expand steps and open sources on your phone. See which pages Sovra read, review progress if work stops and jump to the start of a long report.

- Synced **Workflows** with `SovraHarness #170` (`52e1e501`): merged `main` (Material 3 adaptive UI, foldables, Groups, Media, Maps, Projects), copied updated core workflow and phone fixtures byte-for-byte, parsed `chat`/`chats` beside workflow questions, hid the **Turn on** switch for manual workflows (`when.at_a_time == false`), and updated unit/UI test expectations (including too-long `not_ready` new-change refusal without `ask`).
- A message or another press is no longer refused as “stale” because it ended the phone’s own look at the computer a moment before that look was sent.

- The README follows the SovraHarness layout: a short overview with feature icons, three setup steps and the build instructions folded away. The full page-by-page walkthrough moved to [Using the app](docs/using-the-app.md).

- **Modern Material 3 Expressive visual design across every screen:** added tonal surface container tiers (`surfaceContainerLowest`..`surfaceContainerHighest`), custom `Typography` optical hierarchy, matching M3 `ColorScheme`/`Shapes`, `48 dp` minimum touch targets, Material ripple feedback on buttons, and inset-grouped `GroupedSection`/`GroupedRow` containers replacing stacked wireframe cards in **Settings**, **More**, **Notifications**, **Sessions**, **Git**, **Code**, **Chat**, **Projects**, **Chats**, **Skills**, **Onboarding**, and **Pair**.
- **Adaptive layouts for every Android screen size (320 dp phones, foldables, landscape, and tablets):** removed the `640 dp` clamp on **Code** and **Sessions**, fixed `CodePanes` so splits stay active at large `fontScale` (`660 dp` fixed threshold), computed `moreSplit`/`studioWide` from inner width after `NavRail`, lowered the Chat side-pane breakpoint to `840 dp`, added hinge-safe split gutters (`16–20 dp`, leading pane `<= 42%` on medium widths), synced bottom/rail active indicators when overlays are open, and added a 2-column crease-safe **Sessions** grid at `>= 620 dp`.
- **Rich Markdown & full Code workspace parity with SovraHarness `00c6e1a9`:** clickable safe `http`/`https` links, task-list checkboxes, nested lists, horizontal rules, fenced code headers with one-tap **Copy**, responsive tables; **Sessions** search, status/provider filter pills, and pull-to-refresh + Refresh button; **Git** search and `All`/`Worktrees`/`Other` filter pills; **Notifications** pull-to-refresh + Refresh button; and **Code** readout support for **Review changes** (`Mark reviewed`), inline session heading + **Rename**, queued/waiting messages (**Send now** / **Remove**), **Your project, running** live output status (computer-only notes), read-only **Terminal** with tab switcher and **Back to newest**, **Git branches, worktrees and history**, **More** checkpoint/branch/worktree/goal/services/board sections, **Undo**/**Redo**/**Attach**/**Fork**, and **Projects** saved counts + **Show all projects**.
- Open a project from **More → Projects**, with a two-pane split on wide screens (`>= 560 dp`) and a side-by-side project pane next to live project chats when width allows. Search **More → Artifacts** by project or type, read text inline with a part indicator and **Copy**, and confirm links to saved work. Recording playback stays on your computer.
- The ready questions on a project's page (**Show reminders**, **Project status**, **Files and notes**, **Notes**, **Recordings**) are sent once without auto-retrying. **Add** puts the start of a note into the message box, with a confirmation before replacing an existing draft.
- `MeetingNotebook.openProject` loads a project's meetings directly for its page without requiring the full project list to be preloaded, while preserving unsaved drafts across project switches.
- `sendChatMessage` refuses multi-step legacy typing fallback for project chats with guidance to shorten the message or update Sovra on the computer.
- Android PRs check the pinned transport, JDK, NDK and emulator architecture before queueing, then package only that architecture. The PR runner also supports Git for Windows.

- The shared create-pr instructions catch desktop merge conflicts before the owner starts expensive checks.

- PR checks verify the exact desktop dependency, find the pinned transport and reuse Gradle configuration. The watcher shows the time left for each PR.

- PR agents remove disposable files and preserve reusable build caches.

- Install PR skills for Antigravity, OpenCode, Codex, Claude Code and Grok.

- The create-pr skill records and verifies the harness dependency before handoff.

- The PR watcher syncs main and hands one PR at a time to the active coding agent.

### Changed

- Use a single shared warm connection endpoint across saved computers so switching
  computers only replaces the active session instead of rebinding or blocking on an
  offline computer.
- Send Chat and Code messages in a single atomic request (`send_chat` / `send_code`)
  with automatic per-generation fallback to the multi-step typing flow on older
  computers.
- Prioritize user actions ahead of background polls and coalesce duplicate queued
  background refreshes so sending never waits behind polling storms.
- Adapt refresh intervals to link type and activity (faster burst polling while sending
  or generating, calmer idle polling over relays) and skip redundant message history
  reads when the screen has not changed.
- Android PRs reuse one debug build for small, medium and large emulator checks through MCP.
- The three checks use 320, 600 and 840 dp widths to match the Android PR watcher.
- Your chat AI is now at the top of **More → Models**, as on the computer, which no longer has a **My AIs** page. Open **Models** to go to the chat, change your chat AI, set how long it thinks and choose an AI for each kind of question. An older computer that still lists **My AIs** keeps working. The app itself is unchanged; its tests now check both.

### Fixed

- A message you typed in Chat and have not sent is still there after Android has closed the app for a while. Before, it was lost. That now also holds while **Settings** or adding a computer is open, for Chat and for what you typed in Code.
- Pressing **Search** twice in **More** sends a single choice while the phone is reconnecting.
- Choosing by name from a list in **More** says when your computer has no choice with that name, and keeps what you typed. Before, nothing happened, and the next try was typed behind the first. The red line goes when a later try is taken, also in Code.
- When you narrow a long list in **More** and nothing matches, the app says so and you can look again. Before, the next name you typed chose the first match without showing it.
- Choosing a board, a language or how much the helper thinks in Code now says so when your computer has no choice with that name, and keeps what you typed. Before, nothing happened, and the next try was typed behind the first. The page about the board names a few examples.
- What you typed in Code and have not sent is still there after your phone has connected to your computer anew: an answer to a step, and the boxes in **More**, **Review changes** and **Git**. Before, it was lost. When the step was answered at your computer meanwhile, your answer is in the message box.
- Pressing **Search** on the keyboard twice while Code looks for a file or opens a folder asks your computer once. Before, it was typed there twice, one over the other.
- A request on its way in Code shows only in the session you sent it to.
- Switching to another computer ends everything the phone was still asking the one you left.
- Recordings listed with saved work still open on the phone. Those rows no longer share a name with an Artifacts library item.
- Connector setup uses the same ID checks as Chat and Code after the send changes.
- Android keeps the draft when a computer refuses a send or cannot confirm delivery. It switches to typing only when an older computer cannot read the send action, and checks for unexpected attachments again if the screen changes.
- Watch OS network changes with `ConnectivityManager` to refresh the transport endpoint
  and retry immediately instead of waiting out reconnect backoff after Wi-Fi, cellular
  or VPN transitions.
- Refresh the warm endpoint before rebinding on repeated `Unreachable` errors or when
  the home relay is disconnected.
- **More** keeps the list beside the open page from 560 dp, including when the navigation tabs move to the side at 600 dp. Each new page opens at the top and only the current destination stays highlighted.
- Fixed clicking visible header/tab buttons sitting above a `ScrollView` (such as **Artifacts → Records**) without scrolling the body container below them.
- In Chat, search by model or provider and scroll the list when you change the model. Models outside the computer’s visible window can be selected, and your unfinished message stays in place. Search and Clear pause together while the computer updates the list.
- Chat keeps your draft and shows the computer’s explanation when it declines a project shortcut such as `/note @Kitchen Budget: Allow 500`. The phone keeps edits you make while waiting and checks the result without sending the request again.
- Chat checks the selected helper and the open computer window on the same connection before setup. If updates stop, **Check status** checks progress. A lost reply never repeats installation.
- Groups examples from older computers stay editable until you tap **Send**. Chat blocks page shortcuts while files are attached so opening a page cannot send those files.

### Added

- **Workflows on your phone.** **More → Workflows** opens pages made for the phone. The list shows what needs you first, what is on, running or not ready yet, and how each one last ended. Open one to read its steps, everything it can do and why a button waits. **Try it**, **Run**, **Turn on**, **Turn off** and **Stop** work from here, and a run or a try is followed step by step. **Stop** acts at once. A workflow with a set time says when it starts next and has **Run now**, and its runs say when they were due and which starts did not happen. A try that is over says first whether it worked, did not work or ended early, and why. One that ended because you said no, nobody answered or you stopped it is not shown as a failure. While a changed workflow still runs as it was turned on, **What runs now** shows that version beside the new steps. A question has everything a yes would do above its buttons, and you can say yes once you have seen its start and its end; **No** never waits, stays in reach under a long question, and can also be pressed when this version of the app cannot show all of what a yes would do. A notification that a workflow needs you opens that question. A plan Sovra’s helper makes in Chat has **Build it**, **Change the plan** and **Not now** on it. When a message you send in Chat has to wait, or was not sent, the phone shows what your computer says about it, until that is over. Your words stay in the box only when they were not sent. If a message that waited is not sent after all, for example because the answer was stopped, **Put them back in the message box** gives you its words again and sends nothing. Send `/` and the name of a workflow to run it. Each press is sent once: if no answer comes, Sovra says so, looks at how things are now and leaves **Try again** to you. On a tablet the list stays beside the open page. Needs a version of Sovra on the computer that offers workflows; an older one is told to update.
- **Places maps in Chat.** Assistant replies that include `places` now render a clipped, interactive OpenStreetMap card with touch drag panning, pinch-to-zoom, `+`/`−`/`Fit` controls, numbered pins, dark/light styling, OSM attribution, a 7-day disk tile cache, **Ask** buttons, and **Open in Maps** links (`geo:` with OpenStreetMap web fallback). Unlocated places show cleanly in the list without an empty map box.
- ✨ Native **Groups** support (`More → Groups`, Groups help card, and **Open Groups** when Sovra’s window is closed): start or join a group by link, QR code, or 6-digit code with 4-emoji verification; share notes, photos, files, and chat messages (**Share with Group…**) to everyone, a circle, or a person; manage invites with native QR codes, private clipboard copy, and Android Share Sheet; edit member roles and circles; ask group memories; and toggle AI sharing settings.
- **Inline chat media cards, full-screen viewer, and phone-local audio playback.** Chat messages on both sides render rich inline cards for audio, video, images, PDFs, documents, tables, code, webpages, diagrams, screen summaries, and files, backed by chunked `DataQuery::Media` streaming into an LRU disk cache (`chat-media/`). Recordings play strictly on the phone via Android `MediaPlayer` with audio focus, headphone-unplug pause, scrubbing, ±15 s skip, and speed controls (`0.75x`–`2x`), including when tapped in **More** pages carrying recording metadata.
- **Every option under More works like on your computer.** Tap the bottom-right **More** button to open **Meetings**, **Projects**, **Code**, **Skills**, **Plugins**, **Team**, **Artifacts** (both **Saved work** and **Records**), **Schedules**, **Groups**, **Models**, **Training**, **Knowledge**, **Connections**, and **Settings** with live badges and active-page highlighting.
- **Adaptive layouts across compact phones, foldables, and tablets.** Wide displays (`>= 560 dp`) show a two-column split with the directory rail beside the open page and preserve unsent field drafts across resizes and rotations. Controls read alerts, sliders, card-scoped actions, nested scroll views, and multi-line/password typing bars without truncation.
- **Sessions** lists coding conversations. **New session** starts one with your chosen helper.
  The same names appear in project counts, Git, notifications and TalkBack. The phone can
  still open a conversation on computers that use the older names.

- Typing a bare `/<skill>` (with or without a trailing space) in Chat now opens that skill's local help right inside Chat instead of running it or leaving Chat. Commands with arguments and file paths still send normally.
- Skill help explains what the skill does with optional highlight bullets, renders an in-chat helper/connector setup card with live progress, step checklist, error reporting, Install/Connect/Try again action, and desktop fallback guidance, and offers one **Use skill** action that arms the skill chip with a greyed-out example placeholder in the empty message box (or opens a no-input desktop page directly) without putting example text into your draft. Multi-page skills such as Sovra Groups list their sub-pages (falling back to group actions on older computers).
- Expanded group question matching for phrasings such as `"I just asked if it can see a group I creat"` and `"I asked if you can see a group I created?"` while keeping chat-app messages separate.

## [0.23.0] - 2026-12-22

- Android tests now check that starting an agent in a new folder shows only that folder’s agents and that a failed start restores the original request for retry.

- **Agents → Git** shows the selected project’s branches and worktrees on a supported
  computer. Review the files, add an optional checklist and confirm a local merge,
  or pull updates separately. You can follow progress without keeping the window open.

- Android compatibility tests now cover the desktop Code page with its new Git tab.

- Switching a coding helper now targets the chosen agent directly. If another conversation
  opens on the computer, the phone won’t type a helper name into it.

- **Choose Antigravity** for a new agent or an existing Code conversation once it’s ready on
  your computer. **Who does the coding** now lists ready helpers so you can tap a name.

- **Code → More** shows where this agent works, including its branch, goal and
  worktree when available. You can scroll to read long paths at larger text sizes.

- **Review a coding step before deciding.** Open its exact details, then allow it once
  or decline. **More choices** shows wider permissions with explanations when available.

- **Switch projects on Agents.** Tap **All projects** to choose a folder and see only its agents. **New project** opens the computer’s folders. Code also lets you browse folders and check where a request will start. A new agent starts with the selected project, while a saved draft keeps its own choice.
- See the branch, changed file count and whether an agent works in the project or its own copy. Tap the folder row for the full paths. **Bring into project** now asks you to confirm before changing the project.

- **Code's More sheet is laid out like the computer's new More panel.** At the top: the agent's name, which you tap to rename (TalkBack also offers a **Rename** action), its folder in grey, and a close button at the end. **How it works** lists **Who does the coding**, **Model**, **How much it thinks** and **How much it asks** as rows of the same size with no empty gaps; each shows what it is set to and opens the same choice as on the computer. How much it asks offers the same choices as the button under the message box, each with its meaning. A change that waits for the helper's next step is said in one grey line right under its row. The lone "Change the Code model" button is gone: tapping **Model** opens the list of models (the computer offers it while phone control is on), and its default reads **Same as chat**. **Saving your work** says what changed since the last save (or that it is still checking), with **Save a checkpoint…** and **Try an idea on a new branch…**, and **Checkpoint saved (…)** after a save. **Advanced** starts closed and opens with one tap, following the computer when it says Advanced is open: helper style, language for new code, instructions, show thinking, copy draft, terminal, review changes, then the branch name right above **Change branch…**, new worktree and **Check again**. **Archive this agent** sits apart at the bottom and says that its work and conversation are kept. Each row still presses the computer's own control, and a computer with the older panel is sorted into the same groups in the same words (its **Branch…** becomes **Change branch…** under Advanced, **Refresh git status** becomes **Check again**, **Committed …** becomes **Checkpoint saved (…)**). The search box in the list of agents and projects is found under the computer's new name, **Find an agent or project**, as well as the older one.

## [0.22.0] - 2026-12-22

### Added

- Tap the computer name to add another computer or switch between saved
  computers. A late reply from the previous computer cannot change your
  selection.
- If your computer sends its name when you reconnect, the app updates its
  saved name automatically. Otherwise, the app keeps the saved name.

## [0.21.0] - 2026-12-22

### Added

- Take and edit meeting notes in **More → Meetings**, review the suggested
  actions and save them to the project board. Check linked cards and reminders,
  or type `@` in Chat to pick a project for a to-do.

- In project Chat replies, match each number to the document and lines under **Document references**. **Copy answer and references** keeps them together, even when the computer shows only part of a long reply.

### Fixed

- When the computer refuses an `@` message, Chat now keeps the draft and
  explains what to change. A lost confirmation asks you to check before retrying.

## [0.20.0] - 2026-12-21

### Added

- Open help and editable examples from Skills or by typing a skill name in Chat. Type **group**, **groups** or **groujp** to see your Sovra groups and ways to use them without searching WhatsApp.

## [0.19.0] - 2026-12-21

- Tap the **Chat** bubble to start a fresh conversation. **Chats** still opens saved conversations.
- Review WhatsApp or Telegram drafts in Chat. **Review again** reopens an expired draft without sending it.
- When a chat is waiting to run a command, Chat shows the same Allow once, Always allow and Don't allow choices as the computer. Always allow appears only when the computer offers it. Choosing one answers that card.

## [0.18.1] - 2026-12-21

### Fixed

- Chat shows “Sovra is thinking…” when the computer has started a reply and its first progress message has yet to arrive.
- The phone allows more time for the computer to answer on slow networks. Switching tabs during a slow pull to refresh no longer stops automatic reconnection. If a message or tap might have reached the computer, the phone still asks you to check before trying it again.

## [0.18.0] - 2026-12-21

- **Bring an agent's work into the project from the phone.** A card for an agent working in its own copy offers **Bring into project** once it has stopped, the same as the button on the computer, with no extra question. When the work did not fit, the card shows the computer's reason in the warning colour and a **Files (N)** list that opens to show every full path; a screen reader hears the reason and every path. One more button then asks the agent to **fit its work to the project** (when another agent changed the same lines) or to **update this copy from the project** (when the project has newer work). When the project folder has unsaved changes in the same files, **Save these changes…** shows the computer's own question, which lists every file, and saves only those files after you press **Save these changes**; **Cancel** saves nothing. When the computer cannot show the files exactly, the card says the changes can only be saved on your computer. How the last try went shows under the buttons, in green when it worked and in the warning colour when it did not. Bring into project and the fit or update button do not show while the agent is working or waiting for you (saving is about the project folder, so it stays, as on iPhone), and a computer that does not send these details shows the card as before. The card also shows how much the agent thinks, next to its model.
- **"/goal" sent to an agent on a goal says it was added.** The card says "Added to its current goal: …", with the computer's own words when it sends them, the same as on iPhone.
- **A step Sovra refused shows its reason in red** ("Not allowed: …") in Code, and a mode's meaning no longer repeats its name ("Auto: Auto: …").
- **Code shows the agent's goal, and asks about new goal words.** Above the message box, "Goal active: …", "Goal paused: …" or "Goal met: …" shows with **Pause**, **Resume** and **Clear** as its state allows; each presses the same button on the computer. When an agent that already has a goal is given more words, a card asks the computer's question with **Add to its current goal**, **Start it as a separate goal** and **Cancel**, which keeps the words in the box on the computer.
- **A setting changed while the helper works says when it takes hold.** Under More, a choice that waits shows its value with the computer's words underneath, such as "Grok 4 Fast from its next step" or "Grok is working. You can switch when it finishes this step.", said once. **Stop and switch** stays in the sheet.
- **"To remove its own copy, use your computer."** An agent in its own copy whose work is all in the project says where its copy can be removed.
- **Long words on an agent card start in a box that scrolls.** What an agent wrote and the next waiting message now start in a box of a few lines, with **Show more** to open them all, as on iPhone. The waiting message sits under "Next message" (or "Held for you to pass on"), and **Send now** says whether the agent reads it at its next step or starts on it now. An agent that couldn't finish shows its reason in red.

## [0.17.0] - 2026-12-21

- **A card shows messages waiting to go to an agent, and sends one now.** A line such as "2 messages waiting · 1 held for you" says what waits. The next message is shown in full, as formatted text, in a box that scrolls when it is long. "Held for you to pass on" is shown above one that another agent sent or that was kept from a stopped turn. **Send now** sends it, as the same button does on the computer. If the computer refuses, its own words show and the list is read again. This needs a computer that sends these messages; with an older one the card is as before.
- **What an agent wrote shows as formatted text.** Its last words keep their headings, lists, bold and code, folded to a few lines with **Show more** when they are long. A screen reader hears the words without the marks. What an agent is doing stays plain words.
- **An agent that could not finish says why first.** The card shows the computer's reason, for example that the agent stopped answering, in place of the last thing it wrote before it failed.

## [0.16.1] - 2026-12-21

### Fixed

- Chat and Code stay on the newest message. A conversation opens at its end and follows an answer as it is written, when a new message arrives, when the keyboard opens and when a card takes room above the message box. If you scroll up to read, you are left there; scroll back to the end, or send a message, and it follows again. This holds for TalkBack scrolling too.
- What a command printed, the developer log and the plain-text conversation open on their newest lines and stay there as lines arrive.

## [0.16.0] - 2026-12-21

- **Agents that share a goal are shown together.** When you start several agents on one overall goal on the computer, the Agents page puts them under a heading "Goal: <the goal>", above the other agents, with any that need you first. Agents without a goal stay under "Needs you", "Working" and the other headings as before. Where no heading is in view, the card says it: what needs you at the top of the page and the bell say "On the goal: <the goal>", and the line above an open agent's conversation ends with " · Goal: <the goal>". A long goal is cut after a whole word at about 40 letters, with the same words as on iPhone.
- **A card says what an agent is changing right now**, for example "Changing now: 2 files". Once the computer names the files, the card shows at most two names, "Changing now: a.rs, b.rs and 3 more", and a screen reader hears the full paths. This needs Sovra 0.49.0 or later on the computer. With an older one the page is exactly as before, and a goal or file list the app cannot read is left out without hiding the agent.

## [0.15.0] - 2026-12-21

- **Agents stay reachable when Sovra's window is closed on the computer.** The app no longer says "Phone control is off" in that case. Agents and the bell keep working: allow or decline a step, answer a question, send a message, stop an agent or start a new one. The other pages show one line, "Sovra’s window is closed on your computer. Your agents are still running.", say what still works, and come back by themselves when the window opens; pulling down looks again at once. **Open** stays on each card but is unavailable meanwhile, because it shows the agent in that window; a screen reader says "Not available. Sovra’s window is closed on your computer". Switching phone access off still shows "Phone control is off". The computer says its window is closed from Sovra 0.46.0; with an older one the phone asks for the agents once to find out. While the window is closed the phone looks for it every 5 seconds at most.
- **A tap on an agent that the computer was too busy for says so.** When Stop, Allow, Don't allow, an answer or a message is refused because the computer is busy or cannot be reached for a moment, and the phone is still connected afterwards, the computer's reason shows as a notice. It used to do nothing and say nothing. When the connection really is gone or phone control is off, its own page says so, as before.
- **A notification tapped while Agents is open no longer loses an open New agent form later.** The form, a folder being chosen and the project just opened are kept when a connection page takes the place of Agents afterwards.
- **A notification about no agent, tapped during a connection problem, opens the bell once the computer is back**, unless you choose something else first: a tab, Back or an agent's notification.
- **A project with a blank name shows its folder**, as a project with no name does.
- **"Sovra’s window is closed" at the top is in the accent colour**, as on iPhone, not grey.
- **After a short loss of connection, an older computer with its window closed is asked for its screen once per look**, not twice.
- **The tour says "Tap Agents"**, not "Press Agents".
- **A lost connection in the background does not forget that Sovra's window is closed.** With notifications on, one failed read while the app was away used to bring the app back as "connected" with the window still closed, which closed an open New agent form. The app now says the window is closed until a look at the computer's screen works.
- **No "Reconnecting" on a connection that never dropped.** With notifications on, the phone stays connected while the app is away. Coming back no longer shows "Reconnecting to …" and grey buttons for a moment. When the phone does reconnect, the Agents page says nothing for the first second and a half, as the other pages do.
- **The bell shows only when it opens something.** It is left off the connection page, where it used to open a page behind it that showed up later.
- **The Agents page comes back after a connection problem.** When "Phone control is off" or another connection page takes its place, Agents opens again once the computer is back, with New agent if that was open. Choosing something else meanwhile (the bell, a tab, Back) ends that, and it is not kept after the app is closed.
- **New agent says which helper will do the work** when only one is ready and others are listed as not ready. A helper is remembered by its id, so two helpers with the same name are two choices.
- **Words on the agent pages match the iPhone app.** A shortened step says "This is shortened. Open it to see the whole step before you allow it." The helpers that cannot be used yet are under "Not ready yet". The own-copy switch reads "Give it its own copy of the project", as on the computer. The line for a project that cannot be copied names the project, and says when another agent is working there. Stop asks "Stop agent 3?". "Mark as read" is now "Got it", and notices say "Tap", not "Press".
- **Coming back to the app keeps your place on Agents while Sovra's window is closed.** A New agent form, a folder being chosen or an answer being picked stays open after switching to another app or locking the phone, and when the window opens or closes on the computer. The old Chat or Code page no longer shows for a moment on the way back.
- **The Agents page never covers a connection problem.** When phone control is switched off on the computer, the computer is busy or has forgotten the phone, or nothing of it can be shown yet, the Agents page closes and its button goes, so the page that says what to do is in view. A notification tapped meanwhile opens its agent once the computer is back, and so does the Agents page that was open. While the app is only reconnecting, the Agents page stays and says so, for example "Reconnecting to Studio Mac… This is how your agents were when it last answered. The buttons work again once it is connected."
- **One refused look at the screen is not taken for a closed window.** When the computer refuses once without saying why (it was busy, or phone control was switched off and on again), the app asks for the screen once more before it decides, so the pages are not replaced by "Sovra’s window is closed" while the window is open.
- **A helper you picked that is no longer ready is cleared from New agent.** The form shows the helper that will do the work, and the old pick does not come back by itself.
- **One helper the app cannot read no longer hides the others.** Under "Not ready yet", only that one is left out.
- **New agent says when a project cannot have its own copy yet.** Where the computer says so, the own-copy switch is replaced by a line that names the project and explains that starting an agent from the computer offers to set it up.
- **New agent lists helpers that are not ready**, under the ones you can choose, each with the computer's reason and "Set this up on your computer first." They cannot be chosen. A helper that stopped being ready is no longer started with.
- **The pairing page, the tour and the connection page say "Sovra is running"**, not "Sovra is open": the phone works with the window closed.
- **Stop asks first.** Stopping an agent now asks "Stop agent 3?" (or "Stop this agent?" when it has no number), as the iPhone app does, so a slip next to Open and Message does not end a running agent.

## [0.14.0] - 2026-12-21

- **An open agent's conversation says which agent it is.** Code shows its number, name and helper above the conversation.
- **A sent message leaves a trace.** The card says "Sent", with your words. For a working agent the line stays until it stops or begins its next turn, not just until it next speaks. For an agent that was not working it stays until the agent says something new.
- **A new agent that cannot start keeps what you wrote.** The form stays with the computer's reason. If the computer accepts and then cannot start it, the Agents page says why and **Try again** puts back your words, the project or folder, the helper and the own-copy switch. Going Back from New agent also keeps them.
- **What you wrote on Agents is still there when you come back.** The New agent form, a start that failed, a half-written message and the "Sent" line stay when you leave the Agents page and return. They are kept per computer until the app closes.
- **A failed start is matched to the task it names.** Starting two agents one after the other no longer mixes up their words, and an agent somebody starts at the computer is not taken for yours.
- **New agent says why Start is unavailable**, for example that no project is open on the computer yet.
- **Disconnect asks first** and says what it does: the phone and the computer forget each other, and nothing on the computer is deleted. The question scrolls at large text sizes.
- **Agent times are right after the computer restarts Sovra.** Working and waiting agents show how long they have been so. Others show when they last did something, or no time when the computer has none saved. A computer on an older Sovra shows the times it showed before.
- **Screen readers name the agent.** Allow, Don't allow, Stop, Send and the answer buttons say which agent they act on, each agent's name is a heading, and a new "needs you" count is read out on the Agents page.
- **The tour and the pairing page say the phone can watch and guide coding agents.**

## [0.13.0] - 2026-12-21

- **Agents is one tap away from every page.** The **Agents** button is at the top of Chat, Chats, Skills and More as well as Code, and Back returns to the page you came from.
- **Stop asks first.** Stopping an agent now asks "Stop this agent?", as the iPhone app does, so a slip next to Open and Message does not end a running agent.
- **Running agents come before finished ones.** The list reads Needs you, Working, Couldn’t finish, Finished, Earlier.
- **An agent's number and model show on its card** when the computer sends them. Computers that send neither show the card as before.

## [0.12.0] - 2026-12-20

- Switching computers also dismisses old notifications. Tapping a delayed alert cannot open a task on the new computer.
- Pair several computers and switch by name in Settings. Pairing a second computer keeps the first one available. Disconnect removes just the selected pairing.

## [0.11.0] - 2026-12-20

- **Leaving a plugin page only asks when something is unsaved.** Close and Reopen work at once when the page has saved everything. The computer needs Sovra 0.24.2 or newer; with an older one the phone always asks.
- **Plugin pages fill the whole screen.** The top and bottom of the screen no longer turn grey around a plugin page.

## [0.10.1] - 2026-12-19

### Fixed

- The app no longer reconnects to your computer every 10 seconds after you leave it on Chats or Skills. With notifications off it now stays quiet in the background, as Settings says.
- A pairing link opened from a web page or another app can no longer move the phone to a different computer without asking. With a computer already paired, the app asks first and keeps your computer unless you agree.
- A pairing link or a notification is used once. Reopening the app from Recents, or the system rebuilding it, no longer tries the old link again and leaves you on the pairing page.
- A half-written answer to an agent's question is kept when you scroll away and back, and when the theme or text size changes.
- After pairing with a new computer, the app can no longer stay connected to the old one.

### Changed

- Messages from the computer are read off the screen's thread, so typing and scrolling stay smooth while a large screen or attachment arrives.
- The agents list and notifications redraw their "5 min ago" labels twice a minute instead of every second.
- The "Pair with a different computer?" screen scrolls, so both buttons stay reachable on a small screen or with large text.

## [0.10.0] - 2026-12-19

### Added

- Screens you build on your computer with `/build-ui` show up on the phone in plain words:
  the questions Sovra asks before building arrive as a message you can answer, and a saved
  screen opens as a short description. Open it in Sovra on your computer to use it.

- Every button on **More → My AIs** works like it does on the computer. Each picker shows what it is set to; tap it to see its choices and tap one to choose it. Switches, the way questions are sorted, Laya's download and the question tester work too, including what is below the edge of the computer's window. **Chat** there opens the chat on the phone.

## [0.9.1] - 2026-12-17

- Opening the app while it stays connected for notifications no longer sometimes leaves it on "Connecting" until it is restarted.

## [0.9.0] - 2026-12-17

- The Code model picker stays available in the responsive project settings layout.

- Wide Chat windows show searchable history beside the conversation. The history pane yields when the window or text size needs more room, without replacing the chat composer during resizing.
- Chat lists read the computer's saved records independently of its sidebar, matching iOS. Search is local, failed refreshes keep the last list, and older computers retain the sidebar fallback.

- Recovery banners and appearance choices adapt to large text in narrow panes. Navigation keeps Chats readable, and the first-use tour prioritizes its explanation in short landscape windows.

- Code approvals reserve room for the composer and Stop action in very short panes; the full request and its choices scroll when they cannot fit above the message box.
- With a landscape keyboard open, the header becomes one row and Code project controls yield to the draft and full-size Stop action. Review request dismisses the keyboard to reveal an approval without losing unfinished text.
- Navigation adapts to the usable pane in split windows and landscape. Connection screens keep clear of cutouts and system bars even while navigation is hidden.
- Long action labels wrap at larger text sizes instead of ending in an ellipsis. Compact buttons keep a 44 dp touch target.

## [0.8.0] - 2026-12-17

- Pairing links and codes can be read on Android 8 to 12.

- See every coding agent on your computer in one place: **Code → Agents**. Those that need you come first, then what couldn't finish, what is finished and what is still working. Allow or decline a step, answer a question, send a message, stop an agent, open it, or start a new one in a project you have opened. The button shows how many need you.

- Choose any folder on your computer for a project. **Open a project** on the Agents page, and **Choose a folder…** when you start an agent, show your computer's folders: go into one, go up, or jump to your home folder or another disk. Then press **Open this folder**, or **New project here** to make a new one. What you had written for the agent stays. An older Sovra on the computer is asked to update.

- The bell shows your computer's notifications, and this phone can show them as its own. Tap one to go to that agent. A notification goes away once it is read on the computer, and a locked screen shows only that there is something. Your phone asks for permission when you press **Turn on notifications**, not when the app opens.

- When you open the app and something on your computer needs you, it is at the top of the page, for example "Fix the login page needs your OK". **Open** goes straight to that agent's step, with **Allow** and **Don't allow**. Several are counted and open as a list. The card goes once you have answered, and the cross hides it until there is something new.

- **Turn on notifications** is one switch, also in Settings. It keeps the phone connected after you leave the app, so notifications still arrive, and shows a quiet notification with a **Stop** button meanwhile. It uses a little battery, and no other phone can use Sovra on that computer meanwhile. It is off until you turn it on.

- The Code tab works with Sovra's new Code page. It comes back from the computer's agents page to the conversation, starts a new project from the projects list, and leaves that list open on the computer when it is not in the way. Older versions of Sovra still work.

- With an older Sovra on the computer, the Agents page says to update it. Everything else works as before.

## [0.7.0] - 2026-12-17

- See team progress, helper names, and research or work steps in Chat while the computer is working.

## [0.6.2] - 2026-12-17

- Android builds use Gradle 9.9.4.

## [0.6.1] - 2026-12-17

- **Disconnect a phone in one tap.** Choose Disconnect on either device to remove the pairing. Disconnecting the last phone also turns off phone control.

## [0.6.0] - 2026-12-17

- Fixed a crash when opening screens with pull-to-refresh.

- Chat refreshes the full list of enabled skills from the paired computer and shows slash commands alongside their titles. Search also recognizes aliases supplied by the computer.

- Open files from connected computer folders with `/find-and-open`. Tap the filename in Artifacts to open it in an installed app or save a copy.

- Pull down on Chat, Code, Chats, Skills, More, or the connection page to ask the computer for a new view now.

## [0.5.0] - 2026-12-16

- Sent photos and documents stay on their message. Tap the picture or filename to open the copy saved by your computer.

- A newly attached photo opens the picture-model picker when setup is needed. **Choose a picture model** stays visible on a narrow screen.

- Chat can reopen the desktop message box when the sidebar has scrolled past Chat.

- Use the Chat **+** menu to take or attach a photo and reach the desktop chat options. The microphone lets you dictate a message and edit it before sending.

- See the latest visual preview in the Code conversation while your paired computer works, including over the internet.

- Open a finished HTML page in your Android browser or save a file from the paired computer in Code. On a wide screen the result preview or pending approval sits beside the conversation.

## [0.4.0] - 2026-12-14

- The phone can change the chat model and the Code project's model by tapping the name the computer offers. If the computer has no other model, the phone says so.

## [0.3.0] - 2026-12-13

### Fixed

- Opening a saved chat expands the computer’s collapsed sidebar and checks both history filters, matching iOS. The chat list stays open if navigation fails.
- A failed history selection explains how to try again without suggesting the conversation was deleted.

### Changed

- Settings shows the installed app version and build number.

- The README says an installed plugin workspace opens on its own, and a chat skill starts a message.

## [0.2.2] - 2026-12-13

### Fixed

- **Helper replies are shown as formatted words.** Headings, bold, italic, code, lists, tables,
  quotes, crossed-out words and links are laid out as text. A link shows its name. A plain
  sentence, a sum such as 5 * 3 = 15, and HTML tags stay as written.

### Tests

- Verify the phone reads the selected coding helper and that helper's own model and
  reasoning choices from Project settings.

- Recheck sandbox rotation with the updated phone connection lifecycle.

- Drive unfinished sandbox notes through the Android Development MCP during the
  rotation regression, retaining inspections and screenshots from both orientations.

## [0.2.1] - 2026-12-12

### Changed

- **Connecting looks and reads like one calm thing.** Instead of a card of steps and
  attempt numbers on an empty page, the app shows what is happening in one sentence, what to
  check on your computer once a try has failed, and one button, **Try now**. The technical
  details are still there, under **Details**. When you come back to the app, what you were
  looking at stays on screen under a small "Reconnecting…" line instead of disappearing.

### Fixed

- **Opening the app connects again; no more forgetting and pairing.** Three things could
  leave a paired phone looking as if it had to be paired again. If your computer said it did
  not know the phone, the app dropped you on the pairing screen with no explanation; it now
  says so, offers **Try again** first (a computer that is still starting up says the same
  thing) and only then **Pair again**. If the phone’s own key could not be read for a moment, the app could replace it with a new one, which your computer had never seen; it now waits instead.
  And a short interruption (a permission prompt, another window taking focus) no longer drops the connection and starts it over.
- Rotating or resizing the phone keeps an open plugin sandbox and its unfinished
  notes in the same browser. Verify browser identity, focus and reading position
  across real portrait/landscape transitions on an Android emulator.

### Build

- Compile against Android API 37.1 for the updated Compose and Camera libraries.

## [0.2.0] - 2026-12-12

### Plugin workspaces

- Keep the development-control badge visible when a workspace or confirmation covers the main screen.

- Skills labels workspace actions and search clearing plainly. Development control
  observes only the focused window and refuses targets behind a workspace or confirmation.

- Workspace browsers refuse cookies as well as third-party storage; shared work is saved through Sovra.

- Verify the Skills fallback against older computers that explicitly refuse catalogue queries.

- Handle a missing paired client when opening a workspace and retain the tested debug APK in CI.

- Development screenshots capture the frontmost workspace window on Android 14+,
  and malformed browser message types are ignored without crashing the app.

- Development MCP can inspect and operate the workspace’s real controls in debug builds,
  using bounded current targets and preserving native confirmation dialogs.

- Open installed plugin workspaces directly from Skills, using verified local assets
  and the paired computer's approved tools and saved data. There is no second installation.
- Read Skills directly from the computer's catalogue, without disturbing its chat draft.
- Preserve visible workspace drafts on failure, confirm before closing or reopening,
  reject stale saves and never replay writes with an unknown outcome.

### Fixed

- **Chats and pages show up on mobile data.** Away from home the app reaches your computer
  through a shared relay that slows a busy connection down, and the app was asking for the
  whole window every couple of seconds, so the answers arrived too late and the app looked
  connected but empty. The app now tells your computer which view it already has, and the
  computer answers "nothing changed" in a few bytes. Needs a Sovra on the computer that
  names its views; older ones work as before.

### Added

- **Development MCP: a coding assistant can test the running app.** The debug build can be
  started with development control on, and a small MCP server on the computer
  (`tools/development-mcp/`) then inspects the controls on screen and presses, types, scrolls
  and takes screenshots, with the same tool names as the desktop's Development mode
  (`sovra_inspect`, `sovra_click`, `sovra_type`, `sovra_scroll`, `sovra_screenshot`, plus
  `sovra_launch`). It works on an emulator and on a phone over adb. It is off unless adb
  starts the app for it with a one-launch token, shows a badge while on, listens on the
  device's loopback only, and is not in release builds at all. See
  [docs/development-mcp.md](docs/development-mcp.md).

- **Code on your phone.** A new **Code** tab shows Sovra's coding helper working in a
  project on your computer. Until now the phone showed nothing when Sovra was on Code, and
  a request to build something sent from Chat seemed to vanish.
  - The conversation: what you asked, what the helper wrote, and each step it took. Tap a
    step to see what it changed or what a command printed. A plan and "what it is doing
    now" stay at the bottom while it works.
  - A step that needs your OK, or a question from the helper, is pinned above the message
    box with the change and the answers (**Allow**, **Allow all edits**, **Decline**, or the
    question's choices), wherever the conversation is scrolled.
  - Send the next request, **Stop** the helper, **Undo changes**, **Run** the project, and
    choose how much the helper may do without asking.
  - **Files** lists the project's folders and what the helper changed; tap a file to read
    it or to see the change. **Project settings** lists the project's settings with what
    each is set to; to change the model, the language or how much the helper thinks, type
    the choice (Sovra does not tell a phone what an open list offers).
  - With Code open on the computer, **More** lists Sovra's other pages as it does for Chat.
  - The helper's OK card also offers **Always allow** and **Tell it what to do instead**, a
    question can be answered in your own words, and any earlier request can be gone back
    to (it asks first). **Who does the coding** shows in the project's settings.
  - Start somewhere: pick one of your projects, or type a folder's path. A request to
    build something typed in Chat now takes you to Code, which asks where the new project
    should be saved: the folder Sovra suggests is already filled in, **Start here** starts
    the helper in it, and you can type another place or keep working on the open project.
  - Needs a computer running a Sovra that says what its Code page shows (SovraHarness
    "Code can be seen and used from your phone").

- **The app follows your computer when it moves.** Each time the app connects, your computer
  says where it is now (its relay and direct addresses) and the app remembers it, so after
  the computer changes Wi-Fi or network the next connection goes straight there. Only the
  computer you paired can move itself: an answer naming any other key is ignored. Needs a
  computer running a Sovra that keeps phone access on; older ones work as before.
- **Made for phones, simpler everywhere.** A bottom tab bar (Chat, Chats, Skills, More) with
  icons replaces the segmented tabs, and wide screens get a side rail and a column capped at
  640 wide. The top bar has the computer's name and status, a pencil for a new chat and a
  settings icon; the tab bar steps aside while typing.
- **First-run tour.** Four short pages (what the app does, pairing, asking, privacy) with
  Skip and Next. Replay it from Settings → Show the tour again or Pair → How does this work?
- **More tab instead of the Computer tab.** Sovra's other pages, and pages a `/` command opens
  such as `/help`, are rebuilt from the desktop's accessibility snapshot as native screens:
  headings and text, buttons as rows, switches as switches, tabs and choices with a check,
  and a typing bar for text boxes. `openPage` reads them, with a unit test.
- **Simpler chat box.** A sparkle button opens skills, round Send and Stop buttons, and an
  empty chat suggests a few skills to start with.
- `OnboardingTest` (device UI test) replaces `ZoomBoxTest`.
- `ScreenGalleryTest` renders every remote screen (light and dark) against the in-memory
  desktop and saves PNGs for review without a paired computer.
- An open page no longer repeats its title as its first heading.
- **Checked against a real desktop Sovra.** Paired with SovraHarness, opened `/help`, More,
  Team, Chats, Skills and a real conversation, then forgot the phone on both sides. Fixes from it:
  - Cards on a page (a teammate, a model…) are read card by card, buttons first, with a
    divider between cards, so a switch stays with its person instead of a row of identical
    "On the team" switches.
  - Pages that do not name themselves take the name of what was opened (the `/help` skill,
    the More row) instead of "Sovra".
  - Training, My AI's, Knowledge and Connections get their own icons in More.
  - Pairing from a link on a fresh install shows the tour once, then the chat.
  - Cards with one button keep their text with it (a service's name, description and
    "Linked" read before its button), and a card reads text, then buttons, then switches.
  - A button offered twice on a page or in one card (a header and an empty state) shows
    once; the same button in different cards (Edit per teammate) stays.
  - A page that starts by repeating its own name drops the repeat and any stray divider.
  - Counts read naturally: "Web search, 1 skills" from the desktop shows as "1 skill".
- **Scan screen:** when camera access is denied, an Open Settings button goes straight to the
  app's settings, and scanning starts by itself on return once the camera is allowed. A
  device without a camera says so and points to pasting the link.
- `ScannerTest` reads the desktop's pairing link from camera-like frames (a padded Y plane) and
  ignores other codes and empty frames; the scanner and the test share `readPairingCode`.
  - A page without a title no longer loses its first item (the title check matched null).
- When the computer cannot be used (phone control off, unreachable, busy), only the card that
  explains what to do is shown: no dimmed stale screen, no tab bar, and no second red banner
  repeating the same error.
- While the `/` skills list is open, the empty-chat welcome steps aside instead of being cut off.
- `FakeDesktop` moved to `app/src/sharedTest/` and now reports `checked` and `selected`.
- **Play Store bundle.** `scripts/android-release.sh` builds both shipped ABIs, runs the unit
  tests and writes a release AAB signed with the upload key from the Keychain. Without that
  key, release builds stay debug-signed for local installs. See [Google Play release](docs/play-store.md).

- **Transport log.** Developer mode (Advanced settings) shows iroh's own log of relay dials,
  TLS results and lookups, kept in memory only, with Copy details; failed pairings and retries
  offer Show technical details without it. The shared transport also dials through every
  default relay, so a computer that moved relay after pairing is found without address lookup.

- **Connects from anywhere, not only the same Wi-Fi.** The shared transport resolves relay and
  address-lookup hosts with the phone's own DNS (DNS64/NAT64, VPN and Private DNS aware)
  instead of fixed public resolvers that many mobile networks block, so the phone reaches its
  computer over mobile data or another network through Iroh's encrypted relay.
- **Encrypted relay only (Advanced settings).** Skips direct connections so the phone takes the
  same encrypted relay path a strict network forces; useful for checking a setup away from
  home. The transport also keeps idle connections alive with a QUIC ping every 10 s.
- **Clear connection progress.** While connecting, the remote screen shows each step, how long
  it has been trying, the attempt, the last failure and a countdown with **Try now**; pairing
  shows a ticking elapsed time. Once connected the status says "Connected directly" or
  "Connected through an encrypted relay". Same wording and tests as SovraiOS.
- **Fair-code license and public repository files.** Source is under Sovra's Sustainable
  Use License, word for word the same as SovraHarness and SovraiOS, with a
  Code of Conduct, security policy, contributing guide, issue and pull request templates,
  and development, architecture, and documentation guides in the shared Sovra style. The
  README uses the Sovra layout with the product logo.
- Native Android app (Kotlin, Jetpack Compose, AGP 9.5, Kotlin 2.4, Compose BOM 2026.09,
  minSdk 26, targetSdk 36) matching SovraiOS: pairing by QR scan (CameraX + ZXing),
  `sovra://remote-control` links or a pasted link; Chat, Chats, Skills and Computer tabs;
  Settings with Advanced options.
- Builds SovraiOS's Iroh transport crate (one copy for both apps) with `cargo-ndk` and
  binds it with uniffi's Kotlin generator (`scripts/build-rust.sh`).
- Pinch to zoom on the Computer tab's picture (instrumented test:
  `connectedDebugAndroidTest`); the typing bar takes the keyboard at once; status bar icons
  follow the app's appearance.
- Kotlin port of the protocol client and screen readers, with JUnit tests against the
  desktop's own fixtures and an in-memory desktop.
- The phone's key is encrypted with an Android Keystore key and excluded from backups.

### Removed

- Screenshots and the picture of the computer's window: the Show screenshots setting, the
  zoomable mirror and the picture fallback for the conversation (now its plain text).

### Changed

- License text, Code of Conduct and code owners match SovraHarness and SovraiOS word for word
  (Sovra's Sustainable Use License). The README matches SovraiOS's and describes the current
  screens; `scripts/build-rust.sh` finds a sibling `SovraiOS` checkout by itself.
- CI builds the shared transport, runs the unit tests and builds the app on every pull
  request; Dependabot keeps GitHub Actions and Gradle dependencies current.

### Fixed

- **A chat message is never typed into Code.** With a project open on the computer, the
  Chat tab could mistake Code's message box, or an open file, for the chat box.
- **The Chat tab no longer pulls the computer back to an empty chat** after a request moved
  it to Code; the phone follows it there. Choosing the Chat tab yourself still opens the chat.
- **Switching networks recovers.** After a failed try the phone binds a fresh endpoint, so
  moving from Wi-Fi to mobile data no longer leaves it retrying on the old network's sockets.
  A failure now says which half failed: this network reaching the encrypted relay, or the
  computer behind it.
- Leaving the Chat tab while it brought Sovra's chat up left the app "working" for good,
  disabling every control. Flows now run in the app's scope and always finish.
- Enabled primary buttons (e.g. Type) could lose their colour, leaving white text on white.
