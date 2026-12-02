#!/usr/bin/env python3
"""The A56 battery windows (docs/battery-windows.md; ADR 0046, test 8;
ADR 0034, open question 2). Run through scripts/battery-window.sh, from the development computer, with the phone on USB:

    scripts/battery-window.sh start <1|2|3|4>
    scripts/battery-window.sh end <1|2|3|4>
    scripts/battery-window.sh --self-test

start  resets Android's battery statistics (dumpsys batterystats --reset), reads the charge level and the time, prints one
       line and appends it to starts.tsv beside windows.tsv. The phone is then unplugged at once.
end    (the phone plugged in again, before anything else) reads dumpsys battery and dumpsys batterystats and keeps only:
       the window, date, the start and end hour, the hours on battery and with the screen off, the start and end level, the
       discharge in mAh (total, screen on, screen off), the battery's capacity, Datapavan Advanced's own estimated mAh, and
       whether Advanced's VPN network was still up. It prints that line and appends it to windows.tsv.

What it reads of the phone stays in this process's memory, and only the fields above leave it: no raw dump is written to a
file, and no package name but Advanced's (org.visadahyu.datapavan.advanced) is looked for, printed or kept: the UID of
that package alone is looked up, by name, and its row alone is read from the estimates. It stops with a plain message,
writing nothing, when a field it needs is missing from this Android's dump, rather than guessing.

windows.tsv's path is asked once and kept in ~/.config/datapavan/battery-window-path (BATTERY_WINDOWS_TSV overrides it).
One phone at a time: with more than one device, ANDROID_SERIAL names it.
"""

import datetime
import os
import re
import subprocess
import sys

ADVANCED = "org.visadahyu.datapavan.advanced"
MIN_START_LEVEL = 90
WINDOWS_HEADER = [
    "window", "date", "start_hour", "end_hour", "hours_on_battery", "hours_screen_off", "start_level", "end_level",
    "discharge_mah", "screen_on_mah", "screen_off_mah", "capacity_mah", "advanced_mah", "advanced_vpn_up", "android",
]
STARTS_HEADER = ["window", "date", "start_hour", "start_level", "powered", "android"]


class Stop(Exception):
    """A plain message for the person at the keyboard; nothing is written."""


def adb(*args, check=True):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=120)
    if check and done.returncode != 0:
        raise Stop("adb failed: " + (done.stderr.strip().splitlines() or ["no message"])[0][:200])
    return done.stdout.replace("\r", "")


def one_device():
    if os.environ.get("ANDROID_SERIAL"):
        return
    devices = [l for l in adb("devices").splitlines()[1:] if l.strip().endswith("\tdevice") or l.strip().endswith(" device")]
    if len(devices) != 1:
        raise Stop(f"{len(devices)} devices are connected: connect one phone, or name it with ANDROID_SERIAL")


# --- parsing: pure functions over the text of a dump ---------------------------------------------------------------

def duration_ms(text):
    """'6h 12m 3s 4ms', '1d 2h', '25s 32ms' -> milliseconds."""
    units = {"d": 86400000, "h": 3600000, "m": 60000, "s": 1000, "ms": 1}
    total, found = 0, False
    for number, unit in re.findall(r"(\d+)(ms|d|h|m|s)\b", text):
        total += int(number) * units[unit]
        found = True
    if not found:
        raise ValueError(text)
    return total


def battery(text):
    """dumpsys battery -> (level, powered)."""
    level = re.search(r"^\s*level: (\d+)\s*$", text, re.M)
    if not level:
        raise Stop("dumpsys battery has no level on this Android")
    powered = any(re.search(rf"^\s*{k} powered: true\s*$", text, re.M) for k in ("AC", "USB", "Wireless", "Dock"))
    return int(level.group(1)), powered


def mah(text, label):
    """The mAh of a line such as '  Screen off discharge: 12.5 mAh' in the since-last-charge block."""
    found = re.search(rf"^\s*{re.escape(label)}: ([0-9][0-9,]*(?:\.[0-9]+)?) mAh\s*$", text, re.M)
    if not found:
        raise Stop(f"this Android's battery statistics have no \"{label}\" line in mAh")
    return float(found.group(1).replace(",", ""))


