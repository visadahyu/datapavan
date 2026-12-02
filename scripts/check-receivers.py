#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks that receivers registered at run time take only protected system broadcasts (ADR 0049, decision 3).

    python3 -I scripts/check-receivers.py [--self-test] [--apk APK ...]

The editions define no permission of their own, so that a key rotation can take from a key that leaked every
capability but installed data, on each phone that installs the rotated release (the maintainer, 2026-11-30);
androidx.core's DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION is removed from both manifests. Below Android 13 a receiver
registered without it is open to any app, which is safe only for broadcasts that only the system can send. So, in the Kotlin and Java sources of android/ (tests aside):
- registerReceiver, and any method whose name begins so, is named only in SystemBroadcasts.kt, the one way to
  register: a call, a method reference (`ctx::registerReceiver`) and a name for reflection alike;
- every IntentFilter(...) and addAction(...) names an action of SystemBroadcasts.PROTECTED;
- every action of PROTECTED is, by its comment, the string its constant stands for, and that string is a
  protected-broadcast of AOSP's core manifest as scripts/testdata/aosp-protected-broadcasts.txt records it.
Only build outputs are passed over: a `build` folder directly under android/ or a module, not a source package of
that name. With --apk, each release APK must hold neither the permission (aapt2) nor the string androidx.core builds
it from in its code, which would mean that something, a library included, still registers through ContextCompat; and
the SDK's dexdump must find every call of a registerReceiver method in its dex, on Context or any other class, inside
SystemBroadcasts.register, as many as SystemBroadcasts.kt makes (android/app/proguard-rules.pro keeps that method from
being inlined or renamed), so that a library that registers directly is seen (the review's K-5). --self-test plants
each mistake in a copy, and a call outside the helper in a dex it builds with the SDK's d8, and fails if one goes
unseen. Part of scripts/check.sh.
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
# The one method that may call registerReceiver in a release dex, as dexdump names it.
HELPER_METHOD = "org.visadahyu.datapavan.safety.SystemBroadcasts.register"
# A call of any registerReceiver method in `dexdump -d`'s disassembly, and the header of the method it is in.
DEX_CALL = re.compile(r"\|[0-9a-f]{4}: invoke-[\w/-]+ \{[^}]*\}, L[^;]+;\.registerReceiver\w*:")
DEX_METHOD = re.compile(r"\|\[[0-9a-f]+\] (\S+?):\(")
# Build outputs, directly under android/ or a module; a source package named build is read.
OUTPUTS = re.compile(r"^android/(?:[^/]+/)?(?:build|build-advanced|\.gradle|\.gradle-advanced|\.kotlin)/")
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
        if OUTPUTS.search(relative) or re.search(r"/src/(test|androidTest)/", relative):
            continue
        text = path.read_text(encoding="utf-8")
        if relative != HELPER and re.search(r"\bregisterReceiver\w*", text):
            problems.append(f"{relative}: names registerReceiver (a call, a method reference or reflection); "
                            "use SystemBroadcasts.register")
        for match in re.finditer(r"\b(?:IntentFilter|addAction)\s*\(\s*([^),]+)", text):
            argument = short(match.group(1))
            if argument and argument not in protected and argument not in protected.values():
                line = text.count("\n", 0, match.start()) + 1
                problems.append(f"{relative}:{line}: {argument} is not a protected system broadcast of SystemBroadcasts.PROTECTED")
    return problems


def sdk_tool(name):
    """The newest build-tools' copy of name, from the SDK that ANDROID_HOME names, or ~/Android/sdk."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(pathlib.Path.home() / "Android/sdk")
    tools = sorted((pathlib.Path(sdk) / "build-tools").glob(f"*/{name}"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    if not tools:
        sys.exit(f"no {name} under {sdk}/build-tools")
    return str(tools[-1])


def dex_calls(apk):
    """The methods of apk's dex files that call a registerReceiver method, once for each call, as dexdump names them;
    a dex dexdump cannot read is a problem."""
    calls, problems = [], []
    with zipfile.ZipFile(apk) as zipped, tempfile.TemporaryDirectory() as tmp:
        for name in zipped.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            dex = pathlib.Path(tmp) / name
            dex.write_bytes(zipped.read(name))
            # A dex writes its strings in Modified UTF-8, which strict UTF-8 refuses: such bytes are kept, not decoded.
            with subprocess.Popen([sdk_tool("dexdump"), "-d", str(dex)], stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                  encoding="utf-8", errors="surrogateescape") as dump:
                method = None
                for line in dump.stdout:
                    header = DEX_METHOD.search(line)
                    if header:
                        method = header.group(1)
                    elif DEX_CALL.search(line):
                        calls.append(method)
                error = dump.stderr.read()
            if dump.returncode != 0:
                problems.append(f"{apk}: dexdump cannot read {name}: {error.strip()[:200]}")
    return calls, problems


def check_apks(apks, root=ROOT):
    problems = []
    # As many calls as the helper makes in its source, and all of them in it.
    expected = len(re.findall(r"\bregisterReceiver\s*\(", (root / HELPER).read_text()))
    for apk in apks:
        dump = subprocess.run([sdk_tool("aapt2"), "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
                              capture_output=True, text=True, check=True).stdout
        if PERMISSION in dump:
            problems.append(f"{apk}: its manifest still names {PERMISSION}")
        with zipfile.ZipFile(apk) as zipped:
            for name in zipped.namelist():
                if re.fullmatch(r"classes\d*\.dex", name) and PERMISSION.encode() in zipped.read(name):
                    problems.append(f"{apk}: {name} still holds {PERMISSION}: something registers through ContextCompat")
        calls, unreadable = dex_calls(apk)
        problems += unreadable
        outside = sorted({str(m) for m in calls if m != HELPER_METHOD})
        if outside:
            problems.append(f"{apk}: registerReceiver is called outside SystemBroadcasts.register, in {', '.join(outside)}")
        elif len(calls) != expected:
            problems.append(f"{apk}: its dex calls registerReceiver {len(calls)} times in SystemBroadcasts.register, "
                            f"not the {expected} its source makes")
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
        # The review's K-5: a method reference, reflection, a variant's name, and sources in a package named build.
        planted("a method reference to registerReceiver", append(user.relative_to(base), "val h = c::registerReceiver\n"))
        planted("registerReceiver named for reflection", append(
            user.relative_to(base), 'val m = Context::class.java.getMethod("registerReceiver", BroadcastReceiver::class.java)\n'))
        planted("registerReceiverForAllUsers", append(user.relative_to(base), "fun t(c: Context) = c.registerReceiverForAllUsers(x, f, null, null)\n"))

        def in_build_package(r):
            source = r / "android/network/src/main/java/org/example/build/Gauge.kt"
            source.parent.mkdir(parents=True)
            source.write_text("fun s(c: Context) = c.registerReceiver(x, IntentFilter(\"org.example.NOT_PROTECTED\"))\n")
        planted("a registration in a source package named build", in_build_package)
        outputs = base / "android/network/build/generated/Out.kt"
        outputs.parent.mkdir(parents=True)
        outputs.write_text("fun s(c: Context) = c.registerReceiver(x, f)\n")
        if check(base):
            failures.append(f"a build output was read as a source: {check(base)}")
        else:
            print("ok: a build output under a module's build folder is passed over")
        outputs.unlink()
        failures += dex_self_test(pathlib.Path(tmp))
    if failures:
        sys.exit("CHECK-RECEIVERS SELF-TEST FAILED:\n" + "\n".join(failures))
    print("check-receivers self-test: every planted mistake was caught")


def dex_self_test(tmp):
    """Builds a dex with javac and the SDK's d8 holding SystemBroadcasts.register's two calls and, in a second copy, a
    library's call on a Context and a service's call on itself; dex_calls must find the first sound and the second
    not. Returns the failures."""
    sdk = pathlib.Path(sdk_tool("d8")).parent.parent.parent
    platforms = sorted((sdk / "platforms").glob("android-*/android.jar"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    if not platforms or not shutil.which("javac"):
        return ["the dex self-test needs javac and an SDK platform's android.jar"]
    helper = ("package org.visadahyu.datapavan.safety;\nimport android.content.*;\npublic final class SystemBroadcasts {\n"
              "    public void register(Context c, BroadcastReceiver r, IntentFilter f, boolean e) {\n"
              "        if (e) c.registerReceiver(r, f, 2); else c.registerReceiver(r, f);\n    }\n}\n")
    library = ("package org.example;\nimport android.content.*;\npublic abstract class Lib extends android.app.Service {\n"
               "    void a(Context c, BroadcastReceiver r) { c.registerReceiver(r, new IntentFilter(\"x\")); }\n"
               "    void b(BroadcastReceiver r) { registerReceiver(r, new IntentFilter(\"y\")); }\n}\n")
    failures = []
    for name, sources, sound in (("the helper alone", [helper], True), ("a library that registers itself", [helper, library], False)):
        work = tmp / f"dex-{name.replace(' ', '-')}"
        classes = work / "classes"
        classes.mkdir(parents=True)
        files = []
        for source in sources:
            package = re.search(r"^package ([\w.]+);", source, re.M).group(1)
            class_name = re.search(r"class (\w+)", source).group(1)
            path = work / "src" / package.replace(".", "/") / f"{class_name}.java"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(source)
            files.append(str(path))
        subprocess.run(["javac", "-d", str(classes), "-cp", str(platforms[-1]), "--release", "11", *files],
                       check=True, capture_output=True)
        subprocess.run([sdk_tool("d8"), "--output", str(work), "--lib", str(platforms[-1]),
                        *[str(c) for c in classes.rglob("*.class")]], check=True, capture_output=True)
        with zipfile.ZipFile(work / "test.apk", "w") as apk:
            apk.write(work / "classes.dex", "classes.dex")
        calls, problems = dex_calls(work / "test.apk")
        outside = sorted({m for m in calls if m != HELPER_METHOD})
        expected = [] if sound else ["org.example.Lib.a", "org.example.Lib.b"]
        if problems or outside != expected or calls.count(HELPER_METHOD) != 2:
            failures.append(f"dex: {name}: dexdump's calls read as {calls} {problems}")
        else:
            print(f"ok: dex: {name}: {len(calls)} calls, in {sorted(set(calls))}")
    return failures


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
