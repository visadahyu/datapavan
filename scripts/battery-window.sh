#!/usr/bin/env bash
# The A56 battery windows: start and end of one window, from the development computer with the phone on USB
# (docs/battery-windows.md). The work is in battery-window.py; this is the command the maintainer types.
#
#   scripts/battery-window.sh start <1|2|3|4>    resets the statistics and reads the level; unplug the phone at once
#   scripts/battery-window.sh end <1|2|3|4>      with the phone plugged in again, before anything else
#   scripts/battery-window.sh --self-test        the parsing, on made-up dumps in the forms of Android 11 and 17
#
# The windows: 1 no Advanced and no VPN; 2 Advanced alone; 3 Advanced over a Proton VPN WireGuard configuration;
# 4 Proton VPN's own app alone. Nothing but the fields the script prints is kept; no raw dump is written anywhere.
set -euo pipefail

exec python3 -I "$(dirname "${BASH_SOURCE[0]}")/battery-window.py" "$@"