def time_line(text, label):
    found = re.search(rf"^\s*{re.escape(label)}: ((?:\d+(?:ms|d|h|m|s)\s*)+)(?:\(|$)", text, re.M)
    if not found:
        raise Stop(f"this Android's battery statistics have no \"{label}\" line")
    return duration_ms(found.group(1))


def since_last_charge(stats):
    """The block after 'Statistics since last charge:' up to the next line that is not indented by two spaces and blank."""
    at = stats.find("Statistics since last charge:")
    if at < 0:
        raise Stop("this Android's battery statistics have no \"Statistics since last charge\" block")
    return stats[at:]


def capacity(block):
    found = re.search(r"^\s*Capacity: ([0-9]+(?:\.[0-9]+)?), Computed drain", block, re.M)
    if found:
        return float(found.group(1))
    found = re.search(r"^\s*Estimated battery capacity: ([0-9]+(?:\.[0-9]+)?) mAh", block, re.M)
    if found:
        return float(found.group(1))
    raise Stop("this Android's battery statistics name no battery capacity")


def uid_name(uid):
    """10234 -> u0a234, 1010234 -> u10a234: the name the estimates use."""
    user, app = divmod(uid, 100000)
    return f"u{user}a{app - 10000}" if app >= 10000 else str(uid)


def advanced_uid(packages_text):
    """The UID of Advanced's package, from `pm list packages -U <name>`'s output (the exact name's line alone), or None."""
    for line in packages_text.splitlines():
        found = re.match(rf"^package:{re.escape(ADVANCED)} uid:(\d+)\s*$", line)
        if found:
            return int(found.group(1))
    return None


def estimate_of(block, uid):
    """Advanced's row of 'Estimated power use (mAh)': its number, or None when the installed package has no row.

    Android 11's row is "    Uid u0a145: 31.5 ( cpu=... )", counted while the phone is on battery. Android 17's is
    "  UID u0a145: 31.5 fg: ... bg: ..." with sub-rows, whose total also counts the time on the charger; where it has
    "(on battery, ...)" sub-rows, only their components count (each "name=mAh" without a colon: "cpu:bg=" is part of
    "cpu="), so that the minutes on the charger at the start and the end are not Advanced's."""
    start = block.find("Estimated power use (mAh)")
    if start < 0:
        raise Stop("this Android's battery statistics have no \"Estimated power use (mAh)\" section")
    lines = block[start:].splitlines()[1:]
    name = re.escape(uid_name(uid))
    for at, line in enumerate(lines):
        found = re.match(rf"^(\s+)(?:Uid|UID) {name}: ([0-9]+(?:\.[0-9]+)?(?:[eE][-+]?[0-9]+)?)(?=[\s(]|$)", line)
        if not found:
            continue
        indent = len(found.group(1))
        on_battery = []
        for sub in lines[at + 1:]:
            if sub.strip() and len(sub) - len(sub.lstrip()) <= indent:
                break
            if sub.strip().startswith("(on battery"):
                on_battery.append(sub)
        if not on_battery:
            return float(found.group(2))
        return sum(float(v) for sub in on_battery for k, v in re.findall(r"(?<![:\w])([A-Za-z_]+)=([0-9]+(?:\.[0-9]+)?)", sub))
    return None


def vpn_up(connectivity, uid):
    """A connected VPN network of Advanced's in `dumpsys connectivity`: Android 11's line names its owner's UID
    (ni{[type: VPN ...} ... OwnerUid: <uid>), Android 17's names the package (ni{VPN CONNECTED extra: VPN:<package>}).
    The dump is read here and kept nowhere."""
    for line in connectivity.splitlines():
        if "NetworkAgentInfo{" not in line or not re.search(r"ni\{(VPN |\[type: VPN)", line) or "DISCONNECTED" in line:
            continue
        if f"OwnerUid: {uid} " in line + " " or f"VPN:{ADVANCED}}}" in line:
            return True
    return False


