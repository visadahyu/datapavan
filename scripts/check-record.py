#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks that Android's record of each app's last use is read in one place, and narrowly (ADR 0060, decisions 4 and 7).

    python3 -I scripts/check-record.py [--self-test] [--apk APK ...] [--absent APK_OR_BUNDLE ...]

In the Kotlin and Java sources of android/ (tests, comments and build outputs aside):
- the permission GET_APP_OPS_STATS and the two calls that it opens, getPackagesForOps and getOpsForPackage, stand in
  AndroidRecord.kt alone, each call once; so does every reflection on AppOpsManager;
- no other method of AppOpsManager is called than those the audit needs (CALLED), and those by which Android 10 tells that one of
  four accesses changed (WATCHES; ADR 0059, amended on 2026-12-27): each once, in AccessWatch.kt alone, and of those four alone;
- the operations are the three of UseRecord.kt, each named there alone: the microphone's, the cameras' and the
  clipboard's; the calls' and the wake word's nowhere;
- the clipboard's operation is asked for in android/app alone, never in the network part;
- nothing reads the clipboard but the one method that hands a text field what the user pastes (ProtectedContent.kt).
BH3's spike, which only debug builds carry, is passed over by its files' names (SPIKE), which must lie in src/debug.

With --apk, the dex of each release APK names each of the two calls once, whoever's code it is in, the sources having
it once, and calls no other method of AppOpsManager than CALLED and WATCHES: so a library that reads the record is seen too.
With --absent, an APK or a bundle that must not have it, Basic's for Google Play, names the permission in no manifest
and neither call in any dex. The permission's name alone may stand in its code: it asks Android whether Datapavan
Advanced holds it.

--self-test plants each mistake in a copy, and calls in a dex built with the SDK's d8, and fails if one goes unseen.
Part of scripts/check.sh.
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
SHARED = "android/shared/src/main/java/org/visadahyu/datapavan/"
READER = SHARED + "record/AndroidRecord.kt"
ENTRIES = SHARED + "record/UseRecord.kt"
PASTE = SHARED + "safety/ProtectedContent.kt"
SPIKE = {
    "android/network/src/debug/java/org/visadahyu/datapavan/network/OpsSpike.kt",
    "android/network/src/debug/java/org/visadahyu/datapavan/network/sensorspike/OpsRecord.kt",
}
PERMISSION = "android.permission.GET_APP_OPS_STATS"
CALLS = ("getPackagesForOps", "getOpsForPackage")
CALLED = {"unsafeCheckOpNoThrow"}
WATCHER = SHARED + "audit/AccessWatch.kt"
WATCHES = ("startWatchingMode", "stopWatchingMode")
WATCHED = {"system_alert_window", "get_usage_stats", "request_install_packages", "activate_vpn"}
OPERATIONS = ("android:record_audio", "android:camera", "android:read_clipboard")
# Never named: the calls' operations are a record of phone calls, and the wake word's is the assistant's.
NEVER = re.compile(r"phone_call_microphone|phone_call_camera|record_audio_hotword|receive_ambient_trigger_audio|"
                   r"OPSTR_PHONE_CALL_\w+|OPSTR_RECORD_AUDIO\w*|OPSTR_CAMERA|OPSTR_READ_CLIPBOARD")
CLIPBOARD = re.compile(r"\bRecordedOp\.CLIPBOARD\b|\bRecordedOp\.(entries|values)\b|\bimport [\w.]+\.RecordedOp\.(CLIPBOARD|\*)|\bRecordedOp::class")
CLIP_READ = re.compile(r"\b(?:get|has)?[pP]rimaryClip(?:Description)?\b|\bhasClipboardText\b|\b(?:add|remove)PrimaryClipChangedListener\b")
OUTPUTS = re.compile(r"^android/(?:[^/]+/)?(?:build|build-advanced|\.gradle|\.gradle-advanced|\.kotlin)/")
DEX_CALL = re.compile(r"\|[0-9a-f]{4}: invoke-[\w/-]+ \{[^}]*\}, Landroid/app/AppOpsManager;\.([\w<>$]+):")
DEX_NAME = re.compile(r"\|[0-9a-f]{4}: const-string(?:/jumbo)? v\d+, \"(" + "|".join(CALLS) + r")\" ")


def code(text):
    """text without its comments; a // within a string literal, as in an address, is no comment."""
    text = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)
    return "\n".join(re.sub(r'^((?:[^"/]|"(?:\\.|[^"\\])*"|/(?!/))*)//.*$', r"\1", line) for line in text.split("\n"))


