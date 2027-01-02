# Test parity with SovraiOS

Every Jest test in [SovraiOS](https://github.com/Sovra-AI/SovraiOS)'s `src/**/__tests__`
(the earlier React Native/Expo app whose Rust transport crate Android also builds) and the
JUnit test that covers the same case here (`app/src/test/java/ai/sovra/remote/`). The
native Swift iPhone and iPad app is [SovraiOSNative](https://github.com/Sovra-AI/SovraiOSNative).
Some Kotlin tests cover two SovraiOS cases; none of the SovraiOS cases is left out. Keep
this table current when either side changes.

| SovraiOS test (file › name) | Kotlin test |
| --- | --- |
| client › pairs once, then reconnects with Hello without a new invitation | ClientTest.pairsOnceThenReconnectsWithHelloWithoutANewInvitation |
| client › uses up a fresh code when an already-paired phone scans it again | ClientTest.usesUpAFreshCodeWhenAnAlreadyPairedPhoneScansItAgain |
| client › stays paired when the code is already used or refused after Hello | ClientTest.staysPairedWhenTheCodeIsAlreadyUsedAfterHello |
| client › reports a wrong invitation and never treats unreachable as revoked | ClientTest.reportsAWrongInvitationAndNeverTreatsUnreachableAsRevoked |
| client › uses exact sequences starting at 1 and inspects before every mutation | ClientTest.usesExactSequencesStartingAtOneAndInspectsBeforeEveryMutation |
| client › retries only stale observations, which the desktop never delivers | ClientTest.retriesOnlyStaleObservationsWhichTheDesktopNeverDelivers |
| client › never replays a mutation whose reply was lost | ClientTest.neverReplaysAMutationWhoseReplyWasLost |
| client › reconnects reads after the desktop closes an idle connection | ClientTest.reconnectsReadsAfterTheDesktopClosesAnIdleConnection |
| client › re-finds a control by label after reconnecting changes target IDs | ClientTest.refindsAControlByLabelAfterReconnectingChangesTargetIds |
| client › stops on disabled desktops and asks for a fresh look | ProtocolTest.reportsADisabledComputer |
| client › types through the real composer, then presses Enter | ClientTest.typesThroughTheRealComposerThenPressesEnter |
| client › runs a bare /skill instead of only completing its name | ScreensTest.sendsThroughTheRealChatBoxAndRunsABareSkill |
| client › types a /skill with words after it unchanged | ClientTest.typesASkillWithWordsAfterItUnchanged |
| client › types into a chosen field on the computer without pressing Enter | ClientTest.typesIntoAChosenFieldWithoutPressingEnter |
| client › never mistakes a form field for the chat box | ClientTest.neverMistakesAFormFieldOrSearchBoxForTheChatBox |
| client › never types into a search box | ClientTest.neverMistakesAFormFieldOrSearchBoxForTheChatBox |
| client › prefers Sovra's composer over other text inputs | ClientTest.neverMistakesAFormFieldOrSearchBoxForTheChatBox |
| client › opens Chat on the computer when no chat box is showing | ScreensTest.opensChatFirstWhenAnotherPageIsShowing |
| client › stops after opening Chat if there is still no chat box | ClientTest.stopsAfterOpeningChatIfThereIsStillNoChatBox |
| client › explains a missing chat box instead of typing blindly | ParityTest.explainsAMissingChatBoxInsteadOfTypingBlindly |
| client › presses the visible Stop control, or Escape | ClientTest.pressesOnlyTheRealStopControlOrEscape |
| client › never mistakes other "Stop …" buttons for stopping work | ClientTest.pressesOnlyTheRealStopControlOrEscape |
| client › splits long text within the 4 KiB limit | ClientTest.splitsLongTextWithinTheLimitAndCleansPhoneNames |
| client › cleans phone names for the desktop | ClientTest.splitsLongTextWithinTheLimitAndCleansPhoneNames |
| desktop › reads the conversation as messages, in order | ReadersTest.readsTheConversationInOrderAndKeepsPartlyScrolledReplies |
| desktop › lists the open page's controls before the sidebar, without the page shortcuts | ReadersTest.listsTheOpenPagesControlsFirst |
| desktop › knows when the conversation continues above what is shown | ReadersTest.readsTheConversationInOrderAndKeepsPartlyScrolledReplies |
| desktop › keeps a long reply that is partly scrolled out of the conversation | ReadersTest.readsTheConversationInOrderAndKeepsPartlyScrolledReplies |
| desktop › lists the chats shown in the sidebar | ReadersTest.listsChatsPagesAndDestinations |
| desktop › lists the sidebar pages (not New chat, chats or the tour) | ReadersTest.listsChatsPagesAndDestinations |
| desktop › finds sidebar destinations by exact label only | ReadersTest.listsChatsPagesAndDestinations |
| elements › finds the conversation log | ParityTest.findsTheConversationLogOrNone |
| elements › reads only text inside the conversation when there is one | ReadersTest.readsOnlyTextInsideTheConversation, ParityTest.readsAllTextInReadingOrderWithoutAConversation |
| navigate › scrolls a chat out from under the sidebar footer before opening it | ParityTest.scrollsAChatOutFromUnderTheSidebarFooterBeforeOpeningIt |
| navigate › opens a visible chat directly | ParityTest.opensAVisibleChatDirectly |
| navigate › scrolls down to a chat Sovra keeps just outside its list | ReadersTest.scrollsDownToAChatJustOutsideTheList |
| navigate › finds a chat that is not in the list by searching, then clears the search | ScreensTest.findsAChatThatIsNotListedBySearching |
| navigate › says so when a chat cannot be found at all | ReadersTest.saysSoWhenAChatCannotBeFound |
| navigate › searches and scrolls the chat list | ReadersTest.searchesAndScrollsTheChatList |
| navigate › brings up Sovra's chat only when another page is showing | ReadersTest.bringsUpChatOnlyWhenAnotherPageIsShowing |
| skills › reads every skill in the menu, including rows scrolled out of view | ScreensTest.readsEverySkillAndRanksLikeTheDesktop |
| skills › keeps the part of a specialist's description people need | ReadersTest.keepsTheUsefulPartOfASpecialistsDescription |
| skills › ranks matches like the desktop menu | ScreensTest.readsEverySkillAndRanksLikeTheDesktop, ParityTest.ranksSkillsByNameWordAndDescription |
| skills › only treats a leading command still being typed as a / query | ScreensTest.readsEverySkillAndRanksLikeTheDesktop, ParityTest.ranksSkillsByNameWordAndDescription |
| skills › explains Sovra's skill notices in plain words | ScreensTest.readsEverySkillAndRanksLikeTheDesktop, ParityTest.ranksSkillsByNameWordAndDescription |
| skills › opens the menu on the computer, reads it, and leaves the chat box empty | ScreensTest.loadsSkillsFromTheMenuAndLeavesTheChatBoxEmpty |
| ticket › decodes a link produced by the desktop encoder | ProtocolTest.decodesAPairingLinkFromTheDesktopEncoder |
| ticket › rejects everything the desktop decoder rejects | ParityTest.rejectsEveryPairingLinkTheDesktopRejects |
| ticket › accepts only real socket addresses | ParityTest.acceptsOnlyRealSocketAddresses |
| wire › requests built by the client match the desktop fixtures exactly | ProtocolTest.requestsMatchTheDesktopFixturesByteForByte |
| wire › decodes desktop replies strictly | ProtocolTest.decodesDesktopRepliesStrictly |
| wire › parses inspect payloads and drops malformed elements | ParityTest.parsesInspectPayloadsAndDropsMalformedElements |
| wire › validates input like UiRequest::validate | ProtocolTest.validatesInputLikeTheDesktop |
| markdown › splits headings, paragraphs, lists, code and tables | ScreensTest.parsesRepliesIntoBlocks |
| markdown › marks bold, italic and inline code | ParityTest.marksBoldItalicAndInlineCode |
| markdown › leaves plain text alone | ParityTest.leavesPlainTextAlone |
| markdown › renders a full reply without raw markers | ParityTest.rendersAFullReplyWithoutRawMarkers |
| connection-status › shows each step as it happens | ConnectionStatusTest.showsEachStepAsItHappens |
| connection-status › explains slow first tries without blaming the person | ConnectionStatusTest.explainsSlowFirstTries |
| connection-status › counts down to the next try and offers to try now | ConnectionStatusTest.countsDownToTheNextTryAndOffersToTryNow |
| connection-status › keeps the last failure in view while trying again | ConnectionStatusTest.keepsTheLastFailureInViewWhileTryingAgain |
| connection-status › lists what to check after repeated failures | ConnectionStatusTest.listsWhatToCheckAfterRepeatedFailures |
| connection-status › stays quiet for a quick reconnect, then explains | ConnectionStatusTest.staysQuietForAQuickReconnectThenExplains |
| connection-status › names the path in plain words | ConnectionStatusTest.namesThePathInPlainWords |
| connection-status › keeps counting and explains a slow pairing | ConnectionStatusTest.keepsCountingAndExplainsASlowPairing |
| preferences › uses every path unless a testing option narrows it | PreferencesTest.usesEveryPathUnlessATestingOptionNarrowsIt |
| connection-status › shortLogLine keeps the time, level, target and message of a transport log line | ConnectionStatusTest.keepsTheTimeLevelTargetAndMessageOfATransportLogLine |

Android-only: `ReadersTest.keepsEveryChatSeenInTheSidebarsOrder` (the Chats tab's merge, which
lives in a component in SovraiOS), `ProtocolTest.pairsThenControlsWithFreshRevisions`,
`ProtocolTest.neverReplaysInputWhoseReplyWasLost`, `ScannerTest` (QR decoding from camera
frames; iOS decodes with AVFoundation's own reader), and the on-device
`OnboardingTest` (Next walks the tour, Get started and Skip finish it), which SovraiOS covers
with `OnboardingUITest`. `ScreenGalleryTest` renders every remote screen against the
in-memory desktop (`app/src/sharedTest/`, shared by unit and device tests) and saves PNGs; it
runs only with `adb shell am instrument -w -e gallery true …` and writes to
`/sdcard/Android/data/ai.sovra.remote.native/files/gallery/`.

Project switching has its own checks in `AgentsTest` for duplicate folder names,
separate worktree paths, older computers and drafts. `CodeTest` checks that folder
confirmation cannot approve a changed path. On an emulator, `WindowClosedAgentsTest`
switches projects, checks branch and worktree details, starts a form in the selected
folder and checks cancellation before bringing in a copy. `NeedsYouTest` also opens
the project from Code and checks a folder can be browsed before sending anything.

`CodeStepsTest` runs every case of `fixtures/code-steps.json`: which steps fold and what the line
says, the plain words of a step, and when a turn is finished. The iPhone app runs the same file. It
also checks what a waiting step is called. `CodeLookTest` measures the words on the approval card and
on changes in both themes. `AdaptiveLayoutTest` opens a part, folds and a draft and goes from a
narrow window to a wide one and back. `CodeEndsTest` checks on a device that the finish card and the
last file can be scrolled clear of the message box and the tabs, at 100% and 200% text and in a low window.

What stands on the Code page is checked on a device with the page alone or the whole screen, against a
computer that writes down what it was asked to press (`CodeHost.kt`). What can run out of room is
checked at 400 × 800 dp and at 320 × 568 dp with 200% text. `CodeConversationTest` has the bird, the
names on top and every kind of line in the conversation, `CodeMessageBoxTest` the goal, the messages
that wait and what is behind the **+**, and `CodePartsTest` the result beside the conversation, an open
file, the terminal and **More**.
`SessionPage.kt` makes up the pages that the recordings do not hold. `CodeWordsTest` checks whose words
are in a box after another page, another session, a new connection and a restart of the app.
`ChatWordsTest` does the same for the message box of Chat and a restart, also with Settings open.
`MoreChoiceTest` chooses by name from a list that is open on the computer.

`CodeWaysTest` covers where each part is found and which project Git is about. `CodeVisitTest` covers when
the phone goes back to the conversation by itself, and `CodeDraftsTest` the words that were typed and not
sent. `CodeDeskTest` walks the way back against `Desk` in `CodeWindow.kt`, a computer that turns its pages
as the desktop does: `open` turns a page only on a newer one (`bringsOpened`), lists cover or stand
beside, a picker takes only names it has, replies get lost, the connection goes, and somebody works there
at the same time. `CodeWayBackTest` does the same with the whole screen on a
device. The iPhone app has the same rules in `CodeWayTest` and `CodeDraftsTest`.

`CodeTest` covers older approval controls, exact step details, multiple files and a
reused permission button after a stale response. `NeedsYouTest` opens and closes
**More choices** and checks that only the final refusal answers the request.

`AgentsTest` checks that Antigravity is available only when the desktop lists it as
ready. It also checks that a changed session or an older desktop prevents the switch
without typing anything. `NeedsYouTest` starts a session by helper id and switches helpers
in **Code → More** using a single `set_helper` request for the open session.

Coding sessions and notifications: `AgentsTest` (fixtures, request limits, refusals, a lost
reply is never replayed, an older computer, one unreadable helper row, a kept helper that is no
longer ready, a helper chosen by id, a project row without a name, the words both phones say,
sessions grouped by a shared goal, "On the goal", "Changing now" and an unreadable `feature` or
`changing_now` left out alone, messages waiting for a session and `send_waiting`, a stuck session's
reason before its last words, Markdown heard without its marks and an unclosed fence, the
bring-in, fit and save requests byte for byte, which bring-in buttons show and when, a save only
of the files the computer showed, `/goal` added to a goal and the computer's `note`), `CodeTest`
(a refused step and a mode's meaning said once, the goal and the buttons its state allows,
the question when a session with a goal is given another, a setting that waits for the step shown
with a caption, and Stop and switch kept in the More sheet), `CodeMoreTest` (the More sheet's
groups from the computer's real new panel with Advanced closed and open (`code-more`,
`code-more-advanced`), from the older panel kept as `code-more-older`, and from the newer one
with its own section titles, the older Git words in the shared words with the branch name right
above its buttons,
How much it asks read from More's words, from the computer's button at the message box or left out when
neither says it, Git in plain words with the branch and refresh under Advanced, a caption kept
under its row and said once, another helper's own choices kept with Who does the coding, and the
name box while renaming),
`WindowClosedStoreTest` (a refused Send now saying the computer's words and reading the sessions again, Sovra's window closed, one refusal with a working screen
never read as a closed window, access switched off closing the way to the sessions, a failed read
in the background keeping the closed window, a connection kept open not saying "reconnecting"),
`ConnectionStatusTest` (the Sessions page quiet for the first moment of a reconnect, when Notifications
is offered, how often a closed window is looked at), `NotificationsTest` (fixtures, and when a
notification is shown, updated, removed or kept quiet) and `KeepConnectedTest` (what the
ongoing notification says and when it ends). The notification shade, the permission question
and the service itself need a device. They were checked by hand on
an Android 15 emulator paired with Sovra on a computer (2026-12-16): a step that needs an OK
arrived with the app closed, its notification opened the session, **Allow** went through and
the notification went away; a finished session arrived with the app open on another page.

`NeedsYouTest` runs on a device against the in-memory desktop: opening with one, several or
nothing waiting, landing on the step, gone once answered, put aside after opening again, the one
switch, and choosing a folder for a new session. Android's own question is tested after
`adb shell pm revoke ai.sovra.remote.native android.permission.POST_NOTIFICATIONS`, with
`-e permission ask -e class ai.sovra.remote.ui.NeedsYouTest#oneButtonAsksAndroidAndKeepsThePhoneConnected`.

Folders: `FoldersTest` covers the desktop fixtures, Windows paths, names for a new project, a refused
folder, an older computer, a lost connection, and that a start is never replayed. `NeedsYouTest` uses the screen.

SovraiOS-only: the two store tests in `src/state/__tests__/remote.test.ts` (failed tries are
counted and the route is reported; "Try now" never starts a second try). `RemoteStore` here
needs an Android `Context` for its storage, so its progress logic was checked on the emulator
instead; the wording it shows is covered by `ConnectionStatusTest`.

History navigation regressions are mirrored in both apps' `ReadersTest`: expand a collapsed
computer sidebar, stop if it does not open, never replay an expansion whose reply was lost,
and find saved conversations hidden by the Chats/Scheduled filter. Both screen galleries
also tap a history row and check that the requested messages appear. The iOS case starts
in the Chat tab’s compact sidebar and checks that selection reveals the conversation.

`HistoryNavigationMcpTest`, driven by `scripts/test-history.py`, verifies Android history
through Development MCP against a fake computer, including visible failure recovery.

`DocumentReferencesTest` checks inline numbers, paths and line ranges, the caution about
passages supplied to the AI, malformed or partial replies and matching an excerpt to its
full record in the correct chat. Run the [document reference check](development-mcp.md#reproduce-history-navigation-without-personal-data)
for the accessible labels and clipboard on a phone.

## Project meetings

`ProtocolTest` checks the desktop save request and response, reminder and project
suggestions. It also checks that an `@` message gets one Enter even when the
computer declines the request or becomes unreachable. `WindowClosedStoreTest`
checks the warning and original chat draft through a corrected project send.
`MeetingNotebookTest` covers duplicate actions, notes-only saves,
edits, older desktops, conflicting changes, recovery after a lost reply, and what is kept when
an unsaved meeting is put away before or after the computer answers. `KeptMeetingTest` covers
the unsaved meeting on the phone: when it is written and removed, one for each computer,
records that cannot be read, a save without an answer, and that a pairing link is never written.
It uses a stand-in for the Android Keystore, so the encryption itself needs a device.
`NotificationsTest` checks that a high-priority project reminder alerts once
and stays readable when its desktop action has no native equivalent.
Run the [meeting journey](development-mcp.md#reproduce-history-navigation-without-personal-data)
with `--meetings` to exercise the native controls.

`ProjectPageTest` covers a project's page without a device: which item belongs in which
section, when a second request is needed, that a section is called empty only after it was
looked through, counts, rows that stay after a failed refresh, searches that do not reach
another project, Back, an unsaved meeting seen from its own and from another project, that a
page opened by a command is not hidden by one kept for later, and the commands sent, unchanged.
It also covers the way back between a project's page and its chat. `ProjectPageLayoutTest`
follows that way through the app's screen on a device, and checks where a notice and the
answers to the question about unsaved notes stand. It also checks that the gallery of all artifacts
is as it was, with **Make something new** in sight, once the item beside it is closed. How the page
looks and scrolls, folding and unfolding, TalkBack and large text need a device.

`ProjectBoardsTest` compares every board request and answer with the desktop's own examples.
`TaskBookTest` works on a stand-in with several boards (`BoardComputer`): answers that come
late or never, changes from two sides, a task or a board that is gone, words that survive Back and
the deletion of their board, and that nothing is sent twice. The stand-in checks a
change in the desktop's own order, which looks for a changed task before the revision. `TaskStoreTest` switches computers
in between, and `TaskLinesTest` covers what the page and the boards say and where Back leads.
`ProjectPageLayoutTest` opens and makes boards on a device. Dragging the clock, the calendar,
holding a task down, TalkBack and the look need a person with a device.

## Workflows

The example messages in `app/src/sharedTest/resources/fixtures/workflows/` are the desktop's
own, copied unchanged from SovraHarness `8aa7bb33851337605ebdf4789f44b86d9b452f03`, and
`messages-plan-response.json` from `276fd1530c2dde7588a6ba6e3b0b51bb33972f0d`. The merge of
the two, `d9593f22dad28aa6b55826eafc475443300cbfc4`, has all of them as they are here.
`WorkflowsTest` reads every answer among them, with a test for each way a workflow can stand
and a try can end, and writes every request exactly as they do.
`WorkflowCenterTest` checks how often a page is read, and that a press is made once and tried
again only by the person. `WorkflowStoreTest` checks the same through the store, with the
window closed, after a reconnect and after switching computers. `ClientTest` checks what
becomes of a message, with the window's own answers in `fixtures/chat/`: one that was taken
(`told`) is not offered to be sent again nor said to wait once it is in the chat, and one that
was not sent (`notice`) keeps its words. `WorkflowStoreTest` also checks when a chat counts as
quiet: after two looks at its own message box one after the other, never with another page open
there, and anew after a plan was approved. On that depends when the words of a message that
waited are given back. `WorkflowWordsTest` checks what the pages say, that a reason stands
there once, and when a question counts as read. On a
phone, `WorkflowsScreenTest` goes through the pages themselves: reading before a yes, a no that
never waits, a stop that asks nothing, how each try ends, a set time and the starts that did
not happen, a step whose end nobody knows, the largest text, a tablet, what a screen reader
hears and what is left after Android puts the app away. It uses the test rule from
`junit4.v2`, which queues what the app starts as Android does. The older rule can run it in the
middle of a layout, where the chat then fails to scroll to its end. To take pictures or walk
through them with Development MCP, see [Native development](development.md).

## Knowledge

`KnowledgeTest` keeps every message equal to the files `knowledge-*.json`, and checks that an answer
with a wrong part in it is refused, that one part of the home page that cannot be read leaves the
others, that something the person only said opens from a result and cannot be changed, and that a
change goes out once. `KnowledgeBookTest` checks the waiting for the last letter,
late answers to older words, paging without a row twice, what becomes of written words after a
refusal, a lost answer, a change on the computer and the end of the app, that they move to the version
that stands now and never take the place of others, that a lost correction is not taken for another
detail with the same words, that words saved as something new lead to the new detail, that a list that
moved is read from its start without a word, that coming back reads what is open again, keeps every
written word and says nothing when it fails, that what is gone on the computer leaves the lists, that an open
folder is followed where no list shows it, that a line which no longer waits is said to be gone, that
nobody is told that nothing waits while older questions follow, and that no change is sent a second
time by itself. It also chooses another computer while words are on their way and comes back. `RemoteStoreTest` opens the chat of a detail by both ids in a project and by
name without one, and checks that a refusal moves nothing. `KeptKnowledgeTest` checks that unsaved
words lie sealed on the phone under their computer and never with a pairing link. `KnowledgeWordsTest` checks the lines of the home page
and of the results in every state, that “no match” is never said of an empty list nor the other way
round, where Back leads, and what rests while Sovra's window is closed. `SettingsLayoutTest` checks that
**Disconnect** names the unsaved words it deletes. On a device, `KnowledgeLayoutTest` checks that every part can be reached
at 200% text on a 320 dp window, that the search box keeps the focus while results take the place of
the page, that a correction outlives an Activity made anew and stands under what the detail says now,
that an old version leads to the new one, that words for a removed detail become a new one that opens,
that **Remove** and **Cancel** ask first, which answer **Yes** and **No** send, that **Open the chat** hands
on the project and rests without Sovra's window, that coming back to the app shows what is new, the two
panes, and an older computer.

Still to be tried by hand with a real computer: Knowledge with Sovra's window closed, **Open the chat**
for a project's chat, an ordinary one and one that is refused, what the pages say while the computer is
out of reach, a folder that is being read, TalkBack through a correction, a foldable, a split window, and the keyboard in a low
window.

## The bird and an empty chat

`HintsTest` keeps the hints and their order the same as in the iPhone app, and checks that none
repeats before all were said, that a new chat goes on to the next one, also after a restart, and
that a hint this computer cannot follow, or whose skill is switched off there, is left out. `BirdWordsTest` checks what the bird button
says, how it counts what is new and how much of that needs the person, what is said when one or several sessions wait, that
**Later** counts only until the chat has begun and only for what waited then, when the next try is, and that a lost connection is called out in words
that hold through every try. `EmptyChatSizeTest` checks which size of words is chosen for a height.
`ReadingScrollTest` checks when the buttons over the conversation go and come back. `HeadingTest`
checks when a page's title goes under its buttons and the bird, and that a name beside them is never cut
short. `ThemeTest`
checks in both themes that words reach 4.5:1 on every tone they are put on, that the edge of a
box to type in reaches 3:1, and that surfaces and quiet buttons differ in tone from what is
behind them. Words on a tint are checked place by place, from a list in the test: a new place
has to be added there. Words over a map, a picture or the camera are not checked. `GlassTest`
puts the tint of glass over a white and a black photo, the violet of the app and everything Chat
shows, in both themes, and checks that the words on it still reach 4.5:1 and the signs 3:1, that
there is no more tint than those words need, and when glass is solid. On a device, `GlassLayoutTest`
checks that glass shows what is under it now, also after scrolling, that the page is gone beside the
glass and untouched where it rests, that scrolling composes nothing, that a tap never goes through it,
and that the last message stands clear of the message box and the tabs at 100% and 200% text, in a low
window, from right to left and while the draft grows. `ArtifactWordsTest` checks what a tile
says and when, that words on every page and sign read at 4.5:1 in both themes, what **Make something
new** puts in the message box, that it leaves only a project's chat, also when the computer shows another page and does not name the project, where that row stands, and that typed words are not replaced without
asking. On a device, `MakeRowTest` checks that every one of its names can be reached and is whole at
200% text on a 320 dp window. `ArtifactBarsTest` checks when a bar over
Artifacts floats or goes with the words. On a device, `ArtifactBarsLayoutTest` checks that no line stays
behind one and that the search box keeps the keyboard in a low window. `EmptyChatTest` checks that hints and starters only fill the message
box, that typed words are not replaced without asking, that Settings and Add a computer are two
taps away at every width, that nothing is cut at 200% text on a 320 dp window, that **Try it** is above the message box there,
that a window of 360 by 640 dp at ordinary text has the greeting and all three starters in view,
that New chat goes on to the next hint where the computer does not name its chats, that the number on the bird never takes the place of the connection dot, and
that a hint leaves only when the connection is really lost, that the page then says what to check, and that the hint comes back with it. `ChatModelPickerTest`
checks that **AI model** behind the bird waits, and says why, while another request runs. `NeedsYouTest`
opens Sessions and Notifications through the bird, and checks that the sheet has all of what waits when it is opened from Chat and that **Later** lasts through Settings but
not for the next question. `GlassLayoutTest` also checks that the list after `/` ends below the buttons and a project's bar.
`AdaptiveLayoutTest` checks that a long search does not move its box, that the title and the bird of
**More** stay while its list moves, and that no name there is split at up to 200% text.

## More directory and desktop pages

`MorePagesTest` mirrors iOS's `MorePagesTest.swift`: optional `nav_tabs` / `active_tab` /
`active_tab_title` / `active_workspace_plugin` decoding, composer/conversation suppression on
non-Chat tabs, directory entries with badges and scrolled/collapsed sidebars, bidirectional
`openSidebarPage` scrolling and overlay exit, `fillField` replace/clear, multi-scroller
`pressOnPage`, card-scoped buttons, `Alert` and `Slider` items, sub-page back detection,
two-pane de-interleaving without breaking card grids, and real desktop `more-*.json` fixture
assertions. `ScreenGalleryTest` adds `7c-more-directory`, `7d-more-page-picker`,
`7e-more-page-typing`, and `7f-more-directory-large`.

`ChatAiTest` reads **Your chat AI** at the top of **Models** from the desktop's
`my-ais*.json` observations: **More** lists Models and no page of its own for the chat AI,
the page's name and headings, **Go to chat**, **Change the selected AI** and the AIs it
lists, each picker with its value and choices, the sorting switch, Laya, the question
tester, and scrolling to a control above or below the window before pressing it.
`my-ais-older.json` keeps an older computer's **My AIs** page to show the phone still
lists, reads and presses it.