def fields_of_window(stats, battery_text, packages_text, connectivity_text, start, now_hour, today, android):
    """The row of windows.tsv from the dumps (strings), the line of starts.tsv, and the time of day now."""
    level, _ = battery(battery_text)
    block = since_last_charge(stats)
    on_battery = time_line(block, "Time on battery")
    screen_off = time_line(block, "Time on battery screen off")
    row = {
        "window": start["window"],
        "date": start["date"],
        "start_hour": start["start_hour"],
        "end_hour": now_hour,
        "hours_on_battery": f"{on_battery / 3600000:.2f}",
        "hours_screen_off": f"{screen_off / 3600000:.2f}",
        "start_level": start["start_level"],
        "end_level": str(level),
        "discharge_mah": f"{mah(block, 'Discharge'):.1f}",
        "screen_on_mah": f"{mah(block, 'Screen on discharge'):.1f}",
        "screen_off_mah": f"{mah(block, 'Screen off discharge'):.1f}",
        "capacity_mah": f"{capacity(stats):.0f}",
        "android": android,
    }
    uid = advanced_uid(packages_text)
    if uid is None:
        row["advanced_mah"] = "-"
        row["advanced_vpn_up"] = "-"
    else:
        estimate = estimate_of(stats, uid)
        up = vpn_up(connectivity_text, uid)
        # No row is a true 0 only for an Advanced that did not run: where it ran (its VPN up, or a window with Advanced
        # on), a missing row is a dump this script does not read, and the script stops rather than writing 0.
        if estimate is None and (up or start["window"] in ("2", "3")):
            raise Stop(f"Advanced ({uid_name(uid)}) has no row in \"Estimated power use (mAh)\", though "
                       + ("its VPN is up" if up else f"window {start['window']} runs it")
                       + ": this dump's form is one the script does not read; nothing was written")
        row["advanced_mah"] = f"{estimate or 0.0:.3f}"
        row["advanced_vpn_up"] = "yes" if up else "no"
    return row


# --- files ----------------------------------------------------------------------------------------------------------

def windows_path():
    override = os.environ.get("BATTERY_WINDOWS_TSV")
    if override:
        return override
    config = os.path.join(os.environ.get("XDG_CONFIG_HOME") or os.path.expanduser("~/.config"), "datapavan", "battery-window-path")
    try:
        with open(config, encoding="utf-8") as f:
            path = f.read().strip()
        if path:
            return path
    except FileNotFoundError:
        pass
    if not sys.stdin.isatty():
        raise Stop("no path for windows.tsv is kept yet: run this once from a terminal, or set BATTERY_WINDOWS_TSV")
    path = os.path.expanduser(input("Where does windows.tsv go (the strategy repository's research/2026-12-a56-battery/windows.tsv)? ").strip())
    if not path.endswith(".tsv"):
        raise Stop("that is not a .tsv file's path")
    os.makedirs(os.path.dirname(config), exist_ok=True)
    with open(config, "w", encoding="utf-8") as f:
        f.write(path + "\n")
    return path


def append(path, header, values):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    new = not os.path.exists(path) or os.path.getsize(path) == 0
    with open(path, "a", encoding="utf-8") as f:
        if new:
            f.write("\t".join(header) + "\n")
        f.write("\t".join(values) + "\n")


def last_start(starts_path, window):
    try:
        with open(starts_path, encoding="utf-8") as f:
            lines = f.read().splitlines()[1:]
    except FileNotFoundError:
        lines = []
    rows = [dict(zip(STARTS_HEADER, l.split("\t"))) for l in lines if l.split("\t")[:1] == [window]]
    if not rows:
        raise Stop(f"no start of window {window} is recorded: run start {window} first")
    return rows[-1]


def check_window(arg):
    if arg not in ("1", "2", "3", "4"):
        raise Stop("the window is 1, 2, 3 or 4 (1: no VPN; 2: Advanced alone; 3: Advanced over Proton's WireGuard; 4: Proton's own app)")
    return arg


# --- the two commands -----------------------------------------------------------------------------------------------

def start(window):
    one_device()
    level, powered = battery(adb("shell", "dumpsys", "battery"))
    if level < MIN_START_LEVEL and os.environ.get("BATTERY_WINDOW_ANY_LEVEL") != "1":
        raise Stop(f"the battery is at {level} %: a window starts from at least {MIN_START_LEVEL} %; charge it first")
    path = os.path.join(os.path.dirname(os.path.abspath(windows_path())), "starts.tsv")
    adb("shell", "dumpsys", "batterystats", "--reset")
    values = [window, adb("shell", "date", "+%F").strip(), adb("shell", "date", "+%H:%M").strip(), str(level),
              "yes" if powered else "no", adb("shell", "getprop", "ro.build.version.release").strip()]
    append(path, STARTS_HEADER, values)
    print("\t".join(values))
    print(f"Window {window} started at {level} %" + ("" if powered else " (the phone was not on the charger)")
          + ". Unplug the phone now.")