def check(root):
    problems = []
    found = {name: [] for name in CALLS + OPERATIONS + (PERMISSION,)}
    pastes, watches, watched = [], [], []
    for name in SPIKE:
        if "/src/debug/" not in name:
            problems.append(f"{name}: a spike is passed over in src/debug alone")
    for path in sorted((root / "android").rglob("*")):
        if path.suffix not in (".kt", ".java") or not path.is_file():
            continue
        relative = path.relative_to(root).as_posix()
        if OUTPUTS.search(relative) or re.search(r"/src/(test|testDebug|testRelease|androidTest)/", relative) or relative in SPIKE:
            continue
        text = code(path.read_text(encoding="utf-8"))

        def told(match, why):
            problems.append(f"{relative}:{text.count(chr(10), 0, match.start()) + 1}: {why}")

        for name in found:
            found[name] += [relative] * len(re.findall(re.escape(name.removeprefix("android.permission.")) + r"\b", text))
        for match in NEVER.finditer(text):
            told(match, f"names {match.group(0)}, which Datapavan does not ask for, or names one of the three outside UseRecord.kt")
        if relative.startswith("android/network/"):
            for match in CLIPBOARD.finditer(text):
                told(match, "the network part asks for the clipboard's operation, or for every one")
        for match in CLIP_READ.finditer(text):
            if relative == PASTE:
                pastes.append(match.group(0))
            else:
                told(match, f"reads the clipboard ({match.group(0)})")
        if relative == WATCHER:
            watched = re.findall(r'"android:(\w+)"', text)
        if "AppOpsManager" in text and relative != READER:
            for match in re.finditer(r"AppOpsManager(?:::class\.java|\.class)\s*\.\s*(\w+)|\bgetMethod\w*\(|\bgetDeclaredMethod\w*\(", text):
                told(match, "reflection on AppOpsManager outside AndroidRecord.kt")
            for match in re.finditer(r"\.(\w*(?:Op|Ops|OpNoThrow|OpsForUid|Noted|Active|Mode))\(", text):
                if relative == WATCHER and match.group(1) in WATCHES:
                    watches.append(match.group(1))
                elif match.group(1) not in CALLED:
                    told(match, f"calls {match.group(1)}, a method of AppOpsManager that this check does not know")
    for name in CALLS + (PERMISSION,):
        if found[name] != [READER]:
            problems.append(f"{name} stands in {found[name] or 'no source'}, not once in {READER}")
    for name in OPERATIONS:
        if found[name] != [ENTRIES]:
            problems.append(f"{name} stands in {found[name] or 'no source'}, not once in {ENTRIES}")
    if sorted(watches) != sorted(WATCHES):
        problems.append(f"{WATCHER}: watches by {watches}, not once by each of {WATCHES}")
    if sorted(watched) != sorted(WATCHED):
        problems.append(f"{WATCHER}: watches {watched}, not the four accesses of ADR 0059 alone")
    if pastes != ["primaryClip"]:
        problems.append(f"{PASTE}: reads the clipboard by {pastes}, not once for a paste")
    return problems


