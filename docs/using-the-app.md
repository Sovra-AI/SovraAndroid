# Using the app

Everything the Android app does, page by page. Start with the
[project README](../README.md) for a short overview, and the
[desktop phone-control contract](https://github.com/Sovra-AI/SovraHarness/blob/main/docs/remote-control.md)
for the protocol.

The app controls the Sovra window only, not your operating system, files, or shell: on the
Code tab it reads and presses what Sovra's own Code page shows. It matches the native iPhone
and iPad app ([SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative)) screen for screen.

## Pair your phone

No Play Store build or APK release is published yet;
[build from source](../README.md#build-from-source).

1. In Sovra on your computer, open **Settings → This computer**, enter a **Computer name** like **Work** or **Personal** and choose **Save name**.
2. Choose **Use Sovra from your phone**. If you don’t see a code, choose **Start phone control** or **Pair another phone**.
3. On your phone, tap **Scan the code** or open the `sovra://remote-control` link.
   The code works once and expires after five minutes.
4. Next time, open the app and it connects by itself. Phone access stays on across
   restarts of Sovra until the last phone disconnects.

You can change the name any time in **Settings → This computer** on the computer.
Your phone picks up the new name the next time it connects.

### More than one computer

On your phone, tap the bird and choose **Add a computer**.
Scan the code on the other computer. Tap the bird again, then **Switch**, and choose
**Switch to Work** or **Switch to Personal**. These choices are also in **Settings**.
Even if the selected computer is offline, you can switch back.

Only the selected computer opens. Each computer keeps its own chats and work.
Unsent Chat, Code and session text stays separate while the app is running. What you typed
in Chat and Code for the selected computer is also there after Android has closed the app
for a while. Computers with the same name get a number, like **Work (2)**.

### Phone settings

Tap the bird, then **Settings**, to open the app's settings. Scroll through the sections
(**Computers**, **Appearance**, **Notifications**, **Help & About**, and **Advanced settings**
for **Connection** and **This phone** keys), or type a word like **dark**, **Wi-Fi**, or a
computer name in **Find a setting**. Search reveals matching advanced options and clearing
it restores your previous view. The tour is under **Help & About → Show the tour again**.

### Disconnect

Choose **Settings → Disconnect** on your phone (it asks first and says what it does) or
**Disconnect** beside its name on the computer. To reconnect, scan a fresh code. If the computer cannot confirm
removal, the phone clears its local pairing and asks you to check the computer.
Disconnect the phone there if it is still listed.

## The bird

The bird leads to everything that is not about the page you are on. In Chat on a phone it is
at the top left, on other pages beside the heading, and on wide windows at the top of the side
rail. Tap it for **Notifications**, **Sessions**, **AI model**, **Add a computer**,
**Settings** and **Switch**. It also says which computer this is and how it is connected.

- A green dot means connected, an amber ring that the phone is trying, and a red dot with
  a bar that it cannot reach your computer.
- “Working…” beside the connection means that your computer is still busy with what this phone
  asked for. **AI model** waits for that. You can change the model while an answer is being
  written: the next message goes to the new one.
- A number counts what is new: unread notifications, and sessions that wait for you. A screen
  reader says how many of them need you and how many are only news. The connection dot stays beside it.
- While your computer cannot be reached, tapping the bird also shows in how many seconds the phone tries
  again, with **Try now**.
- In Chat, what waits for you is at the top of what the bird opens, with all its words and the goal it belongs to.

## Chat

- An empty chat starts with something Sovra can do. **Try it** puts the start of a message in
  the message box, ready for your own words. **Something else** shows another idea. Ideas for skills
  that are switched off on your computer are left out. Under it are **Plan my week**,
  **Write an email** and **Sum up a document**. None of these sends anything, and Sovra asks before it replaces words you typed. A skill you picked stays picked.
  When something is waiting for you, Sovra says that first, with **Answer** and **Later**.
  **Later** puts off what is waiting now, also while you are in Settings. Something new is still said. It counts for the empty chat: once you have written in it, a short line at the top may say it again.
  When the connection is lost for more than a moment, the empty chat says that it can’t reach your computer and what to check there. The same idea is back with the connection.
- On a phone the bird and **New chat** are over the conversation. They go away while you read
  on and come back when you scroll up a little. They stay while something waits for your answer, but not for news, and while
  you use a screen reader or a keyboard. In a very low window they make room for the keyboard;
  what needs you and a lost connection are still shown. On wide windows they are always in the side rail.
- Tap the **Chat** tab or **New chat** to start a fresh conversation. Read the conversation as bubbles with Sovra's formatting, write a message that
  is typed through Sovra's real chat box, pick `/` skills, and tap **Stop**.
- **Photos and voice:** tap **+** to choose **Take photo** or **Photo library**, or open **Files, helpers and thinking** offered by the computer. Choosing a photo adds a resized copy to the open chat. If it needs a picture-reading model, Sovra opens the model picker (**Choose a picture model** reopens it from the draft). Tap the microphone to dictate into your draft, review the words, and tap **Send**. Cancelling dictation keeps the original draft.
- **Inline media and audio playback:** messages on both sides show rich cards for audio, video, images, PDFs, documents, tables, code, webpages, diagrams, screen summaries and files, with a full-screen viewer. Tap a picture or filename under a sent message to open it on your phone or save a copy. Recordings play directly on your phone with scrubbing, ±15 s skip, and speed controls (`0.75x`–`2x`), pausing automatically if headphones unplug.
- **Places maps:** replies that include `places` show an interactive OpenStreetMap card with drag panning, pinch-to-zoom, `+`/`−`/`Fit` controls, numbered pins, dark/light styling, **Ask** buttons, and **Open in Maps** links (`geo:` with OpenStreetMap web fallback). Unlocated places appear in the list without an empty map box.
- Tap the bird, then **AI model**, to scroll through your choices. On wide windows the model
  in use also shows quietly in the message box. Type a model
  or provider name and tap **Search** to search all connected models.
  Clear the search to see the full list again. Tap a model to switch or **Cancel change**
  to keep the current one. Your unfinished message stays in Chat. With older desktop
  versions, search filters the names already loaded. Tap **Show more models** to load more.
- Type `/` in Chat to browse all enabled skills on your connected computer. Type `/find` to look for **Find and open a file**. The skill must be installed and enabled on that computer.
- **Find and open a file** with `/find-and-open ticket.pdf`. Connect the folder on your computer first. Tap the filename in Artifacts to open it in an installed app or save a copy.
- **Deep research:** choose it in Skills or send `/deep-research` followed by a question. Tap **View research steps** to expand any step, or **Sources** to browse web pages across all steps (**Read** means Sovra opened the page; **Search result** means it appeared in search results). Tap a page to open it on your phone. **Partial report** means some steps could not finish. Use **Read report** or **Start of report** to jump to the beginning of a long report.
- **Waiting and unsent messages:** when a message has to wait or cannot be sent, Chat shows what your computer says about it. Your words stay in the message box only when they were not sent. If a waiting message is dropped (for example, because an answer was stopped), tap **Put them back in the message box** to restore the text without sending anything.
- Review WhatsApp and Telegram drafts with **Send** or **Cancel**. Open **Expired drafts** and choose **Review again** for a fresh review. Terminal requests show their own permission choices.
- In Chat, type **group** and press **Send** or Enter. You can also ask “Can you see the group I created?” The guide lists your Sovra groups on the paired computer. Tap **Open Groups** to go there directly. Older computers may offer editable examples such as **Invite someone**. Review the message and tap **Send** when ready. To ask about a WhatsApp or Telegram group, name the app.
- **Chats:** browse and search the computer's saved chat list even when its sidebar
  is closed. On wide screens, history sits beside the conversation; it yields as
  the window narrows or text grows. Older computers use the sidebar-based list.

Chat shows team progress, helper names, and research or work steps as they update on a compatible computer.

When a reply starts, Chat shows “Sovra is thinking…” until the computer
shares a progress message. If the connection drops, keep the app open. It keeps the last view and
tries to reconnect automatically, even if you switch tabs during a refresh.
A reply that finishes on the computer can appear when the connection returns.
If the phone lost confirmation of a message or tap, check the chat or session
before trying again. Sovra won’t send that input twice on its own.

### Check a project document

To check a project document, first link the folder on the computer. In the project's
conversation on your phone, ask “What is the deadline in the linked documents?”
When the computer supplies references, match a number such as `[1]` to the filename and
lines under **Document references**. The names identify the source without opening the file
or granting the phone access to a folder. If you see a note asking you to check the passages,
the reply didn’t specify which passages support each claim. **Copy answer and references** copies the complete
reply to the phone’s clipboard, including the references. If the reply ends in an ellipsis
and the references are missing, pull down to refresh or check the conversation on your computer.

## Code and sessions

- **Code:** follow Sovra's coding helper as it works in a project on your computer. The
  conversation has the whole page: what you asked, what it wrote and what it did. Finished steps
  in a row fold into one line, such as **Read 4 files**. Tap it to see each step, and tap a step
  for the change or output behind it. **…** beside something you asked goes back to before it or
  starts a new session from there.
- The project's name at the top opens **Projects**: each project once, with what needs you in
  it. Tap one to see its sessions. **New project** lets you browse or create a folder on the
  computer.
- A request you sent from Chat waits until it has a project. **Start here** and **Open this
  folder** start it in that folder, and **Keep working on …** starts it there right away. If you
  choose another project you already have, your words wait in the message box on your computer,
  in the session you open next. A new project for a board, such as a Raspberry Pi, needs its
  folder first.
- When your computer shows something else, such as Git or its sessions, open Code or tap
  **Show the conversation** and your phone brings the conversation back there. A session you
  open from **Sessions** shows on your computer too. If the computer has moved on to another
  project, Code says so, and **See its sessions** takes you to them.
- The round button with four squares opens everything in the project: **Files**, **Review
  changes**, **See it running**, **Git**, **Terminal** and **More**. Tap the name at the top to go
  back to the conversation (from **Review merge** it goes to the branches first). On a wide
  screen the six stand in a row, and the one you open stays beside the conversation.
- **See it running** says whether your project runs and where. When its page is open on the
  computer you can load it again, stop the project or give the page more room. To start the
  project, tap **+** in the message box, then **Run the project**. Opening it in a browser works
  only at the computer.
- When a request is finished and files changed, a card says how many. **Open it** shows the
  result, **See changes** shows every file that is different, and **Undo** puts the files back.
- **+** in the message box holds the rest: attach pictures or files from your computer, undo,
  run the project, the AI model, and how much the helper may do without asking. A setting other
  than **Ask first** stays in sight above the box. While the helper works you can send it more
  words, or **Stop** it.
- **Needs your OK** says in plain words what the helper wants to do, with the exact step under
  it. **Allow** approves that one step and **Don’t allow** refuses it. **Show details** shows more.
  When there is little room, **Review request** in the message box shows the card, and **Stop**
  stays in reach. Words you have not sent, also an answer of your own, are still there after you
  look at another page. **More choices** reveals any wider permissions the computer offers, with an explanation
  of which future steps they cover. **Fewer choices** closes them without answering.
- Visual progress appears inside the Code conversation as a page or picture changes.
  Tap **Open it** to use a finished website or HTML app on your phone. A wide Code screen
  shows the result beside the conversation. You can also save a copy.
- A session's goal shows above the message box with **Pause**, **Resume** or **Clear**. When
  you give a session with a goal more words, Code asks whether to **Add to its current goal**
  or **Start it as a separate goal**.
- **Rename** behind the round button, or beside the name on a wide screen, gives the session
  another name. For a project with a board, **Runs on …** there shows where it runs: choose
  another board or computer, or set its address.
- **More** (behind the round button) shows the
  session's name (tap it to rename), folder, and any branch, goal and worktree reported by
  the computer. **How it works** shows who does the coding,
  the model, how much it thinks and how much it asks, each a row you tap to change. A change
  made while the helper works says when it takes hold, right under its row. **Saving your
  work** says what changed since the last save and offers **Save a checkpoint…** and **Try
  an idea on a new branch…**. **Advanced** opens with one tap for everything else, and
  **Archive this session** sits apart and says that its work is kept.

### Sessions

Tap the bird, then **Sessions**, to see your coding conversations.
Each session has a helper. Tap **All projects** or the current project
to switch folders. The list shows that folder’s sessions and shared goals. **See all** brings
back requests in other projects. A fresh **New session** form suggests the selected project.

- Each card shows where the session works, its branch and how many files changed when available.
  Tap the folder row for the full project and worktree paths. Allow or
  decline a step, answer a question, send a message, stop one, or start another.
- Each card shows your last message, what the helper is changing and its formatted reply.
  Tap **Send now** to send a waiting message. If work stopped early, the card explains why.
- A session working in its own copy of the project asks you to confirm **Bring into project**, says what
  stands in the way and which files, and offers to fit its work to the project or update its
  copy. **Save these changes…** saves the project's unsaved changes only after you confirm
  the computer's own question, which lists every file.
- Sessions started on one shared goal are grouped under "Goal: …", above the others.
  The conversation shows the session number, title, helper and goal.
- Choose **Antigravity** under **New session → Helper** or **Code → More → Who does the coding**
  when your computer says it’s ready. If it appears under **Not ready yet**, set up
  [Google Antigravity CLI](https://antigravity.google/docs/cli/acp/) on the paired computer.
  If an older desktop cannot switch an existing session’s helper from your phone, choose
  it on the computer or update Sovra there.
- **New session** says what is missing while **Start** is unavailable, and keeps what you wrote
  and chose when the computer cannot start the session, with the computer's reason. What you
  wrote on Sessions is still there when you leave the page and come back.
- Tap **New project** to browse the computer, then **Open this folder** or **New project here**.
  **Choose a folder…** does the same inside **New session**. New session also lists helpers that are not ready yet, and
  says when a project cannot give sessions their own copy yet.

### Project Git

**Project Git** is available from **Sessions** after you choose one project on an updated
computer, and in **Code** behind the round button, where you can also pick another project.
Looking there changes nothing on your computer's screen. Tap **Git** to see the current branch, worktrees and who’s working in each.
Tap **Review changes** to see the commits and files that would come into the current
branch. Add a checklist if you need one. You can ask a helper in an idle session on that branch
to check it, read the reply in Sessions, then review the branch again. Confirm that
you’ve followed the checklist before **Merge now**. Only committed changes count.
**Pull updates** asks separately before downloading from the tracked branch and
updating the project if it can move forward without a merge. Neither action pushes.

## Projects, boards, artifacts and meetings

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
- Open **More → Projects**, select a project and switch between its **Chats**, **Boards**,
  **Artifacts**, **Meetings**, and **Tools** tabs. Wide screens (`>= 560 dp`, inner width
  `>= 528 dp`) show the projects list beside the workspace, and wide project chats keep the
  same project pane beside your conversation (with **All chats** to switch back to regular
  history). On compact screens, the project bar at the top of Chat opens **Chats**,
  **Artifacts**, **Meetings**, or **Tools** directly.
  - **Chats:** search project chats or tap **New project chat**.
  - **Boards:** manage multiple colour-coded kanban boards per project. Tap **New board**,
    **Rename**, or two-step **Delete**; track completion progress; add, edit, move across
    columns or to another board, set reminders, and **Archive card** / **Restore card**. A
    banner prompts you to **Refresh** if the board changed elsewhere.
  - **Artifacts:** filter by type, read inline with **Part N** indicators,
    **Next part** / **Previous part**, and **Copy text** (hidden when content
    is empty or holds a pairing link).
  - **Meetings:** view, create, edit, resolve conflicts, and add board cards
    directly inside the project without losing an unsaved draft. Choose which board receives
    extracted actions under **Add cards to:**, and see board labels on linked cards.
  - **Tools:** run quick lookups (**Project board**, **Project status**,
    **Files & sources**, **Project notes**, **Reminders**, **Recordings**),
    stage quick drafts (**Add a to-do**, **Write a quick note**) without
    auto-sending, or open project controls on your computer.
- Open **More → Artifacts** for the whole library. Search by name or filter
  by project and type. On wide screens, select an artifact on the left to read
  it inline on the right. Tap a result to read saved text, a note, a meeting,
  extracted file text or a folder listing. Use **Next part** for longer text.
  Recording details are visible here; compatible recordings can also play on the phone.
- To reuse saved work, tap **Add to project** or **Manage projects**. Choose
  a project and confirm the change. **Remove link** keeps the saved work.
  A project always includes work from its own chats. If the connection drops,
  refresh before trying again. On older versions, tap the computer icon to
  reach the existing computer controls.
- Open **More → Meetings**, choose a project and tap **New meeting**. Type a title
  and notes. Tap **Add action**, or write “Alex will send the quote” on a line of
  its own. Pick the target board under **Add cards to:**, review the suggested cards,
  then tap **Save and add cards**. Turn off the board switch to save just the notes.
  Previously skipped actions stay off when you reopen the meeting. Open a saved meeting
  to edit it or check the status and board label of its cards.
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

## Workflows

Open **More → Workflows** for pages built for your phone (also reachable when you run a
workflow from Chat with `/` and its name). Workflows that need you appear first, followed
by active, running, not-ready, and past runs. On wide windows the list stays beside the
open page.

- Tap a workflow to read its steps, see what it can do and why a button waits. **Try it**,
  **Run**, **Turn on**, **Turn off** and **Stop** work directly from the phone; **Stop**
  acts at once. Scheduled workflows show when they start next and offer **Run now**.
  Manual workflows hide the **Turn on** switch.
- A finished try says whether it worked, did not work, or ended early, and why. While a
  changed workflow still runs an older active version, **What runs now** shows it beside
  the new steps.
- Approval questions list everything a yes would do above the buttons; yes unlocks once
  you have scrolled from its start to its end, while **No** never waits. Tapping a
  notification about a workflow opens that question directly.
- Workflow plans Sovra creates in Chat show **Build it**, **Change the plan** and
  **Not now**. Each press is sent once: if no reply arrives, the phone refreshes the
  state and leaves **Try again** to you. Older computers without workflows are asked to
  update.

## Groups

Open **More → Groups** (or ask about groups in Chat and tap **Open Groups**) to start a
group for family or team, or join one by invite link, QR code, or **6-digit code** with
4-emoji verification. Share notes, photos, files and chat messages (**Share with Group…**)
to everyone, a circle, or a person; manage invites with native QR codes, private clipboard
copy, and Android's Share Sheet; edit member roles and circles; ask group memories; and
toggle AI sharing settings.

## Skills and plugin workspaces

- In **Skills**, pick a chat skill or tap **Help and examples** beside a workspace. In Chat, type just the skill name or a command such as `/groups`, then tap **Send** to see its guide. Tap **Help** beside a selected skill to reopen the guide. Opening it preserves an unfinished draft.
- Tap **Use skill** to select a skill. A grey example in the empty message box disappears when you type. The example is never sent. Skills that only open a page take you there directly. Send or remove attached files before opening a page. Clear any unfinished text before choosing an example that fills the message box.
- Some skills need a helper on the paired computer. Keep Sovra open there and tap **Install** or **Connect** in the guide. Follow the progress or finish setup on the computer if prompted. If updates stop, tap **Check status** to see what happened.

### Installed plugin workspaces

Install and approve a workspace plugin in Sovra on your computer. On your paired
phone, open **Skills** and choose its workspace. The same installed page and saved
data are available without another installation. The computer must be running with
phone access enabled. Close and Reopen ask only when the page has something unsaved; a failed
connection keeps your draft and never automatically retries a write. The plugin
template's market example offers candlesticks, volume, a watchlist and notes using
clearly labelled fictional sample prices.

An open plugin workspace keeps its unfinished notes and reading position when you
rotate or resize the phone. Saved workspace data remains on your paired computer.

### Screens from your computer

A screen you build in Sovra on your computer with `/build-ui` runs only there. On the
phone, the questions Sovra asks before building arrive as a message you can answer in your
own words, and a saved screen opens as a short description of what it shows. Open it in
Sovra on your computer to use it.

## More, layout and refreshing

- **More:** every other part of Sovra (Groups, Meetings, Projects, Artifacts, Workflows,
  Schedules, Models, Settings…) and the pages a `/` command opens, such as `/help`, rebuilt
  as phone screens: text, buttons as rows, switches as switches, and a typing bar for text
  boxes. No pictures of the computer. From 560 dp wide (inner width `>= 528 dp` after the
  side rail and padding), the list stays beside mirrored pages, while Projects and Artifacts
  use the full pane (`1280 dp` max). On smaller screens, tap **Options** to return to the
  list. **Code** and **Sessions** also expand up to `1280 dp`, splitting **Code** at
  `>= 660 dp` and showing **Sessions** in two columns at `>= 620 dp`.
- Pull down on Chat, Code, Chats, Skills, More, or the connection page to ask the computer
  for a new view. Settings, the tour, pairing, and an open workspace do not, because a pull
  would not load a new list and reloading a workspace would drop unsaved writing.
- A short tour runs the first time the app opens; **Settings → Show the tour again** replays
  it. Phones get a bottom tab bar; tablets, foldables and wide windows (`>= 600 dp`) get a
  side rail with the bird and **New chat** above the tabs, using Material 3 Expressive tonal
  surfaces and hinge-safe split gutters up to `840 dp`+.
  In Chat and Code the conversation runs on under the buttons, the message box and the tabs, and fades
  out beside them. From Android 12 on these are of frosted glass. With battery saver, with blur
  switched off, on a phone with little memory, or with high-contrast text (Android 16 and later)
  they are solid.

## Notifications and what needs you

- **What needs you:** opening the app shows it. In an empty chat Sovra says it first, with
  **Answer** and **Later**. In an open chat on a phone it is a short line at the top, like
  “Kitchen refit asks”, with **Answer**. On other pages it is a card at the top, with one
  **Open** button. Each goes straight to the session's question or step.
- **Notifications:** tap the bird, then **Notifications**, for the computer's notifications.
  The phone can show them as its own. Tap one to go to that session.
- **Sovra's window closed on the computer:** Sovra and its sessions keep running there, and
  **Sessions** and **Notifications** keep working on the phone: allow a step, answer, message, stop or start
  a session. The other pages say "Sovra’s window is closed on your computer. Your sessions are
  still running.", with a **See your sessions** button, and come back by themselves when the
  window opens; pull down to look again at once. **Open** on a card is unavailable meanwhile,
  because it shows the session in that window.

## Privacy and data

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
- With it off, you see what needs you when you open the app, and the app connects
  only while it is on screen. It cannot wake a sleeping computer.
- Replies are read from the labels Sovra gives each message, so they show as text with
  Sovra's formatting. Desktops without those labels fall back to the plain text inside the
  conversation.

See [Security](../SECURITY.md) for reporting.
