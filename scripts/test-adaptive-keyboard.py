#!/usr/bin/env python3
"""Exercise the native Code keyboard and rotation through Development MCP on an owned CI emulator.

The fixture owns the real window and verifies keyboard bounds and the unsent draft.
Queue this script with heavy; the caller owns emulator startup and cleanup.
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
OUT = ROOT / "build/adaptive-keyboard" / secrets.token_hex(6)
OUT.mkdir(parents=True, exist_ok=True)
spec = importlib.util.spec_from_file_location("bridge", ROOT / "tools/development-mcp/sovra_android_development_mcp.py")
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)
if not os.environ.get("SOVRA_ANDROID_DEVICE", "").startswith("emulator-"):
    raise RuntimeError("Choose an explicitly owned emulator with SOVRA_ANDROID_DEVICE.")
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
    return adb("shell", "run-as", bridge.PACKAGE, "sh", "-c", f"'test -f files/adaptive-keyboard/{name} && echo yes || true'") == "yes"


def signal(name):
    adb("shell", "run-as", bridge.PACKAGE, "touch", f"files/adaptive-keyboard/{name}")


def wait(check, message):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise AssertionError(f"Instrumented fixture stopped early; see {OUT}/instrumentation.log")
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


def target(label):
    observation = inspect()
    for line in observation.splitlines():
        match = re.match(r'(g\d+-\d+)\s+\w+\s+"' + re.escape(label) + r'"', line)
        if match and "off-screen" not in line and "disabled" not in line:
            return match[1]
    raise AssertionError(f"The visible {label} is missing:\n{observation}")


def capture(name):
    observation = inspect()
    assert '"Hide keyboard"' not in observation, f"{name}: Hide keyboard button must not be shown"
    (OUT / f"{name}.txt").write_text(observation)
    (OUT / f"{name}.png").write_bytes(base64.b64decode(mcp("sovra_screenshot")[0]["data"]))


process = None
port = None
try:
    with (OUT / "build.log").open("w") as build_log:
        subprocess.run(["./gradlew", ":app:assembleDebug", ":app:assembleDebugAndroidTest"], cwd=ROOT,
                       stdout=build_log, stderr=subprocess.STDOUT, check=True, timeout=600)
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/debug/app-debug.apk"))
    adb("install", "-r", str(ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"))
    token = secrets.token_urlsafe(32)
    adb("shell", f"run-as {bridge.PACKAGE} sh -c 'mkdir -p files && printf \"%s %s\" {token} {bridge.DEVICE_PORT} > files/{bridge.LAUNCH_FILE}'")
    port = int(adb("forward", "tcp:0", f"tcp:{bridge.DEVICE_PORT}"))
    bridge.save_state(device, token, port)
    with (OUT / "instrumentation.log").open("w") as log:
        process = subprocess.Popen([bridge.ADB, "-s", serial, "shell", "am", "instrument", "-w", "-r", "-e", "class",
                                    "ai.sovra.remote.ui.AdaptiveKeyboardTest", "-e", "mcpKeyboard", "true",
                                    f"{bridge.PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"], stdout=log, stderr=subprocess.STDOUT)
        wait(lambda: marker("ready"), "Code fixture did not open")
        mcp("sovra_click", {"target": target("Request for the coding helper")})
        inspect()
        mcp("sovra_type", {"text": "Keep this unfinished code request"})
        signal("typed")
        for step in ("portrait", "landscape", "review-request", "landscape-again", "portrait-again", "keyboard-hidden"):
            wait(lambda: marker(f"{step}-ready"), f"Code did not reach {step}")
            if step == "review-request":
                mcp("sovra_click", {"target": target("Review request")})
            elif step == "landscape-again":
                mcp("sovra_click", {"target": target("Request for the coding helper")})
            elif step == "keyboard-hidden":
                prev = json.loads((OUT / "portrait-again.json").read_text())
                tap_x = max(1, int(prev["window_width"] // 2))
                tap_y = max(120, int(prev["composer_top"] // 2))
                adb("shell", "input", "tap", str(tap_x), str(tap_y))
            signal(f"{step}-go")
            wait(lambda: marker(step), f"Code did not finish rotating to {step}")
            if step == "review-request":
                mcp("sovra_scroll", {"target": target("The helper is waiting for your OK"), "lines": -12})
            capture(step)
            (OUT / f"{step}.json").write_text(adb("shell", "run-as", bridge.PACKAGE, "cat", f"files/adaptive-keyboard/{step}.json"))
            screenshot = subprocess.run([bridge.ADB, "-s", serial, "exec-out", "screencap", "-p"], check=True, capture_output=True, timeout=15)
            (OUT / f"{step}-screen.png").write_bytes(screenshot.stdout)
            signal(f"{step}-inspected")
            print(f"Captured {step}: {OUT}", flush=True)
        process.wait(timeout=30)
    output = (OUT / "instrumentation.log").read_text()
    if process.returncode != 0 or "OK (1 test)" not in output:
        raise AssertionError(f"Code keyboard regression failed; see {OUT}/instrumentation.log")
    print(f"Android Code keyboard, rotation and draft checks passed: {OUT}")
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
