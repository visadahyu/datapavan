# The battery windows

Status: the script is built and tested on Android 11 and 17 emulators (2026-11-30); the windows themselves are the
maintainer's, on his own Galaxy A56 with the signed Advanced release candidate (DESIGN, W9; ADR 0046, test 8; ADR 0034,
open question 2). No agent touches that phone. For 0.2.1, window 2 alone ran (2026-12-12 and 13, 18.45 hours), and the
maintainer accepted the test as passed on it; the result and what it leaves unmeasured are in DESIGN §13.2.

## The four windows

Six to seven hours of ordinary use each, from at least 90 % charge, unplugged throughout, started at the same time of day on
different days:

1. no Advanced and no VPN;
2. Advanced alone, as the maintainer uses it, with the summary notification on;
3. Advanced carrying a Proton VPN free WireGuard configuration as its upstream;
4. Proton VPN's own app alone.

The pass rule is DESIGN's two pairs: window 2 at most 3 percentage points of a full battery per day over window 1, and window 3
at most 3 over window 4. Advanced's own attributed share (below) is read beside them, never instead of them.

## The script

With the phone on USB (one phone, or `ANDROID_SERIAL`):

```sh
scripts/battery-window.sh start 2      # resets the statistics, reads the level; then unplug at once
scripts/battery-window.sh end 2        # phone plugged in again, before anything else
```

`start` refuses below 90 %. `end` refuses while the phone is unplugged (the statistics keep what was measured; plug in and run it
again). The path of `windows.tsv` (the strategy repository's `research/2026-12-a56-battery/windows.tsv`) is asked once and kept in
`~/.config/datapavan/battery-window-path`; `start` appends its line to `starts.tsv` beside it, which `end` reads, so that nothing
hidden holds the state.

`end` keeps, and prints and appends as one line: the window, the date, the start and end hour, the hours on battery and with the screen off,
the start and end level, the discharge in mAh (total, screen on, screen off), the battery's capacity, Advanced's own estimated mAh
(`-` where it is not installed, `0` where it has no row and did not run; where it ran, in window 2 or 3 or with its VPN up, a
missing row stops the script) and whether Advanced's VPN network was still up (`-` where not installed). The
raw dumps stay in the script's memory and are written nowhere; the only package looked up is Advanced's, by its exact name, and no other
app's name is read out, printed or kept. A field missing from this Android's dump stops the script with its name and writes nothing.
`scripts/battery-window.sh --self-test` checks the parsing on made-up dumps in the forms of Android 11 and 17, and `scripts/check.sh data` runs it.

Tested on 2026-11-30 on the emulators `dp-api30` (Android 11) and `dp-api37-16k` (Android 17), with Advanced's debug build running
its tunnel: a window from 97 to 92 % with the charge counter dropped by 500 mAh gave 500 mAh total discharge and the VPN up on both. The format
differs: Android 11's estimates read `Uid u0a145: 31.5 ( cpu=... )` and count only the time on battery; Android 17's read `UID u0a145: 31.5 fg: ... bg: ...`
with sub-rows, and the total counts the time on the charger too, so the script sums the `(on battery, ...)` sub-rows' components. The VPN network line
names its owner by UID on Android 11 and by package on 17. The emulator's battery is simulated (no real drain), so the figures of a real phone's dump, One UI's
included, are checked on the first real window; the script stops rather than guesses if a field is missing there.

## How Android attributes a VPN's traffic (read 2026-11-30, AOSP `main` on android.googlesource.com)

Read before Advanced's attributed mAh is relied on. Files: `ConnectivityService.java` (`createVpnInfo`), `NetworkStatsService.java`
(`getUidStatsForTransport`), `NetworkStatsFactory.java` (`readNetworkStatsDetail`, `adjustForTunAnd464Xlat`), `NetworkStats.java` (`migrateTun`),
`BatteryStatsImpl.java` (`readWifiNetworkStatsLocked`, `updateCellularBatteryStats`), `WifiPowerCalculator.java`, `MobileRadioPowerCalculator.java`.

- **Whose bytes.** Battery statistics take each app's Wi-Fi and mobile traffic from `NetworkStatsManager.getWifiUidStats()` and `getMobileUidStats()`,
  which come from the network statistics service after its VPN adjustment: for each running VPN, `NetworkStats.migrateTun` moves the traffic of the apps on
  the tunnel interface from the VPN app's account on the underlying interface to the apps themselves. The VPN app keeps what is left: its own
  encapsulation overhead (WireGuard headers, handshakes, keepalives), its own lookups (the ODoH pair), and whatever it sends itself. A tunnelled app's
  packets therefore count as its own, not Advanced's.
- **When the move happens.** Only if the system knows the VPN's underlying networks: `createVpnInfo` takes the networks the VPN declared, or, if it
  declared none (`null`), the owner's default network; an empty list means no accounting at all, and every app's traffic would then show under the
  VPN app. Advanced calls `setUnderlyingNetworks(arrayOf(network))` and `setUnderlyingNetworks(null)` (`NetworkVpnService.kt`), never an empty list.
- **Radio energy follows packets.** Wi-Fi power per app is its packets times a per-packet cost plus its running and scan time
  (`calcPowerWithoutControllerDataMah`), or its share of the controller's energy; mobile radio active time is split among apps by their share of rx
  plus tx packets (`BatteryStatsImpl`, `updateCellularBatteryStats`). So Advanced's radio line is its overhead's share of the packets.
- **What Advanced's row is, then:** its own CPU, its foreground service and wake locks, and the radio share of its overhead packets. It
  **understates** what running Advanced costs the phone: the tunnelled apps' radio time sits in their rows, and extra work in the system's processes
  or a radio kept awake by the apps' longer paths is nobody's row but the device's total.
- **Consequence for the pass rule:** the whole-device pairs (window 2 against 1, window 3 against 4) are the measure of cost; Advanced's attributed share
  is the steadier number for noticing a regression of Advanced's own code (a spinning loop, a wake lock). Wherever it is reported, it is
  called "estimated by Android", never "measured".
- **Limits of this reading.** It is of `main` as of today, not of Android 11's or 17's tags, and of source, not of a run with real VPN traffic on a
  real radio: the emulator showed the rows' formats and nothing of real attribution. Samsung's One UI may add its own accounting in its battery screen; this
  script reads AOSP's `dumpsys batterystats` only. One phone, one window per arm: day-to-day spread can exceed 3 points, which is why a pair that
  differs by more is repeated once and why a result is reported as one phone's.
