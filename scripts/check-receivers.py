#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks that receivers registered at run time take only protected system broadcasts (ADR 0049, decision 3).

    python3 -I scripts/check-receivers.py [--self-test] [--apk APK ...]

The editions define no permission of their own, so that a key rotation can take every capability from a key that
leaked (the maintainer, 2026-11-30); androidx.core's DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION is removed from both
manifests. Below Android 13 a receiver registered without it is open to any app, which is safe only for broadcasts
that only the system can send. So, in the Kotlin and Java sources of android/ (tests aside):
- registerReceiver is called only in SystemBroadcasts.kt, the one way to register;
- every IntentFilter(...) and addAction(...) names an action of SystemBroadcasts.PROTECTED;
- every action of PROTECTED is, by its comment, the string its constant stands for, and that string is a
  protected-broadcast of AOSP's core manifest as scripts/testdata/aosp-protected-broadcasts.txt records it.
With --apk, each release APK must hold neither the permission (aapt2) nor the string androidx.core builds it from in
its code, which would mean that something, a library included, still registers through ContextCompat. --self-test
plants each mistake in a copy and fails if one goes unseen. Part of scripts/check.sh.
"""
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
HELPER = "android/shared/src/main/java/org/visadahyu/datapavan/safety/SystemBroadcasts.kt"
RECORD = "scripts/testdata/aosp-protected-broadcasts.txt"
PERMISSION = "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
# What each constant the sources may name stands for (Android's own values).
CONSTANTS = {
    "Intent.ACTION_SCREEN_ON": "android.intent.action.SCREEN_ON",
    "Intent.ACTION_SCREEN_OFF": "android.intent.action.SCREEN_OFF",
    "Intent.ACTION_USER_PRESENT": "android.intent.action.USER_PRESENT",
    "Intent.ACTION_TIME_CHANGED": "android.intent.action.TIME_SET",
    "Intent.ACTION_PACKAGE_ADDED": "android.intent.action.PACKAGE_ADDED",
    "Intent.ACTION_PACKAGE_REMOVED": "android.intent.action.PACKAGE_REMOVED",
    "Intent.ACTION_PACKAGE_REPLACED": "android.intent.action.PACKAGE_REPLACED",
    "Proxy.PROXY_CHANGE_ACTION": "android.intent.action.PROXY_CHANGE",
}


def short(name):
    """A constant as the sources may write it, fully qualified or not, as Intent.X or Proxy.X."""
    return re.sub(r"^(android\.content\.|android\.net\.)", "", name.strip())


def check(root):
    problems = []
    record = set(re.findall(r'<protected-broadcast android:name="([^"]+)" />', (root / RECORD).read_text()))
    helper = (root / HELPER).read_text()
    block = re.search(r"val PROTECTED: Set<String> = setOf\((.*?)\n    \)", helper, re.S)
    if not block:
        return [f"{HELPER}: no PROTECTED set"]
    protected = {}
    for line in block.group(1).strip().splitlines():
        entry = re.fullmatch(r"\s*([\w.]+),\s*// (\S+)", line)
        if not entry:
            problems.append(f"{HELPER}: \"{line.strip()}\" is not \"CONSTANT, // its action\"")
            continue
        constant, action = short(entry.group(1)), entry.group(2)
        if CONSTANTS.get(constant) != action:
            problems.append(f"{HELPER}: {constant} is not {action}, or is not one this check knows")
        if action not in record:
            problems.append(f"{HELPER}: {action} is not a protected broadcast in {RECORD}")
        protected[constant] = action

    for path in sorted((root / "android").rglob("*")):
        if path.suffix not in (".kt", ".java") or not path.is_file():
            continue
        relative = path.relative_to(root).as_posix()
        if re.search(r"/(build|build-advanced|\.gradle|\.gradle-advanced)/|/src/(test|androidTest)/", relative):
            continue
        text = path.read_text(encoding="utf-8")
        if relative != HELPER and re.search(r"\bregisterReceiver\s*\(", text):
            problems.append(f"{relative}: registers a receiver itself; use SystemBroadcasts.register")
        for match in re.finditer(r"\b(?:IntentFilter|addAction)\s*\(\s*([^),]+)", text):
            argument = short(match.group(1))
            if argument and argument not in protected and argument not in protected.values():
                line = text.count("\n", 0, match.start()) + 1
                problems.append(f"{relative}:{line}: {argument} is not a protected system broadcast of SystemBroadcasts.PROTECTED")
    return problems


def check_apks(apks):
    problems = []
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(pathlib.Path.home() / "Android/sdk")
    tools = sorted((pathlib.Path(sdk) / "build-tools").glob("*/aapt2"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    for apk in apks:
        dump = subprocess.run([str(tools[-1]), "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
                              capture_output=True, text=True, check=True).stdout
        if PERMISSION in dump:
            problems.append(f"{apk}: its manifest still names {PERMISSION}")
        with zipfile.ZipFile(apk) as zipped:
            for name in zipped.namelist():
                if re.fullmatch(r"classes\d*\.dex", name) and PERMISSION.encode() in zipped.read(name):
                    problems.append(f"{apk}: {name} still holds {PERMISSION}: something registers through ContextCompat")
    return problems


def self_test():
    failures = []
    with tempfile.TemporaryDirectory() as tmp:
        base = pathlib.Path(tmp) / "base"
        for relative in (HELPER, RECORD):
            (base / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / relative, base / relative)
        user = base / "android/network/src/main/java/org/example/User.kt"
        user.parent.mkdir(parents=True)
        user.write_text("val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF) }\n"
                        "fun r(c: Context) = SystemBroadcasts.register(c, x, IntentFilter(android.net.Proxy.PROXY_CHANGE_ACTION))\n")
        if check(base):
            failures.append(f"the copy as it is fails: {check(base)}")

        def planted(name, change):
            copy = pathlib.Path(tmp) / name.replace(" ", "-")
            shutil.copytree(base, copy)
            change(copy)
            if not check(copy):
                failures.append(f"unseen: {name}")
            else:
                print(f"ok: caught {name}")

        def append(path, text):
            return lambda r: (r / path).write_text((r / path).read_text() + text)

        def replace(path, old, new):
            def change(r):
                text = (r / path).read_text()
                if old not in text:
                    failures.append(f"the test's own plant failed: {old!r} is not in {path}")
                (r / path).write_text(text.replace(old, new))
            return change

        planted("an action that is not protected", append(user.relative_to(base), 'val g = IntentFilter().apply { addAction("org.example.NOT_PROTECTED") }\n'))
        planted("a protected action outside the list", append(user.relative_to(base), "val g = IntentFilter(Intent.ACTION_BOOT_COMPLETED)\n"))
        planted("a receiver registered outside SystemBroadcasts", append(user.relative_to(base), "fun s(c: Context) = ContextCompat.registerReceiver(c, x, f, 4)\n"))
        planted("a listed action that AOSP's record lacks", replace(
            RECORD, '<protected-broadcast android:name="android.intent.action.USER_PRESENT" />\n', ""))
        planted("a listed constant whose comment names another action", replace(
            HELPER, "Intent.ACTION_TIME_CHANGED, // android.intent.action.TIME_SET", "Intent.ACTION_TIME_CHANGED, // android.intent.action.TIME_CHANGED"))
    if failures:
        sys.exit("CHECK-RECEIVERS SELF-TEST FAILED:\n" + "\n".join(failures))
    print("check-receivers self-test: every planted mistake was caught")


def main():
    args = sys.argv[1:]
    if args[:1] == ["--self-test"]:
        self_test()
        return
    problems = check(ROOT)
    if args[:1] == ["--apk"]:
        problems += check_apks(args[1:])
    if problems:
        sys.exit("\n".join(problems))
    print("receivers: registered at run time only in SystemBroadcasts.kt, for protected system broadcasts only"
          + (f"; {len(args) - 1} release APKs define and use no permission of their own" if args[:1] == ["--apk"] else ""))


main()
