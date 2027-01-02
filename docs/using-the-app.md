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

Choose **Settings → Disconnect** on your phone (it asks first and says what it does, also when
words for Knowledge or meeting notes are not saved yet and would be deleted from the phone) or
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
- Open **More → Projects** and choose a project. Everything in it is on one page:
  **Boards**, **Chats**, **Files and notes**, **Meetings**, **Artifacts** and
  **Ask about this project**. Everything takes one line: its name and, at the end, a short
  word such as the day of a chat or the kind of an artifact. Boards are listed with what is
  left on each. The other parts show their newest three things. Tap **See all** for the full
  list. Files, folders and notes are tabs of one list, and so are saved work and recordings.
  Back returns to where you were on the page.
  - **Ask about this project**, the button at the bottom, starts a new chat in the project.
  - **Add** (the plus at the top) starts a new chat, meeting notes, a task, a board or a note.
    A note is put in the message box for you to finish. Nothing is sent by itself.
    **Files or a folder** opens Sovra on your computer, where files are added.
  - **More choices** (the three dots) has **Refresh** and **Open on your computer**, where
    you can rename, share or delete the project and edit its instructions.
  - **Boards** shows every board on one line, for example “Design” and “3 tasks left”. Tap a
    board to open it, or **New board** below them to make one. With more than five boards the
    page shows five, those with something left first, and **See all** shows the rest. See
    [Boards](#boards).
  - **Ask about this project** holds ready questions such as **Project status** and **Show
    reminders**. Tap one and Sovra answers in the project's chat, even without an AI model.
  - On a wide screen the page stays on the left and what you open appears on the right.
    Beside a project's chat you see the same page, and **All chats** at its top leads back
    to your other chats. On a small screen, the project bar at the top of Chat opens the
    page: tap the project's name for the top of it, or a button for **Boards**, **Meetings**
    or **Artifacts**.
  - Back leads to where you came from. From a chat you opened on a project's page it leads
    to that page, as you left it. From a page you opened with the bar over a project's chat
    it leads back to that chat. Once you change tabs yourself, Back in Chat leaves the app.
  - Searches and the chosen type belong to one project. They are cleared when you open
    another one.
  - The phone keeps one unsaved meeting for each computer, also when Android closes the app
    or you switch to another computer. Its project shows it as **Not saved yet**, and
    any other project tells you where it is and takes you there. **Meetings** in **More**
    says **Not saved yet** too, and opens it. Leaving the meeting asks first: **Keep for
    later** keeps it, **Discard changes** drops it. Tapping **More** again, changing tabs or
    opening a page with a command like `/help` keeps it without asking. Starting another
    meeting asks too, because that would replace it. The words are removed from the phone
    when you save or discard them, or disconnect that computer. Notes with a pairing link in
    them are kept only while the app is open.
- Open **More → Artifacts** for the whole library as a gallery. A tile shows an
  item's first page in a frame, or a sign for files, folders, recordings, pictures and web
  pages. Its name, when it was edited and its project stand below. Search by name, or swipe the tabs under the search box to see one kind:
  **Saved work**, **Files**, **Notes**, **Folders**, **Meetings** or **Recordings**.
  Tap the folder button to show one project. “In Kitchen” then stays under the search
  box; tap the cross beside it to see all projects again. The list runs on under the search
  and the tabs. When the window is low or the text large, they go away as you scroll down and
  come back when you scroll up.
- **Make something new** stands over the gallery: a document, checklist, table, web page,
  picture, diagram or code. Swipe the row sideways to see them all. A tap opens Chat with
  the start of a sentence for you to finish; nothing is sent until you send it. You stay in the
  chat that is open on your computer, or get a new ordinary one if that is a project's. **Other** only
  opens Chat. The row makes way while you search, pick a kind or a project, or read an item.
- Tap an item to read saved text, a note, a meeting, extracted file text or a
  folder listing. On wide screens the list becomes rows on the left and the item
  opens on the right; close it with the cross to get the whole gallery back. Use **Next part** for longer text.
  Recording details are visible here. Play recordings on the computer.
- To reuse saved work, open it and tap **Projects** (the folder button on wide screens). Choose
  a project and confirm the change. **Remove link** keeps the saved work.
  A project always includes work from its own chats. If the connection drops,
  refresh before trying again. On older versions, tap the computer icon
  (**Open on your computer**) and do it there.
- Open **More → Meetings**, choose a project and tap **New meeting**. Type a title
  and notes. Tap **Add action**, or write “Alex will send the quote” on a line of
  its own. Review the suggested tasks, then tap **Save and add tasks**. Turn off
  the board switch to save just the notes. In a project with several boards, **Add tasks
  to** chooses the one they go to. Previously skipped actions stay off
  when you reopen the meeting. Open a saved meeting to edit it or
  check the status of its tasks.
- For a reminder, write “Action: Call Malik tomorrow at 9am” in the notes. Times
  follow your computer. Turn on notifications on your phone to receive alerts.
  From Chat you can also type `@`, choose a project and finish the message with
  “Add a task to call Malik tomorrow at 9am”. For a one-word project, try
  `@Kitchen add a task to call Malik tomorrow at 9am`. Tap **Send** when ready.
  If the computer can’t open the project or needs you to remove an attachment,
  the phone shows the reason and keeps your draft in the original chat. If
  delivery is uncertain, check the computer before sending again.
- A lost save reply offers **Check save**. If someone changed the notes, compare
  their version with your draft before choosing which to keep. If the app closes
  before the answer arrives, **Check save** is still there when you come back.

### Boards

A project keeps its tasks on boards. Tap a board on the project's page to open it. Its tasks
stand under **To do**, **In progress** and **Done**, side by side where there is room.

- The names of the project's boards stand above the tasks, each with a dot in the board's
  colour and the number of tasks left on it. Tap one to go to that board. **New board** is
  after the last name and on the project's page. A project can have up to 20. Going back
  without making it leads to where you were, and a new board is open once it is made.
- Tap the plus at the top or beside a column to add a task. It has a title and, if you
  like, details and a reminder. Choose the day and the time; they follow your computer's
  clock. **Where it stands** is its column, and with more than one board also its board.
- Tap the ring before a task to tick it off, and tap it again to take that back. Tap a task
  to change it. Hold it down to move it to another column or another board, or to archive it.
  **Show archived tasks** at the end of the page lists what was archived; open one and tap
  **Restore task** to bring it back.
- Until a project's only board has had a task, its page says what a board is.
- The three dots at the top have **Name and colour**, **Delete this board** and **Refresh**.
  Deleting asks first. The board's tasks go with it and can't be brought back, so move the
  ones you need to another board first. The last board stays.
- What you write is kept until it is saved, also when you go back, open another project or
  delete the board it was meant for. It stands at the top of **Boards** and of an open board
  as **Not saved yet**. The phone keeps it while the app is running, not after Android has
  closed the app. It asks before the name of another board replaces one you have not saved.
- A change is sent once. If your computer does not answer, the phone looks up whether it
  was done, or asks you to tap **Refresh**. If somebody changed the same words of a task,
  you see both and choose. If a task or a board is no longer on the computer, the phone reads
  the boards again and says what you can do with your words.
- On an older computer **Boards** holds two questions instead, **Show the boards** and
  **Show reminders**, which Sovra answers in the project's chat.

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

## Knowledge

Open **More → Knowledge** for what Sovra knows. It also works while Sovra's window on your
computer is closed: tap **Open Knowledge** on the page that says so.

- **Find anything…** looks through your saved details, files, people, projects and saved work
  while you type. The best match stands first. The tabs under the box show one kind. Clear the
  box to get the page back. “No match” means that nothing fits these words, not that nothing is
  saved.
- Tap a result to open it. Of a file you see the wording that fits, and **Show the folder**; the
  file itself opens on your computer. Saved work opens with **Read it here**, and a project, or a
  task or meeting in one, with **Open this project**. Back leads to the results again.
- **Waiting for you** is there only when Sovra noticed something and wants your yes or no. Tap
  **Have a look**. **Yes, save it** saves the sentence, **No** leaves it out. Your files and chats stay
  as they are. Your computer hands out a few at a time; older ones follow once you have answered.
- **About you** shows the newest details. **See all** opens all of them, the box **Tell Sovra
  something, or correct it**, and the switch **Remember things from my chats**. Turning it off
  keeps what is saved. To see what was corrected or removed too, tap the three dots, then
  **Also show what was corrected or removed**.
- Tap a detail to see where it comes from and what it said before. **Correct** changes its
  words and keeps the earlier ones. **Remove** asks first. Sovra then stops using the detail.
  Nothing is deleted: its words and the chat it came from stay on your computer.
  **Open the chat** goes to that chat, in its project if it belongs to one.
  If your computer cannot open it, the page says why and stays where it is.
- **Open the chat**, **Open this project** and **Open on your computer** need Sovra's window there.
  While it is closed they are grey, and the page says why below them.
- When you come back to the app, or the connection is back, the page reads again what you see. Your
  place and your words stay.
- While your phone looks for your computer, the page shows what Sovra knew when it last looked, and
  you can go on writing. Before the first look it says that everything shows once it is connected.
  If Sovra's window was closed the whole time since you opened the app, the connection page takes
  its place until your computer answers. Then you are back where you were, and what you wrote is there.
- **This no longer waits for an answer.** means that a sentence you just answered is no longer on
  the list: your answer arrived, or somebody answered it on the computer.
- What you are writing stays when you go back, turn the phone or close the app, and stands at the
  top of Knowledge as **Not saved yet**. **Cancel** asks before it drops your words. Words with a
  pairing link in them are kept only while the app is open.
- A change is sent once. If your computer does not answer, the phone looks whether your words
  arrived. If they did not, tap **Send it again**, or change them first. If the detail changed on
  your computer meanwhile, tap **Read it again**. Your words stay under what it says there now, and
  **Save correction** saves them. If it was removed there, you can save them as something new, and
  the new detail opens.
- An earlier version is shown as it was. **See what it says now** opens the one that took its place.
- **Folders** shows what Sovra reads and how far it is. Open one to see what could not be read,
  and to **Read again** or **Stop reading**. What was read before you stop stays. After that, Sovra
  reads the folder again only when you ask.
- **People** shows who Sovra knows and how you reach them. **Map** opens the links between
  people, places and things as a list.
- Adding or removing a folder, choosing a search helper, writing to somebody, joining two entries
  of one person and the drawn map are on your computer. **Open on your computer** opens that page
  there and here.
- With room for two panes, what you open stands beside the list. Close it with the cross.
- **Update Sovra on your computer to see Knowledge here.** means that the Sovra there is older.
  **Open on your computer** still shows its page.

## More, layout and refreshing

- **More:** every other part of Sovra (Groups, Meetings, Projects, Artifacts, Knowledge, Workflows,
  Schedules, Models, Settings…) and the pages a `/` command opens, such as `/help`, rebuilt
  as phone screens: text, buttons as rows, switches as switches, and a typing bar for text
  boxes. No pictures of the computer. From 560 dp wide (inner width `>= 528 dp` after the
  side rail and padding), the list stays beside mirrored pages, while Projects,
  Artifacts and Knowledge use the full pane (`1280 dp` max). On smaller screens, tap **Options** to return to the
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
