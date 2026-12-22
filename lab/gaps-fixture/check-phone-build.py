#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fails unless the fixture's build for a lab phone can do what ADR 0048's amendment of 2026-12-22 says and no more.

    lab/gaps-fixture/check-phone-build.py APK PERMISSIONS      (PERMISSIONS: what "aapt2 dump permissions APK" printed)
    lab/gaps-fixture/check-phone-build.py --self-test

- The permissions it asks for are exactly the three of its manifest: contacts, storage, the microphone.
- Its code names nothing of SMS, the call log, the clipboard, notifications' content, the usage of apps, installs or
  hidden interfaces, and the providers of contacts and pictures only beside the lab's own account and file name.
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
NEEDED = ("org.visadahyu.lab", "gaps-lab-m6b.png")


def problems(apk, permissions):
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
    code = b"\n".join(archive.read(n) for n in dexes).lower()
    for word in NEVER:
        if word.encode() in code:
            found.append(f"its code names {word}")
    for word in NEEDED:
        if word.encode() not in code:
            found.append(f"its code does not name the lab's own {word}")
    for n in names:
        if n.startswith("assets/") or n.endswith(".apk"):
            found.append(f"holds {n}")
    return found


def self_test():
    asked = "".join(f"uses-permission: name='{p}'\n" for p in sorted(ALLOWED))
    good = b"Landroid/provider/ContactsContract$RawContacts; org.visadahyu.lab gaps-lab-m6b.png content"

    def apk(code, extra=None):
        out = io.BytesIO()
        with zipfile.ZipFile(out, "w") as z:
            z.writestr("classes.dex", code)
            if extra:
                z.writestr(extra, b"x")
        return out.getvalue()
    failures = []
    if problems(apk(good), asked):
        failures.append(f"the fixture as it is failed: {problems(apk(good), asked)}")
    for p in ("READ_SMS", "READ_CALL_LOG", "INTERNET", "PACKAGE_USAGE_STATS", "REQUEST_INSTALL_PACKAGES", "READ_MEDIA_IMAGES"):
        if not problems(apk(good), asked + f"uses-permission: name='android.permission.{p}'\n"):
            failures.append(f"passed with {p}")
    if not problems(apk(good), ""):
        failures.append("passed with permissions that were not read")
    for planted in (b"content://sms", b"Landroid/provider/Telephony$Sms;", b"content://call_log/calls", b"Landroid/provider/CallLog$Calls;", b"Landroid/content/ClipboardManager;",
                    b"Landroid/service/notification/NotificationListenerService;", b"Landroid/provider/ContactsContract$Contacts;", b"Landroid/app/usage/UsageStatsManager;"):
        if not problems(apk(good + planted), asked):
            failures.append(f"passed with {planted.decode()}")
    if not problems(apk(good.replace(b"gaps-lab-m6b.png", b"")), asked):
        failures.append("passed without the picture's own name")
    if not problems(apk(good, "assets/gaps-installee.apk"), asked):
        failures.append("passed with another app inside")
    for failure in failures:
        print(failure, file=sys.stderr)
    print("the phone's fixture: its check refuses every other permission, provider and app" if not failures else "self-test failed")
    return 1 if failures else 0


def main(args):
    if args == ["--self-test"]:
        return self_test()
    if len(args) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    with open(args[0], "rb") as apk, open(args[1], encoding="utf-8") as permissions:
        found = problems(apk.read(), permissions.read())
    for problem in found:
        print(f"the fixture for a lab phone {problem} (ADR 0048's amendment of 2026-12-22)", file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