def end(window):
    one_device()
    tsv = windows_path()
    begun = last_start(os.path.join(os.path.dirname(os.path.abspath(tsv)), "starts.tsv"), window)
    battery_text = adb("shell", "dumpsys", "battery")
    _, powered = battery(battery_text)
    if not powered:
        raise Stop("the phone is not on the charger: plug it in, then run end again (the statistics keep what was measured)")
    stats = adb("shell", "dumpsys", "batterystats")
    row = fields_of_window(
        stats, battery_text, adb("shell", "pm", "list", "packages", "-U", ADVANCED),
        adb("shell", "dumpsys", "connectivity"), begun, adb("shell", "date", "+%H:%M").strip(),
        adb("shell", "date", "+%F").strip(), adb("shell", "getprop", "ro.build.version.release").strip())
    values = [row[k] for k in WINDOWS_HEADER]
    append(tsv, WINDOWS_HEADER, values)
    print("\t".join(values))
    print(f"Window {window} recorded in {tsv}. Nothing else needs to be sent.")


# --- self-test ------------------------------------------------------------------------------------------------------

SAMPLE_BATTERY = "Current Battery Service state:\n  AC powered: true\n  USB powered: false\n  level: 71\n  scale: 100\n"
SAMPLE_PLUGGED_OUT = SAMPLE_BATTERY.replace("AC powered: true", "AC powered: false")


def sample_stats(version, uid_row="    Uid u0a145: 31.5 ( cpu=20.0 wifi=11.5 ) Including smearing: 33.0 ( proportional=1.5 )\n"):
    """The lines of dumpsys batterystats this script reads, in the form of Android 11 (11) and of newer ones (17, which
    keeps them and adds the sections the emulator showed); anything else in a real dump is not read."""
    other = "    Uid u0a1: 3.0 ( cpu=3.0 )\n" if version == "11" else "  UID 1000: 3.0 bg: 3.0\n      sensors=3.0\n"
    if version == "17":
        uid_row = ("  UID u0a145: 31.5 fg: 10.0 bg: 21.5\n      screen=1.0 cpu=30.0 cpu:bg=20.0 wifi=0.5 wifi:bg=0.5\n"
                   "      (on battery, screen on) cpu=10.0 cpu:fg=10.0 wifi=0.25\n"
                   "      (on battery, screen off) cpu=20.0 cpu:bg=20.0\n"
                   "      (not on battery, screen on) cpu=1.0 screen=0.25\n") if uid_row.startswith("    Uid") else uid_row
    return (
        "Battery History (0% used, 1872 used of 4096KB):\n  0 (2) 100 status=charging\n\n"
        "Statistics since last charge:\n"
        "  System starts: 0, currently on battery: false\n"
        "  Estimated battery capacity: 5000 mAh\n"
        "  Time on battery: 6h 12m 3s 4ms (99.9%) realtime, 6h 11m 59s (99.0%) uptime\n"
        "  Time on battery screen off: 4h 30m 1s 20ms (72.5%) realtime, 4h 20m (70.0%) uptime\n"
        "  Time on battery screen doze: 0ms (0.0%)\n"
        "  Discharge: 905.5 mAh\n  Screen off discharge: 405.25 mAh\n  Screen doze discharge: 0 mAh\n"
        "  Screen on discharge: 500.25 mAh\n"
        "  Estimated power use (mAh):\n    Capacity: 5000, Computed drain: 880, actual drain: 850-950\n"
        "    Unaccounted: 10.0 ( ) Including smearing: 0 ( ) Excluded from smearing\n"
        + other + uid_row +
        "    Screen: 120 Excluded from smearing\n\n"
        "  All kernel wake locks:\n  Kernel Wake lock x: 1s\n"
    )


