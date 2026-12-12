#!/usr/bin/env python3
"""Drive the production Android sandbox through its Development MCP on the CI emulator.

The instrumented fixture owns the window and verifies unsaved browser state; this
driver uses only ordinary MCP controls and waits for actual rotation checkpoints.
"""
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
OUT = ROOT / "build/workspace-continuity"
OUT.mkdir(parents=True, exist_ok=True)
spec = importlib.util.spec_from_file_location("bridge", ROOT / "tools/development-mcp/sovra_android_development_mcp.py")
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)
device = bridge.pick_device()
serial = device["udid"]
if os.environ.get("CI") != "true" or not serial.startswith("emulator-"):
    raise RuntimeError("Run this fixture only on the dedicated CI emulator, never a person's phone.")
os.environ["SOVRA_ANDROID_DEVICE"] = serial


def adb(*arguments):
    result = bridge.adb(serial, *arguments)
    if result.returncode:
        raise RuntimeError(result.stderr or "Emulator command failed")
    return result.stdout.strip()


def marker(name):
    return adb("shell", "run-as", bridge.PACKAGE, "sh", "-c", f"'test -f files/workspace-continuity/{name} && echo yes || true'") == "yes"


def signal(name):
    adb("shell", "run-as", bridge.PACKAGE, "touch", f"files/workspace-continuity/{name}")


def wait(check, message):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise AssertionError("Instrumented fixture stopped early; see instrumentation.log")
        if check():
            return
        time.sleep(.2)
    raise AssertionError(message)


def mcp(name, arguments=None):
    reply = bridge.handle({"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": name, "arguments": arguments or {}}})["result"]
    if reply.get("isError"):
        raise AssertionError(reply)
    return reply["content"]


def inspect():
    return mcp("sovra_inspect")[0]["text"]


def note():
    observation = inspect()
    for line in observation.splitlines():
        match = re.match(r'(g\d+-\d+)\s+\w+\s+"My notes"', line)
        if match and "off-screen" not in line and "disabled" not in line:
            return match[1]
    raise AssertionError(f"The visible note field is missing:\n{observation}")


def capture(name):
    (OUT / f"{name}.txt").write_text(inspect())
    (OUT / f"{name}.png").write_bytes(base64.b64decode(mcp("sovra_screenshot")[0]["data"]))


process = None
port = None
try:
    subprocess.run(["./gradlew", ":app:assembleDebugAndroidTest"], cwd=ROOT, check=True, timeout=600)
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/debug/app-debug.apk"))
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"))
    token = secrets.token_urlsafe(32)
    adb("shell", f"run-as {bridge.PACKAGE} sh -c 'mkdir -p files && printf \"%s %s\" {token} {bridge.DEVICE_PORT} > files/{bridge.LAUNCH_FILE}'")
    port = int(adb("forward", "tcp:0", f"tcp:{bridge.DEVICE_PORT}"))
    bridge.save_state(device, token, port)
    with (OUT / "instrumentation.log").open("w") as log:
        process = subprocess.Popen([bridge.ADB, "-s", serial, "shell", "am", "instrument", "-w", "-r", "-e", "class",
                                    "ai.sovra.remote.ui.WorkspaceContinuityTest", "-e", "mcpContinuity", "true",
                                    f"{bridge.PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"], stdout=log, stderr=subprocess.STDOUT)
        wait(lambda: marker("ready"), "Workspace fixture did not open")
        mcp("sovra_click", {"target": note()})
        inspect()
        mcp("sovra_type", {"text": "Unfinished trading note"})
        mcp("sovra_scroll", {"target": note(), "lines": -4})
        capture("draft")
        signal("typed")
        for step in ("landscape", "portrait"):
            wait(lambda: marker(step), f"Workspace did not finish rotating to {step}")
            note()
            capture(step)
            signal(f"{step}-inspected")
        process.wait(timeout=30)
    output = (OUT / "instrumentation.log").read_text()
    if process.returncode != 0 or "OK (1 test)" not in output:
        raise AssertionError("Workspace rotation regression failed; see instrumentation.log")
    print("Android sandbox draft, focus, scroll and browser identity survived rotation; Development MCP inspections and screenshots passed.")
finally:
    if process is not None and process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=10)
    adb("shell", "am", "force-stop", bridge.PACKAGE)
    if port is not None:
        adb("forward", "--remove", f"tcp:{port}")
    bridge.state_path(serial).unlink(missing_ok=True)
