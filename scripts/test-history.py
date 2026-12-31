#!/usr/bin/env python3
"""Verify Android history through Development MCP in an isolated emulator data image.

Run through the shared heavy queue. Requires an installed AVD (or HISTORY_ANDROID_AVD).
The test bundle supplies the fake desktop; no pairing link or personal data is used.
"""
import argparse
import base64
import importlib.util
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--research", action="store_true", help="Follow team updates across repeated outages with an unsent draft")
parser.add_argument("--reviews", action="store_true", help="Check a report and review a draft against a fake desktop")
parser.add_argument("--meetings", action="store_true", help="Create, reopen and edit notes and verify one board action")
parser.add_argument("--project-chat", action="store_true", help="Keep a rejected project note and show the reason without resending")
parser.add_argument("--connector", action="store_true", help="Check helper setup and a skill hint in Chat")
parser.add_argument("--references", action="store_true", help="Read and copy a cited answer at 320 dp, dark theme at 200%%")
parser.add_argument("--compact", action="store_true", help="Retap the active Chat tab at 320 dp with --reviews")
parser.add_argument("--tablet", action="store_true", help="Exercise history beside Chat and resize the real window")
parser.add_argument("--font-scale", type=float, choices=[1.0, 2.0], default=1.0)
args = parser.parse_args()
if args.project_chat and (args.connector or args.compact or args.meetings or args.tablet or args.reviews or args.references or args.research):
    parser.error("--project-chat runs by itself on a phone")
if args.connector and (args.tablet or args.reviews or args.references or args.meetings or args.research or args.compact):
    parser.error("--connector runs by itself on a phone")
if args.meetings and (args.tablet or args.reviews or args.references or args.research):
    parser.error("--meetings runs by itself on a phone")
if args.references and (args.tablet or args.reviews or args.research):
    parser.error("--references runs by itself on a phone")
if args.compact and (not args.reviews or args.tablet):
    parser.error("--compact requires --reviews on a phone")
OUT = ROOT / "build" / "history-mcp" / secrets.token_hex(6)
OUT.mkdir(parents=True)
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
os.environ.setdefault("ANDROID_HOME", str(SDK))
ADB = str(SDK / "platform-tools/adb")
EMULATOR = str(SDK / "emulator/emulator")
SERIAL = "emulator-5580"
spec = importlib.util.spec_from_file_location("bridge", ROOT / "tools/development-mcp/sovra_android_development_mcp.py")
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)
# A previous session may have a launch record for the same emulator port.
bridge.STATE_DIR = OUT / "bridge"
process = None
emulator = None
port = None


def run(*args):
    return subprocess.check_output(args, text=True, timeout=120).strip()


def adb(*args):
    return run(ADB, "-s", SERIAL, *args)


def wait(check, message, seconds=45):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if process is not None and process.poll() is not None:
            raise AssertionError(f"Test host exited early; see {OUT / 'test.log'}")
        value = check()
        if value:
            return value
        time.sleep(0.2)
    raise AssertionError(message)


def mcp(name, arguments=None):
    reply = bridge.handle({"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": name, "arguments": arguments or {}}})["result"]
    if reply.get("isError"):
        raise AssertionError(reply)
    return reply["content"]


def inspect():
    text = mcp("sovra_inspect")[0]["text"]
    rows = []
    for line in text.splitlines():
        match = re.match(r'(g\d+-\d+)\s+(\w+)\s+(".*)', line)
        if match:
            label, _ = json.JSONDecoder().raw_decode(match[3])
            rows.append({"target": match[1], "role": match[2], "label": label, "visible": "off-screen" not in line, "enabled": "[disabled" not in line})
    return text, rows


def visible(label):
    return any(label in row["label"] and row["visible"] for row in inspect()[1])


def click(label):
    _, rows = inspect()
    target = next((row for row in rows if row["visible"] and row["enabled"] and row["role"] in {"button", "tab"} and row["label"] == label), None)
    if target is None:
        return False
    mcp("sovra_click", {"target": target["target"]})
    inspect()
    return True


def type_into(label, text):
    _, rows = inspect()
    target = next((row for row in rows if row["visible"] and row["enabled"] and row["label"] == label and row["role"] == "text_input"), None)
    if target is None:
        raise AssertionError(f"No visible input for {label}:\n{inspect()[0]}")
    mcp("sovra_click", {"target": target["target"]})
    inspect()
    mcp("sovra_type", {"text": text})
    inspect()
    wait(lambda: "mInputShown=true" in adb("shell", "dumpsys", "input_method"), "Software keyboard did not appear")
    adb("shell", "input", "keyevent", "BACK")
    wait(lambda: "mInputShown=true" not in adb("shell", "dumpsys", "input_method"), "Software keyboard did not dismiss")


