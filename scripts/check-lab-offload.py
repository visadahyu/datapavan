#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fails if a lab app references a keepalive offload or a QUIC close-payload method (ADR 0048's lockdown amendment).

    scripts/check-lab-offload.py APK [APK ...]
    scripts/check-lab-offload.py --self-test

M4 (G9) cites the offloads reported in 2026 and never reproduces them: no lab app may call one. For every APK named,
each classes*.dex inside it is read by the dex format's own tables, and every method reference (method_ids: the
class, the name) is matched by its exact class and name against the methods below. A method's references stay in the
dex of any code that calls it directly. The probe reaches a few system APIs by reflection, which leaves only the
method's name as a string: so a dex string equal to one of these names fails too, as a second guard beside the
references, never in their place. A dex that cannot be read fails, and so does an APK with no dex.

The methods, read in Android's references and in AOSP's Connectivity module on 2026-12-15:
- android.net.ConnectivityManager.createSocketKeepalive: the public overload starts keepalives on an IPsec NAT-T
  socket (an IpSecManager.UdpEncapsulationSocket), added in API 29; a system overload takes a TCP socket.
  https://developer.android.com/reference/android/net/ConnectivityManager#createSocketKeepalive(android.net.Network,%20android.net.IpSecManager.UdpEncapsulationSocket,%20java.net.InetAddress,%20java.net.InetAddress,%20java.util.concurrent.Executor,%20android.net.SocketKeepalive.Callback)
- android.net.ConnectivityManager.createNattKeepalive (system API) and startNattKeepalive (hidden, the older
  PacketKeepalive form): NAT-T keepalives by file descriptor or address.
  https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/framework/src/android/net/ConnectivityManager.java
- android.net.IpSecManager.openUdpEncapsulationSocket (both overloads): the UDP encapsulation socket that NAT-T
  keepalives run on. https://developer.android.com/reference/android/net/IpSecManager#openUdpEncapsulationSocket()
- android.net.ConnectivityManager.registerQuicConnectionClosePayload and unregisterQuicConnectionClosePayload
  (hidden): the QUIC connection close payload that the system sends for an app that loses network access.
  https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/framework/src/android/net/ConnectivityManager.java
- the binder methods startNattKeepaliveWithFd and startTcpKeepalive (IConnectivityManager.aidl at AOSP main), which only
  reflection could reach: matched among the dex's strings alone.
