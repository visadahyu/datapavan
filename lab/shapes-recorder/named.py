#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What an APK of the recorder names of the places it may run in, by the strings of its dex: a build that never names Android's field for the model can ask for none.

    python3 -I lab/shapes-recorder/named.py APK...      a line for each: "FILE emulator", "FILE phone MODEL", or why it is neither; ends 1 where one is neither
"""
import re
import struct
import sys
import zipfile

# Android's fields that say what a device is, and what the ordinary build holds them against.
FIELD, EMULATOR = "MODEL", {"HARDWARE", "ranchu", "goldfish"}
MODEL = re.compile(r"[A-Z]{2}-[A-Z][0-9]{3}[A-Z0-9]*")  # as this phone's maker writes them; SHA-256 is none


def strings(apk):
    """Every string of the APK's dex files: names of classes, methods and fields, and the literals. The format is Android's, "Dalvik executable format"."""
    out = set()
    with zipfile.ZipFile(apk) as z:
        found = [name for name in z.namelist() if name.endswith(".dex")]
        for name in found:
            dex = z.read(name)
            if dex[:4] != b"dex\n":
                raise ValueError(f"{name} is no dex")
            count, at = struct.unpack_from("<II", dex, 0x38)
            for (offset,) in struct.iter_unpack("<I", dex[at : at + 4 * count]):
                # Its length in UTF-16 units, seven bits a byte, and then the text up to a nought.
                while dex[offset] & 0x80:
                    offset += 1
                out.add(dex[offset + 1 : dex.index(b"\0", offset + 1)].decode("utf-8", "replace"))
    if not found:
        raise ValueError("no dex in it")
    return out


def place(apk):
    """("emulator", None) or ("phone", its one model); raises ValueError where it names both, neither, or more than one model."""
    held = strings(apk)
    models = sorted(s for s in held if MODEL.fullmatch(s))
    if FIELD not in held and not models and EMULATOR <= held:
        return "emulator", None
    if FIELD in held and len(models) == 1 and not EMULATOR & held:
        return "phone", models[0]
    raise ValueError(f"neither the emulator's build nor one phone's: models {', '.join(models) or 'none'}; of the emulator's words {', '.join(sorted(EMULATOR & held)) or 'none'}")


def main(paths):
    status = 0
    for path in paths:
        try:
            kind, model = place(path)
            print(path, kind, *([model] if model else []))
        except (OSError, ValueError, struct.error, zipfile.BadZipFile) as e:
            print(path, e)
            status = 1
    return status if paths else 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