def self_test():
    packages = f"package:{ADVANCED} uid:10145\n"
    tail = {"vpn": "  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED] } nc{OwnerUid: 10145 x}\n"}
    new_vpn = "  NetworkAgentInfo{network{102}  ni{VPN CONNECTED extra: VPN:%s} created=2026\n" % ADVANCED
    assert vpn_up(new_vpn, 10145) and not vpn_up(new_vpn.replace("VPN CONNECTED", "VPN DISCONNECTED"), 10145)
    assert not vpn_up(new_vpn.replace(ADVANCED, "org.other.vpn"), 10145) and not vpn_up(tail["vpn"].replace("10145", "10146"), 10145)
    begun = {"window": "2", "date": "2026-12-03", "start_hour": "07:30", "start_level": "96"}
    for version in ("11", "17"):
        row = fields_of_window(sample_stats(version), SAMPLE_BATTERY, packages, tail["vpn"], begun, "14:05", "2026-12-03", version)
        assert row["hours_on_battery"] == "6.20" and row["hours_screen_off"] == "4.50", row
        assert (row["discharge_mah"], row["screen_on_mah"], row["screen_off_mah"]) == ("905.5", "500.2", "405.2"), row
        assert row["capacity_mah"] == "5000" and row["advanced_mah"] == ("31.500" if version == "11" else "30.250") and row["advanced_vpn_up"] == "yes", row
        assert row["start_level"] == "96" and row["end_level"] == "71" and row["end_hour"] == "14:05", row
        # Another app's name never reaches the row.
        assert "u0a1:" not in "\t".join(row.values()) and "1000" not in "\t".join(row.values())
    # Advanced not installed, or installed with no row, or with its VPN down.
    row = fields_of_window(sample_stats("11"), SAMPLE_BATTERY, "", "", begun, "14:05", "d", "11")
    assert row["advanced_mah"] == "-" and row["advanced_vpn_up"] == "-"
    idle = dict(begun, window="1")
    row = fields_of_window(sample_stats("11", uid_row=""), SAMPLE_BATTERY, packages, "ni{[type: WIFI[]]} OwnerUid: 10145 ", idle, "14:05", "d", "11")
    assert row["advanced_mah"] == "0.000" and row["advanced_vpn_up"] == "no", row
    # Installed with no row, where it ran: its VPN up, or window 2 or 3. The script stops rather than writing 0.
    for start, connectivity in ((idle, tail["vpn"]), (begun, ""), (dict(begun, window="3"), "")):
        try:
            fields_of_window(sample_stats("11", uid_row=""), SAMPLE_BATTERY, packages, connectivity, start, "14:05", "d", "11")
        except Stop as stop:
            assert "no row" in str(stop), stop
        else:
            raise AssertionError(f"no row for Advanced in window {start['window']} was written as 0")
    # A package that merely contains Advanced's name is not Advanced's.
    assert advanced_uid(f"package:{ADVANCED}.other uid:10999\n") is None
    # uid names, with a second user.
    assert uid_name(10145) == "u0a145" and uid_name(1010145) == "u10a145" and uid_name(1000) == "1000"
    # A missing field stops the script with its name, whatever else is there.
    for label in ("Screen off discharge", "Time on battery screen off", "Estimated power use (mAh)"):
        broken = sample_stats("11").replace(label, "Something else")
        try:
            fields_of_window(broken, SAMPLE_BATTERY, packages, "", begun, "14:05", "d", "11")
        except Stop as stop:
            assert label.split(" (")[0] in str(stop) or "capacity" in str(stop), (label, stop)
        else:
            raise AssertionError(f"a dump without {label} was accepted")
    try:
        fields_of_window("no statistics", SAMPLE_BATTERY, packages, "", begun, "14:05", "d", "11")
    except Stop:
        pass
    else:
        raise AssertionError("an empty dump was accepted")
    assert battery(SAMPLE_PLUGGED_OUT) == (71, False) and battery(SAMPLE_BATTERY) == (71, True)
    assert duration_ms("1d 2h 3m 4s 5ms") == 93784005
    print("battery-window.py: self-test passed")


def main(args):
    if args == ["--self-test"]:
        self_test()
        return 0
    if len(args) != 2 or args[0] not in ("start", "end"):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        window = check_window(args[1])
        (start if args[0] == "start" else end)(window)
    except Stop as stop:
        print(f"STOPPED: {stop}", file=sys.stderr)
        return 1
    except subprocess.TimeoutExpired:
        print("STOPPED: adb did not answer in time", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