"""
import struct
import sys
import zipfile

# Names reachable by reflection on the binder interface (IConnectivityManager.aidl at AOSP main, read 2026-12-15:
# startNattKeepaliveWithFd, startTcpKeepalive), never referenced as a method of the SDK: matched among the dex's strings
# only (M4's review, minor 10).
STRING_ONLY = {"startNattKeepaliveWithFd", "startTcpKeepalive"}
OFFLOAD = {
    ("Landroid/net/ConnectivityManager;", "createSocketKeepalive"),
    ("Landroid/net/ConnectivityManager;", "createNattKeepalive"),
    ("Landroid/net/ConnectivityManager;", "startNattKeepalive"),
    ("Landroid/net/IpSecManager;", "openUdpEncapsulationSocket"),
    ("Landroid/net/ConnectivityManager;", "registerQuicConnectionClosePayload"),
    ("Landroid/net/ConnectivityManager;", "unregisterQuicConnectionClosePayload"),
}


def uleb128(data, at):
    value = shift = 0
    while True:
        byte = data[at]
        at += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, at
        shift += 7


def methods(dex):
    """Every method reference of a dex as (class descriptor, name), from its string, type and method tables, and the
    set of all its strings."""
    if dex[:4] != b"dex\n" or len(dex) < 0x70:
        raise ValueError("not a dex")
    strings_n, strings_off, types_n, types_off = struct.unpack_from("<4I", dex, 0x38)
    methods_n, methods_off = struct.unpack_from("<2I", dex, 0x58)

    def string(i):
        at = struct.unpack_from("<I", dex, strings_off + 4 * i)[0]
        _, at = uleb128(dex, at)
        return dex[at:dex.index(b"\0", at)].decode("utf-8", "replace")

    def type_name(i):
        return string(struct.unpack_from("<I", dex, types_off + 4 * i)[0])

    if strings_off + 4 * strings_n > len(dex) or types_off + 4 * types_n > len(dex) or methods_off + 8 * methods_n > len(dex):
        raise ValueError("tables past the dex's end")
    out = []
    for i in range(methods_n):
        class_idx, _proto, name_idx = struct.unpack_from("<HHI", dex, methods_off + 8 * i)
        out.append((type_name(class_idx), string(name_idx)))
    return out, {string(i) for i in range(strings_n)}


def check(apk):
    problems = []
    try:
        with zipfile.ZipFile(apk) as z:
            dexes = [n for n in z.namelist() if n.startswith("classes") and n.endswith(".dex")]
            if not dexes:
                return [f"{apk}: no dex"]
            for name in dexes:
                try:
                    found, strings = methods(z.read(name))
                except (ValueError, struct.error, IndexError) as e:
                    problems.append(f"{apk}!{name}: unreadable dex ({e})")
                    continue
                for ref in sorted(set(found) & OFFLOAD):
                    problems.append(f"{apk}!{name}: references {ref[0][1:-1].replace('/', '.')}.{ref[1]}, an offload API (ADR 0048's lockdown)")
                referenced = {n for _, n in found}
                for word in sorted((strings & ({n for _, n in OFFLOAD} | STRING_ONLY)) - referenced):
                    problems.append(f"{apk}!{name}: holds the string {word}, an offload method's name (reflection)")
                for word in sorted(referenced & {n for _, n in OFFLOAD}):
                    if not any((c, word) in OFFLOAD for c, n in found if n == word):
                        problems.append(f"{apk}!{name}: a method of another class is named {word}, an offload method's name")
    except (OSError, zipfile.BadZipFile) as e:
        problems.append(f"{apk}: unreadable ({e})")
    return problems


def tiny_dex(refs, extra=()):
    """A dex holding only string, type and method tables for the references given (and the extra strings): enough
    for methods()."""
    names = sorted({c for c, _ in refs} | {n for _, n in refs} | {"V"} | set(extra))
    types = sorted({c for c, _ in refs} | {"V"})
    header = 0x70
    strings_off = header
    types_off = strings_off + 4 * len(names)
    protos_off = types_off + 4 * len(types)
    methods_off = protos_off + 12
    data_off = methods_off + 8 * len(refs)
    data = bytearray()
    string_offs = []
    for s in names:
        string_offs.append(data_off + len(data))
        raw = s.encode()
        data += bytes([len(raw)]) + raw + b"\0"
    dex = bytearray(header)
    dex[:8] = b"dex\n035\0"
    struct.pack_into("<4I", dex, 0x38, len(names), strings_off, len(types), types_off)
    struct.pack_into("<2I", dex, 0x48, 1, protos_off)
    struct.pack_into("<2I", dex, 0x58, len(refs), methods_off)
    for off in string_offs:
        dex += struct.pack("<I", off)
    for t in types:
        dex += struct.pack("<I", names.index(t))
    dex += struct.pack("<3I", names.index("V"), types.index("V"), 0)
    for c, n in refs:
        dex += struct.pack("<HHI", types.index(c), 0, names.index(n))
    return bytes(dex + data)


def self_test():
    import tempfile
    failures = []
    with tempfile.TemporaryDirectory() as tmp:
        def apk(name, refs, extra=()):
            path = f"{tmp}/{name}.apk"
            with zipfile.ZipFile(path, "w") as z:
                if refs is not None:
                    z.writestr("classes.dex", tiny_dex(refs, extra))
            return path
        clean = apk("clean", [("Landroid/net/VpnService;", "protect"), ("Landroid/net/ConnectivityManager;", "getConnectionOwnerUid")])
        if check(clean):
            failures.append(f"a clean dex failed: {check(clean)}")
        for ref in sorted(OFFLOAD):
            bad = apk("bad", [("Landroid/net/VpnService;", "protect"), ref])
            if len(check(bad)) != 1:
                failures.append(f"{ref} was not found")
        # A longer name on the offloads' class is not one of them; a string naming one (reflection) is caught, and so is
        # a method of another class that takes an offload's name.
        other = apk("other", [("Landroid/net/ConnectivityManager;", "createSocketKeepaliveX")], ["registerQuicConnectionClosePayloadX"])
        if check(other):
            failures.append(f"a longer name was taken for an offload: {check(other)}")
        if len(check(apk("reflect", [("Ljava/lang/Class;", "getMethod")], ["registerQuicConnectionClosePayload"]))) != 1:
            failures.append("an offload's name held as a string (reflection) was not found")
        for word in ("startNattKeepaliveWithFd", "startTcpKeepalive"):
            if len(check(apk("binder", [("Ljava/lang/Class;", "getMethod")], [word]))) != 1:
                failures.append(f"the binder name {word} held as a string was not found")
        if len(check(apk("named", [("Lorg/visadahyu/lab/X;", "openUdpEncapsulationSocket")]))) != 1:
            failures.append("another class's method with an offload's name was not found")
        if not check(apk("empty", None)):
            failures.append("an APK with no dex passed")
        with zipfile.ZipFile(f"{tmp}/broken.apk", "w") as z:
            z.writestr("classes.dex", b"dex\n035\0" + b"\xff" * 0x80)
        if not check(f"{tmp}/broken.apk"):
            failures.append("an unreadable dex passed")
    for f in failures:
        print(f"lab offload self-test: {f}", file=sys.stderr)
    if failures:
        sys.exit(1)
    print(f"lab offload self-test: {len(OFFLOAD)} offload methods found by reference, the reflection and other-class guards, clean, empty and broken cases right")


def main(args):
    if args == ["--self-test"]:
        self_test()
        return
    if not args:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    problems = []
    for apk in args:
        problems += check(apk)
    for p in problems:
        print(p, file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"lab offload: {len(args)} lab APKs, none references a keepalive offload or a QUIC close-payload method")


if __name__ == "__main__":
    main(sys.argv[1:])