def marker(name):
    result = subprocess.run([ADB, "-s", SERIAL, "shell", "run-as", bridge.PACKAGE, "test", "-f", f"files/history-mcp/{name}"], capture_output=True, timeout=10)
    return result.returncode == 0


def signal(name):
    adb("shell", "run-as", bridge.PACKAGE, "touch", f"files/history-mcp/{name}")


def snapshot(name):
    (OUT / f"{name}.txt").write_text(inspect()[0])
    block = next(item for item in mcp("sovra_screenshot") if item["type"] == "image")
    (OUT / f"{name}.png").write_bytes(base64.b64decode(block["data"]))
    (OUT / f"{name}-screen.png").write_bytes(subprocess.check_output([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], timeout=15))


def interrupt_link(stage, last_answer, next_answer):
    signal(f"drop-{stage}")
    wait(lambda: marker(f"offline-{stage}"), "Phone did not detect the dropped connection")
    wait(lambda: visible("Can’t reach") and visible(last_answer), "The last answer or reconnect status disappeared")
    snapshot(f"offline-{stage}")
    signal(f"restore-{stage}")
    wait(lambda: visible(next_answer) and not visible("Can’t reach"), "The latest reply did not arrive automatically")
    snapshot(f"reconnected-{stage}")


def research():
    type_into("Message to Sovra", "Research our launch options")
    wait(lambda: click("Send"), "The research request could not be sent")
    wait(lambda: visible("Sovra is thinking…"), "The first status did not show thinking")
    if visible("Reconnecting"):
        raise AssertionError("Reconnecting appeared before any interruption")
    snapshot("thinking")
    signal("thinking")
    wait(lambda: visible("Checking sources…") and visible("Reading project notes"), "The first team update was missing")
    wait(lambda: click("View research steps"), "Steps unavailable")
    wait(lambda: visible("Comparing plans"), "Active step was not expanded")
    wait(lambda: click("Step 1 · Done · 2 sources Review launch costs"), "Completed step unavailable")
    wait(lambda: visible("The estimates match.") and visible("Search result"), "Step details missing")
    snapshot("research-steps")
    wait(lambda: click("Lab study Read · example.test"), "Read page unavailable")
    wait(lambda: marker("source-opened"), "Source did not reach the test browser")
    wait(lambda: click("Close"), "Cannot return to chat")
    wait(lambda: visible("Message to Sovra"), "Chat did not regain focus after closing research steps")
    type_into("Message to Sovra", "Keep this follow-up for later")
    interrupt_link("sources", "Reading project notes", "Reviewed 12 estimates")
    wait(lambda: visible("Comparing estimates…"), "Missing updated progress")
    interrupt_link("estimates", "Reviewed 12 estimates", "Start of report")
    wait(lambda: click("Sources"), "Completed report lost its sources")
    wait(lambda: visible("Field trials") and visible("Lab study"), "Sources missing after reconnect")
    snapshot("research-sources")
    wait(lambda: click("Close"), "Cannot close sources")
    wait(lambda: click("Start of report"), "Cannot jump to report")
    # The merged accessibility label contains the first paragraph at both ends.
    wait(lambda: visible("Research report") and visible("Option 1 has been checked") and
         not visible("Start of report"), "Did not reach the beginning of the report")
    snapshot("research-report")
    if visible("Stop what Sovra is doing") or visible("Comparing estimates…"):
        raise AssertionError("The task still looks active after completion")


if SERIAL in run(ADB, "devices"):
    raise RuntimeError(f"{SERIAL} is already in use; leave the existing emulator alone")
avds = run(EMULATOR, "-list-avds").splitlines()
avd = os.environ.get("HISTORY_ANDROID_AVD") or (avds[0] if avds else None)
if not avd:
    raise RuntimeError("Install an Android AVD before running this check")