def sdk_tool(name):
    """The newest build-tools' copy of name, from the SDK that ANDROID_HOME names, or ~/Android/sdk."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or str(pathlib.Path.home() / "Android/sdk")
    tools = sorted((pathlib.Path(sdk) / "build-tools").glob(f"*/{name}"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    if not tools:
        sys.exit(f"no {name} under {sdk}/build-tools")
    return str(tools[-1])


def dex(archive):
    """The names of the two calls that archive's dex files hold, once for each time, the methods of AppOpsManager that they
    call, and what could not be read."""
    names, called, problems, read = [], set(), [], 0
    with zipfile.ZipFile(archive) as zipped, tempfile.TemporaryDirectory() as tmp:
        for entry in zipped.namelist():
            if not re.fullmatch(r"(?:\w+/dex/)?classes\d*\.dex", entry):
                continue
            read += 1
            path = pathlib.Path(tmp) / f"{read}.dex"
            path.write_bytes(zipped.read(entry))
            with subprocess.Popen([sdk_tool("dexdump"), "-d", str(path)], stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                  encoding="utf-8", errors="surrogateescape") as dump:
                for line in dump.stdout:
                    if match := DEX_CALL.search(line):
                        called.add(match.group(1))
                    elif match := DEX_NAME.search(line):
                        names.append(match.group(1))
                error = dump.stderr.read()
            if dump.returncode != 0:
                problems.append(f"{archive}: dexdump cannot read {entry}: {error.strip()[:200]}")
    if not read:
        problems.append(f"{archive}: holds no dex file")
    return names, called, problems


def check_apks(apks):
    problems = []
    for apk in apks:
        names, called, unread = dex(apk)
        problems += unread
        if sorted(names) != sorted(CALLS):
            problems.append(f"{apk}: its code names {sorted(names)}, not each of {sorted(CALLS)} once")
        if called - CALLED - set(WATCHES):
            problems.append(f"{apk}: its code calls {sorted(called - CALLED - set(WATCHES))} of AppOpsManager")
    return problems


def check_absent(archives):
    problems = []
    for archive in archives:
        names, called, unread = dex(archive)
        problems += unread
        if names:
            problems.append(f"{archive}: its code names {sorted(set(names))}, which Basic for Google Play must not hold")
        if called - CALLED - set(WATCHES):
            problems.append(f"{archive}: its code calls {sorted(called - CALLED - set(WATCHES))} of AppOpsManager")
        with zipfile.ZipFile(archive) as zipped:
            manifests = [n for n in zipped.namelist() if re.fullmatch(r"(?:\w+/manifest/)?AndroidManifest\.xml", n)]
            if not manifests:
                problems.append(f"{archive}: holds no manifest")
            for name in manifests:
                # An APK's compiled manifest has its strings in UTF-16 or UTF-8, a bundle's in UTF-8.
                raw = zipped.read(name)
                if any(PERMISSION.encode(form) in raw for form in ("utf-8", "utf-16-le")):
                    problems.append(f"{archive}: {name} asks for {PERMISSION}")
    return problems


def self_test():
    failures = []
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        base = tmp / "base"
        for relative in (READER, ENTRIES, PASTE, WATCHER, *SPIKE):
            (base / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / relative, base / relative)
        network = "android/network/src/main/java/org/example/User.kt"
        app = "android/app/src/main/java/org/example/Page.kt"
        for relative, text in ((network, "val a = record.all(RecordedOp.MICROPHONE) // never RecordedOp.CLIPBOARD\n"),
                               (app, "/* GET_APP_OPS_STATS is AndroidRecord's */\nval u = \"https://example.org/getOps\"\n"
                                     "val b = record.of(app, uid, RecordedOp.CLIPBOARD)\n"
                                     "fun c(o: AppOpsManager) = o.unsafeCheckOpNoThrow(op, uid, name)\n")):
            (base / relative).parent.mkdir(parents=True, exist_ok=True)
            (base / relative).write_text(text)
        if check(base):
            failures.append(f"the copy as it is fails: {check(base)}")

        def planted(name, relative, text):
            copy = tmp / re.sub(r"\W+", "-", name)
            shutil.copytree(base, copy)
            path = copy / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text((path.read_text() if path.exists() else "") + text)
            if check(copy):
                print(f"ok: caught {name}")
            else:
                failures.append(f"unseen: {name}")

        planted("a call outside AndroidRecord", app, 'val m = c.getMethod("getPackagesForOps", IntArray::class.java)\n')
        planted("the call for one app outside it", app, "fun d(o: AppOpsManager) = o.getOpsForPackage(1, a, b)\n")
        planted("a second call within it", READER, 'private val again = "getPackagesForOps"\n')
        planted("the permission outside it", network, 'val p = "android.permission.GET_APP_OPS_STATS"\n')
        planted("the clipboard's operation in the network part", network, "val e = record.all(RecordedOp.CLIPBOARD)\n")
        planted("every operation in the network part", network, "val e = RecordedOp.entries.map(record::all)\n")
        planted("the clipboard's operation by its name", network, 'val f = "android:read_clipboard"\n')
        planted("a read of the clipboard", app, "fun g(c: ClipboardManager) = c.primaryClip\n")
        planted("a look whether there is a clip", app, "fun g(c: ClipboardManager) = c.hasPrimaryClip()\n")
        planted("a second read of it in the paste's file", PASTE, "private fun g(c: ClipboardManager) = c.primaryClip\n")
        planted("the calls' operation", ENTRIES, 'private const val CALLS = "android:phone_call_microphone"\n')
        planted("the wake word's operation", app, 'val h = "android:record_audio_hotword"\n')
        planted("another app's use reported", app, "fun i(o: AppOpsManager) = o.noteProxyOp(a, b)\n")
        planted("a watcher of other apps", app, "fun i(o: AppOpsManager) = o.startWatchingActive(a, b, c)\n")
        planted("a watch outside AccessWatch", app, "fun i(o: AppOpsManager) = o.startWatchingMode(a, b, c)\n")
        planted("a second watch within it", WATCHER, "private fun i(o: AppOpsManager) = o.startWatchingMode(a, b, c)\n")
        planted("another operation watched", WATCHER, 'private const val MORE = "android:fine_location"\n')
        planted("reflection on AppOpsManager", app, 'val j = AppOpsManager::class.java.getDeclaredMethod("x")\n')
        planted("the spike's words in a build that ships", "android/network/src/main/java/org/example/OpsSpike.kt",
                'val k = "getPackagesForOps"\n')
        failures += archives_self_test(tmp)
    if failures:
        sys.exit("CHECK-RECORD SELF-TEST FAILED:\n" + "\n".join(failures))
    print("check-record self-test: every planted mistake was caught")


def archives_self_test(tmp):
    """Archives with a dex of javac's and d8's, sound and with each mistake. Returns the failures."""
    sdk = pathlib.Path(sdk_tool("d8")).parent.parent.parent
    platforms = sorted((sdk / "platforms").glob("android-*/android.jar"), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)])
    if not platforms or not shutil.which("javac"):
        return ["the dex self-test needs javac and an SDK platform's android.jar"]
    failures = []
    reader = 'Object all(Class<?> c) throws Exception { return new Object[] { c.getMethod("getPackagesForOps"), c.getMethod("getOpsForPackage") }; }'
    audit = 'int mode(android.app.AppOpsManager o) { return o.unsafeCheckOpNoThrow("a", 1, "b"); }'
    asks = f'String asks() {{ return "{PERMISSION}"; }}'

    def archive(name, body, asked, bundle=False):
        work = tmp / f"dex-{name}"
        (work / "classes").mkdir(parents=True)
        source = work / "Code.java"
        source.write_text(f"final class Code {{ {body} }}\n")
        subprocess.run(["javac", "-d", str(work / "classes"), "-cp", str(platforms[-1]), "--release", "11", str(source)], check=True, capture_output=True)
        subprocess.run([sdk_tool("d8"), "--output", str(work), "--lib", str(platforms[-1]), str(work / "classes/Code.class")], check=True, capture_output=True)
        made = work / ("app.aab" if bundle else "app.apk")
        with zipfile.ZipFile(made, "w") as zipped:
            zipped.write(work / "classes.dex", "base/dex/classes.dex" if bundle else "classes.dex")
            words = f"\x02manifest\x02{PERMISSION if asked else 'android.permission.ACCESS_NETWORK_STATE'}\x02"
            zipped.writestr("base/manifest/AndroidManifest.xml" if bundle else "AndroidManifest.xml", words.encode("utf-8" if bundle else "utf-16-le"))
        return str(made)

    for name, run, made, sound in (
        ("an edition that has it", check_apks, archive("has", reader + audit + asks, True), True),
        ("an edition that lost it", check_apks, archive("lost", audit, True), False),
        ("a library that names the call too", check_apks, archive("twice", reader + 'String l() { return "getPackagesForOps"; }', True), False),
        ("another method of AppOpsManager", check_apks, archive("notes", reader + 'int l(android.app.AppOpsManager o) { return o.noteOp("a", 1, "b"); }', True), False),
        ("Play's, without it, which asks who holds it", check_absent, archive("play", audit + asks, False), True),
        ("Play's bundle, without it", check_absent, archive("play-bundle", audit, False, bundle=True), True),
        ("Play's with the call", check_absent, archive("play-call", reader, False), False),
        ("Play's bundle with the call", check_absent, archive("play-bundle-call", reader, False, bundle=True), False),
        ("Play's with the permission declared", check_absent, archive("play-asks", audit, True), False),
        ("Play's bundle with the permission declared", check_absent, archive("play-bundle-asks", audit, True, bundle=True), False),
    ):
        problems = run([made])
        if bool(problems) == sound:
            failures.append(f"{name}: {problems or 'unseen'}")
        else:
            print(f"ok: {name}: {'passes' if sound else 'caught'}")
    return failures


def main():
    args = sys.argv[1:]
    if args[:1] == ["--self-test"]:
        self_test()
        return
    problems, said = check(ROOT), "the record of use is read in AndroidRecord.kt alone"
    if args[:1] == ["--apk"] and args[1:]:
        problems += check_apks(args[1:])
        said += f", and once in each of {len(args) - 1} release APKs"
    elif args[:1] == ["--absent"] and args[1:]:
        problems += check_absent(args[1:])
        said += f", and nowhere in {', '.join(args[1:])}"
    elif args:
        sys.exit(__doc__)
    if problems:
        sys.exit("\n".join(problems))
    print("record: " + said)


main()
