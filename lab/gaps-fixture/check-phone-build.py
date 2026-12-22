#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fails unless the fixture's build for a lab phone can do what ADR 0048's amendment of 2026-12-22 says and no more.

    lab/gaps-fixture/check-phone-build.py APK PERMISSIONS CODE      (what "aapt2 dump permissions APK" and "dexdump -d APK" printed)
    lab/gaps-fixture/check-phone-build.py --self-test

- The permissions it asks for are exactly the three of its manifest: contacts, storage, the microphone.
- Its code names nothing of SMS, the call log, the clipboard, notifications' content, the usage of apps, installs or
  hidden interfaces.
- It calls no method outside its own classes but those of a list, one by one (CALLS): a new one is a new power, and is read before it is
  let in.
- It asks a provider one question, in one place, and that place's words are all known (QUESTION): the two providers, the row's id
  alone, and for each provider the lab's own condition, the account and the file name. A question without its condition, or for another
  column, fails.
- It holds no other app's package as an asset.
"""
import io
import re
import sys
import zipfile

ALLOWED = {"android.permission.READ_CONTACTS", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.RECORD_AUDIO"}
# Looked for in the dex's bytes, case aside: a class, a provider's address or a permission is a string there.
NEVER = ("sms", "mms", "telephony", "call_log", "calllog", "callhistory", "clipboard", "clipdata", "notificationlistener", "notificationmanager",
         "usagestats", "usageevents", "packageinstaller", "installsource", "appopsmanager", "instrumentation", "accessibility", "mediaprojection",
         "class;.forname", "java/lang/reflect", "contactscontract$data", "contactscontract$contacts", "commondatakinds", "android/provider/settings",
         "java/lang/process", "/system/bin", "fileinputstream", "fileoutputstream", "openfile", "getlastknownlocation", "hardware/camera")
# Every method of Android's or Java's that it calls. Of the first classes any method: they hold text and numbers, and reach nothing.
PLAIN = ("java/lang/String", "java/lang/StringBuilder", "java/lang/Object", "java/lang/Math", "java/lang/Integer", "java/lang/Throwable", "java/util/Arrays")
CALLS = {
    "android/app/Activity": ("<init>", "onCreate"), "android/content/Context": ("getContentResolver",), "android/content/ContentResolver": ("query",),
    "android/content/Intent": ("getIntExtra", "getLongExtra", "getStringExtra"), "android/database/Cursor": ("close", "getCount"),
    "android/media/AudioRecord": ("getMinBufferSize", "<init>", "read", "release", "startRecording", "stop"), "android/util/Log": ("i",),
    "android/view/Window": ("addFlags",), "android/widget/Button": ("<init>", "setEnabled", "setOnClickListener", "setText"),
    "android/widget/LinearLayout": ("addView", "<init>", "setOrientation", "setPadding"), "android/widget/TextView": ("<init>", "setText"),
    "java/lang/Class": ("getSimpleName",), "java/lang/System": ("currentTimeMillis",), "java/lang/Thread": ("<init>", "start"),
    "java/net/InetAddress": ("getByAddress",), "java/net/InetSocketAddress": ("<init>",), "java/net/Socket": ("close", "connect", "<init>"),
}
QUERY = "Landroid/content/ContentResolver;.query:"
PROVIDERS = {"Landroid/provider/ContactsContract$RawContacts;.CONTENT_URI", "Landroid/provider/MediaStore$Images$Media;.EXTERNAL_CONTENT_URI"}
# The words of the method that asks: which must be there, and what it says of the answer.
QUESTION = {"account_type=? AND account_name=? AND deleted=0", "org.visadahyu.lab", "lab", "_display_name=?", "gaps-lab-m6b.png", "_id", "contacts"}
ANSWER = {"read kind=", " answer=read count=", "more", " t=", " answer=refused error="}


def code_problems(code):
    """What is wrong with the code by "dexdump -d": a method called that is not listed, and a question that is not the lab's own."""
    found = []
    methods = re.split(r"^[0-9a-f]+: +\|\[[0-9a-f]+\] ", code, flags=re.M)[1:]
    if not methods:
        return ["has code that was not read"]
    for owner, name in sorted(set(re.findall(r"\bL([^ ;]+);\.([^ :]+):\(", code))):
        if not owner.startswith("org/visadahyu/lab/gapsfixture/") and owner not in PLAIN and name not in CALLS.get(owner, ()):
            found.append(f"calls {owner.replace('/', '.')}.{name}, which is not on the list of what it may")
    asks = [m for m in methods if QUERY in m]
    if len(asks) != 1 or asks[0].count(QUERY) != 1:
        return found + [f"asks a provider in {sum(m.count(QUERY) for m in asks)} places, not one"]
    said = set(re.findall(r'const-string(?:/jumbo)? v\d+, "(.*)" // string@', asks[0]))
    for word in sorted(QUESTION - said):
        found.append(f"asks a provider without \"{word}\"")
    for word in sorted(said - QUESTION - ANSWER):
        found.append(f"asks a provider with a word that is not known, \"{word}\"")
    if set(re.findall(r"sget-object v\d+, (L\S+;\.[A-Z_]*URI):", code)) != PROVIDERS:
        found.append("asks other providers than those of contacts' accounts and of pictures")
    return found