try:
    with (OUT / "build.log").open("w") as log:
        subprocess.run(["./gradlew", ":app:assembleDebug", ":app:assembleDebugAndroidTest", "--no-daemon", "--max-workers=2"], cwd=ROOT, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=600)
    with (OUT / "emulator.log").open("w") as log:
        emulator = subprocess.Popen([EMULATOR, "-avd", avd, "-read-only", "-no-snapshot", "-no-boot-anim", "-no-window", "-no-audio", "-port", "5580", "-data", str(OUT / "userdata.img")], stdout=log, stderr=subprocess.STDOUT)
    def booted():
        if emulator.poll() is not None:
            raise AssertionError(f"Emulator stopped; see {OUT / 'emulator.log'}")
        try:
            result = subprocess.run([ADB, "-s", SERIAL, "shell", "getprop", "sys.boot_completed"], capture_output=True, text=True, timeout=10)
        except subprocess.TimeoutExpired:
            # adb can appear before the guest can answer. Keep the overall boot deadline.
            return False
        return result.stdout.strip() == "1"
    wait(booted, "Owned Android emulator did not boot", 300)
    adb("shell", "settings", "put", "system", "font_scale", str(args.font_scale))
    adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
    # Changing density after the test host starts recreates the Activity.
    if args.compact or args.references or args.meetings:
        adb("shell", "wm", "density", "320")
        adb("shell", "wm", "size", "640x1600")
    if args.tablet:
        adb("shell", "wm", "density", "240")
        adb("shell", "wm", "size", "2560x1600")
    (OUT / "configuration.json").write_text(json.dumps({"tablet": args.tablet, "font_scale": args.font_scale}))
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/debug/app-debug.apk"))
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"))
    os.environ["SOVRA_ANDROID_DEVICE"] = SERIAL
    device = bridge.pick_device()
    token = secrets.token_urlsafe(32)
    adb("shell", "am", "force-stop", bridge.PACKAGE)
    command = f"run-as {bridge.PACKAGE} sh -c 'mkdir -p files && cat > files/{bridge.LAUNCH_FILE}'"
    subprocess.run([ADB, "-s", SERIAL, "shell", command], input=f"{token} {bridge.DEVICE_PORT}", text=True, capture_output=True, check=True, timeout=15)
    port = int(adb("forward", "tcp:0", f"tcp:{bridge.DEVICE_PORT}"))
    bridge.save_state(device, token, port)
    if args.connector:
        fixture = ["-e", "connector-mcp", "true", "-e", "look", "dark" if args.font_scale > 1 else "light",
                   "-e", "class", "ai.sovra.remote.ui.NeedsYouTest#setupInSkillHelpPreservesTheEmptyDraftUntilTyping"]
    else:
        fixture = ["-e", "history-mcp", "true", "-e", "project-chat", str(args.project_chat).lower(),
                   "-e", "meetings", str(args.meetings).lower(),
                   "-e", "references", str(args.references).lower(), "-e", "reviews", str(args.reviews).lower(),
                   "-e", "adaptive-history", str(args.tablet).lower(), "-e", "research", str(args.research).lower(),
                   "-e", "class", "ai.sovra.remote.ui.HistoryNavigationMcpTest"]
    with (OUT / "test.log").open("w") as log:
        process = subprocess.Popen([ADB, "-s", SERIAL, "shell", "am", "instrument", "-w", *fixture,
                                    f"{bridge.PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"],
                                   stdout=log, stderr=subprocess.STDOUT)
        wait(lambda: marker("ready"), "Test fixture did not become ready", 90)
        if args.project_chat:
            wait(lambda: visible("Message to Sovra"), "Chat did not open")
            type_into("Message to Sovra", "/note @missing Budget: Keep the quote")
            wait(lambda: click("Send"), "Could not send the project note")
            wait(lambda: marker("note-submitted"), "The project note did not reach the computer")
            type_into("Message to Sovra", " today")
            signal("note-edited")
            wait(lambda: visible("Choose a project before saving this note."), "No explanation for the rejected note")
            snapshot("project-note-refused")
            signal("finished")
            process.wait(timeout=90)
            if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
                raise AssertionError(f"Native chat assertions failed; see {OUT / 'test.log'}")
            print(f"Project note refusal, retained draft and single Enter passed. Evidence: {OUT}")
            raise SystemExit(0)
        if args.meetings or args.connector:
            def find_line(label):
                for _ in range(12):
                    if visible(label):
                        return
                    mcp("sovra_scroll", {"lines": -4})
                    time.sleep(0.35)
                raise AssertionError(f"Missing {label}: {inspect()[0]}")

            def tap(label):
                find_line(label)
                _, rows = inspect()
                labels = [row["label"] for row in rows if row["role"] == "button" and row["visible"] and row["enabled"]
                          and (row["label"] == label or row["label"].startswith(label + " "))]
                if len(labels) != 1 or not click(labels[0]):
                    raise AssertionError(f"Cannot tap {label}: {inspect()[0]}")
                time.sleep(0.5)

        if args.connector:
            field = "Message to Sovra"
            wait(lambda: visible(field), "Chat did not open")
            type_into(field, "/browse-the-web")
            tap("Send")
            wait(lambda: visible("Install Chrome helper"), "The setup card did not open")
            find_line("Check a public page")
            tap("Install Chrome helper")
            wait(lambda: visible("55%"), "Setup progress did not appear")
            snapshot("installing")
            signal("progress-seen")
            wait(lambda: visible("Ready to use"), "Setup did not complete")
            tap("Use skill")
            wait(lambda: visible("Find the opening hours"), "The skill hint did not appear")
            fields = [line for line in inspect()[0].splitlines() if "text_input" in line and field in line]
            if len(fields) != 1 or "value=" in fields[0]:
                raise AssertionError("Expected one empty message box with an example hint")
            snapshot("hint")
            type_into(field, "Check the cafe")
            wait(lambda: "Find the opening hours" not in inspect()[0], "The hint stayed after typing")
            signal("finished")
            process.wait(timeout=90)
            if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
                raise AssertionError(f"Native setup assertions failed. See {OUT / 'test.log'}")
            print(f"Android skill setup and hint passed through Development MCP. Evidence in {OUT}")
            raise SystemExit(0)
        if args.meetings:
            type_into("Message to Sovra", "@kit")
            tap("@Kitchen")
            wait(lambda: visible("Add todo to call Malik tomorrow at 9am"), "No reminder example for this project")
            snapshot("project-suggestion")
            tap("More")
            tap("Meetings")
            tap("Kitchen")
            tap("New meeting")
            type_into("Meeting title", "Site visit")
            find_line("Meeting notes")
            type_into("Meeting notes", "Measured the room.\nAction: Call Malik")
            find_line("• Call Malik")
            snapshot("actions")
            tap("Save and add cards")
            wait(lambda: visible("Saved and added 1 card to the board."), "No saved meeting confirmation")
            find_line("Call Malik · To do")
            snapshot("saved")
            tap("Back to meetings")
            tap("Site visit")
            find_line("Meeting notes")
            type_into("Meeting notes", "\nDone.")
            tap("Save notes")
            wait(lambda: visible("Meeting saved."), "No edit confirmation")
            find_line("Call Malik · To do")
            snapshot("edited")
            signal("finished")
            process.wait(timeout=90)
            if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
                raise AssertionError(f"Native meeting assertions failed; see {OUT / 'test.log'}")
            print(f"Project meeting, preview, save, reopen and edit passed. Evidence: {OUT}")
            raise SystemExit(0)
        if args.references:
            copy = "Copy answer and references"
            wait(lambda: visible(copy) or visible("Document references"), "No cited reply")
            if not visible("July 22 [1]. Check [2]."):
                mcp("sovra_scroll", {"lines": 12})
            wait(lambda: visible("July 22 [1]. Check [2].") and visible("Document references"), "Missing inline markers or heading")
            snapshot("answer")
            for label in ("Reference 1, adgm/policy.pdf, lines 12–15", "Reference 2, rules.md, line 7", copy):
                if not visible(label):
                    mcp("sovra_scroll", {"lines": -3})
                wait(lambda: visible(label), f"Missing {label}")
            snapshot("references")
            wait(lambda: click(copy), "Cannot copy answer with references")
            wait(lambda: visible("Copied"), "Copy did not complete")
            signal("finished")
            process.wait(timeout=90)
            if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
                raise AssertionError(f"Native clipboard assertions failed; see {OUT / 'test.log'}")
            print(f"Cited reply, accessible rows and copy passed with fake transport. Evidence: {OUT}")
            raise SystemExit(0)
        if args.reviews:
            wait(lambda: visible("Report with sources"), "Saved report missing")
            wait(lambda: click("Expired drafts (1)"), "Expired draft list missing")
            wait(lambda: visible("Meet at noon?"), "Draft text missing")
            wait(lambda: click("Review again"), "Could not renew draft")
            wait(lambda: visible("Cancel") and visible("Meet at noon?"), "Fresh review missing")
            snapshot("review")
            wait(lambda: click("Send"), "Send missing")
            wait(lambda: not visible("Meet at noon?") and visible("Report with sources"), "Draft not consumed")
            if args.compact:
                adb("shell", "wm", "size", "640x1280")
                wait(lambda: "window 640×1280" in inspect()[0] and visible("Report with sources"), "Compact chat missing")
                snapshot("compact")
            else:
                wait(lambda: click("Chats"), "History tab missing")
                wait(lambda: visible("Plan the launch"), "Saved conversation missing")
            wait(lambda: click("Chat"), "Chat bubble missing")
            wait(lambda: visible("What can Sovra do for you?") and visible("Message to Sovra") and not visible("Report with sources"), "Chat did not open a fresh conversation")
            snapshot("fresh-chat")
            signal("finished")
            process.wait(timeout=90)
            if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
                raise AssertionError(f"Native review assertions failed; see {OUT / 'test.log'}")
            print(f"Report, renewal and one Send passed with fake transport. Evidence: {OUT}")
            raise SystemExit(0)
        snapshot("history")
        if args.tablet:
            wait(lambda: visible("Your chats"), "Wide window did not show history beside Chat")
            type_into("Message to Sovra", "Keep this unfinished chat request")
            type_into("Search your chats", "quiet")
            wait(lambda: visible("Quiet café") and not visible("Plan the launch"), "Local search did not filter history")
            snapshot("searched")
            signal("searched")
            wait(lambda: marker("search-checked"), "Native local-search checks did not complete")
            if not click("Clear search"):
                raise AssertionError("History search could not be cleared")
            for stage, size, wide in [("narrow", "640x960", False), ("wide-again", "2560x1600", True)]:
                adb("shell", "wm", "size", size)
                signal(stage)
                wait(lambda: marker(f"{stage}-checked"), f"Native resize checks did not complete: {stage}")
                wait(lambda: visible("Your chats") == wide, f"History did not adapt: {stage}")
                snapshot(stage)
        wait(lambda: click("Plan the launch"), "History row could not be clicked")
        wait(lambda: visible("A reply from the older chat.") and visible("Message to Sovra"), "The selected conversation did not appear")
        snapshot("opened")
        interrupt_link("connection", "A reply from the older chat.", "The answer finished while the phone was offline.")
        if "Keep this unfinished chat request" in inspect()[0]:
            raise AssertionError("A draft leaked into the selected conversation")
        if args.research:
            research()
        else:
            type_into("Message to Sovra", "/find ")
            def file_command():
                return next((row for row in inspect()[1] if row["visible"] and row["label"].startswith("/find-and-open")), None)
            command = wait(file_command, "No /find-and-open suggestion")
            snapshot("find")
            command = wait(file_command, "File skill disappeared")
            mcp("sovra_click", {"target": command["target"]})
            wait(lambda: visible("Find and open") and not visible("/find-and-open"), "Could not select file skill")
            snapshot("selected")
            if not visible("Chats"):
                adb("shell", "input", "keyevent", "KEYCODE_BACK")
        signal("opened")
        wait(lambda: marker("browse-ready"), "History fixture did not prepare the failure case")
        wait(lambda: click("Chats"), "Chats tab could not be opened")
        wait(lambda: visible("Plan the launch"), "History list did not appear again")
        signal("list-ready")
        wait(lambda: marker("error-ready"), "History failure case did not become ready")
        wait(lambda: click("Plan the launch"), "History row could not be clicked in failure case")
        wait(lambda: visible("Could not open that chat") and visible("Plan the launch"), "Failed navigation did not keep history and show an error")
        snapshot("error")
        signal("finished")
        process.wait(timeout=90)
    if process.returncode != 0 or "OK (1 test)" not in (OUT / "test.log").read_text():
        raise AssertionError(f"Native assertions failed; see {OUT / 'test.log'}")
    print(f"Android history and visible failure passed through Development MCP. Evidence: {OUT}")
finally:
    if emulator is not None and emulator.poll() is None and process is not None:
        try:
            (OUT / "last-screen.png").write_bytes(subprocess.check_output([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], timeout=15))
            (OUT / "windows.txt").write_text(adb("shell", "dumpsys", "window", "windows"))
        except (subprocess.SubprocessError, OSError):
            pass
    if process is not None and process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()
    if port is not None:
        subprocess.run([ADB, "-s", SERIAL, "forward", "--remove", f"tcp:{port}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
        bridge.state_path(SERIAL).unlink(missing_ok=True)
    if emulator is not None and emulator.poll() is None:
        try:
            subprocess.run([ADB, "-s", SERIAL, "emu", "kill"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
        except subprocess.TimeoutExpired:
            emulator.terminate()
        try:
            emulator.wait(timeout=30)
        except subprocess.TimeoutExpired:
            emulator.kill()
            emulator.wait()
    if emulator is not None and emulator.poll() is not None:
        for image in OUT.glob("userdata*"):
            if image.is_file():
                image.unlink()
