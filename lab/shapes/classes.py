# SPDX-License-Identifier: Apache-2.0
"""F2's classes of traffic and their two labels.

- `steady`: the primary target, "a steady small-packet upload" as ADR 0061 decision 3 states it: the class's lab app, while
  it sends, sends packets at a fixed interval, at least MIN_PER_S a second, more than half of them with a payload of at
  most 300 bytes, for at least one window (30 s). More than half, as the ADR's "mostly": a few of a 60 ms frame's
  packets are larger. MIN_PER_S lies between the fastest telemetry (a few a second) and the slowest codec frames
  modelled (60 ms, 16.7 a second); the ADR gives no number.
- `audio`: the secondary, research-only target: the upload carries encoded audio.

A label is of the class, by how its traffic is made, never by what a rule says of it. Where in a session the class
was steady, or carried audio, is in the session's own intervals (scoring.py): a class with silence suppression is steady
only in stretches that last a window. A class the registration adds is added here first.
"""
MIN_PER_S = 10

CLASSES = {
    # name: (steady, audio)
    # Audio, a conversation, both ways, one per frame time and transport.
    "voice-20": (True, True),
    "voice-40": (True, True),
    "voice-60": (True, True),
    "voice-20-dtx": (True, True),
    "voice-40-dtx": (True, True),
    "voice-60-dtx": (True, True),
    "voice-tls": (True, True),
    "videocall-camera-off": (True, True),
    "liveroom-speaker": (True, True),
    "dictation-opus": (True, True),
    # Audio, but not steady and small.
    "videocall": (False, True),
    "dictation-pcm": (False, True),
    "voice-message": (False, True),
    # Steady and small, not audio: a statement about them is right by the primary target.
    "game-sync": (True, False),
    "game-input": (True, False),
    "datachannel": (True, False),
    # Neither.
    "telemetry": (False, False),
    "location": (False, False),
    "mqtt": (False, False),
    "messenger-idle": (False, False),
    "wearable": (False, False),
    "tunnel-keepalive": (False, False),
    "liveroom-listener": (False, False),
    "screen-share": (False, False),
    "upload": (False, False),
    "backup": (False, False),
    # Acknowledgements of a download are no upload, and ADR 0061 decision 8 asks for no statement about them; over QUIC
    # they are small datagrams at a steady rate, which R1, reading only what is sent, cannot tell apart.
    "acks-tcp": (False, False),
    "acks-quic": (False, False),
}