def problems(apk, permissions, code):
    found = []
    asked = set(re.findall(r"name='([^']+)'", permissions))
    for extra in sorted(asked - ALLOWED):
        found.append(f"asks for {extra}")
    for missing in sorted(ALLOWED - asked):
        found.append(f"does not ask for {missing}, or its permissions were not read")
    archive = zipfile.ZipFile(io.BytesIO(apk))
    names = archive.namelist()
    dexes = [n for n in names if n.endswith(".dex")]
    if not dexes:
        found.append("holds no code")
    text = b"\n".join(archive.read(n) for n in dexes).lower()
    for word in NEVER:
        if word.encode() in text:
            found.append(f"has code that names {word}")
    found += code_problems(code)
    for n in names:
        if n.startswith("assets/") or n.endswith(".apk"):
            found.append(f"holds {n}")
    return found


def self_test():
    asked = "".join(f"uses-permission: name='{p}'\n" for p in sorted(ALLOWED))

    def method(name, *lines):
        return f"000a10:                                        |[000a10] org.visadahyu.lab.gapsfixture.{name}\n" + "".join(f"000a20: 0000 |0000: {line}\n" for line in lines)

    def words(*said):
        return [f'const-string v1, "{word}" // string@0001' for word in said]
    ask = "invoke-virtual/range {v0, v1, v2, v3, v4, v5}, Landroid/content/ContentResolver;.query:(Landroid/net/Uri;)Landroid/database/Cursor; // method@0005"
    uris = [f"sget-object v0, {p}:Landroid/net/Uri; // field@0001" for p in sorted(PROVIDERS)]
    log = 'invoke-static {v0, v1}, Landroid/util/Log;.i:(Ljava/lang/String;Ljava/lang/String;)I // method@0006'
    good = method("PhoneFixture.out:(Ljava/lang/String;)V", *words("GapsFixture", "fixture "), log) \
        + method("PhoneFixtureReads.read:(Landroid/content/Context;Ljava/lang/String;)V", *uris, *words(*sorted(QUESTION), *sorted(ANSWER)), ask)

    def apk(dex=b"Landroid/provider/ContactsContract$RawContacts; content", extra=None):
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w") as z:
            z.writestr("classes.dex", dex)
            if extra:
                z.writestr(extra, b"x")
        return out.getvalue()
    failures = []
    if problems(apk(), asked, good):
        failures.append(f"the fixture as it is failed: {problems(apk(), asked, good)}")
    for p in ("READ_SMS", "READ_CALL_LOG", "INTERNET", "PACKAGE_USAGE_STATS", "REQUEST_INSTALL_PACKAGES", "READ_MEDIA_IMAGES"):
        if not problems(apk(), asked + f"uses-permission: name='android.permission.{p}'\n", good):
            failures.append(f"passed with {p}")
    if not problems(apk(), "", good):
        failures.append("passed with permissions that were not read")
    for planted in (b"content://sms", b"Landroid/provider/Telephony$Sms;", b"content://call_log/calls", b"Landroid/provider/CallLog$Calls;", b"Landroid/content/ClipboardManager;",
                    b"Landroid/service/notification/NotificationListenerService;", b"Landroid/provider/ContactsContract$Contacts;", b"Landroid/app/usage/UsageStatsManager;"):
        if not problems(apk(planted), asked, good):
            failures.append(f"passed with {planted.decode()}")
    condition = words("account_type=? AND account_name=? AND deleted=0")[0]
    for what, code in {
        "code that was not read": "", "a question for every contact": good.replace(condition, "const/4 v3, #int 0 // #0"),
        "a question for every picture": good.replace(words("_display_name=?")[0], "const/4 v3, #int 0 // #0"),
        "another column": good.replace(ask, words("display_name")[0] + "\n" + ask),
        "a second question": good + method("PhoneFixtureReads.more:()V", ask), "no question": good.replace(ask, "nop"),
        "another provider": good + method("PhoneFixtureReads.more:()V", "sget-object v0, Landroid/provider/ContactsContract$Data;.CONTENT_URI:Landroid/net/Uri; // field@0002"),
        "a method that is not listed": good.replace("Landroid/util/Log;.i:", "Landroid/content/ContentResolver;.openInputStream:"),
        "a class that is not listed": good.replace("Landroid/util/Log;.i:", "Ljava/io/FileReader;.<init>:"),
    }.items():
        if not problems(apk(), asked, code):
            failures.append(f"passed with {what}")
    if not problems(apk(extra="assets/gaps-installee.apk"), asked, good):
        failures.append("passed with another app inside")
    for failure in failures:
        print(failure, file=sys.stderr)
    print("the phone's fixture: its check refuses every other permission, call, question and app" if not failures else "self-test failed")
    return 1 if failures else 0


def main(args):
    if args == ["--self-test"]:
        return self_test()
    if len(args) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    with open(args[0], "rb") as apk, open(args[1], encoding="utf-8") as permissions, open(args[2], encoding="utf-8", errors="replace") as code:
        found = problems(apk.read(), permissions.read(), code.read())
    for problem in found:
        print(f"the fixture for a lab phone {problem} (ADR 0048's amendment of 2026-12-22)", file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
