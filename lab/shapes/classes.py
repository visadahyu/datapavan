# SPDX-License-Identifier: Apache-2.0
"""F2's classes of traffic and their two labels.

- `steady`: the primary target, "a steady small-packet upload" as ADR 0061 decision 3 states it: the class's lab app, while
  it sends, sends packets at a fixed interval, at least MIN_PER_S a second, at least SMALL_PM in a thousand of them with a
  payload of at most 300 bytes, for at least one window (30 s). The ADR gives neither number. MIN_PER_S lies between the
  fastest telemetry (a few a second) and the slowest codec frames modelled (60 ms, 16.7 a second). Three in four is how the
  lab reads the ADR's "mostly small ones": who reads "about 40 small packets a second" is not told that every third was large.
- `audio`: the secondary, research-only target: the upload carries encoded audio.

A label is of the class, by how its traffic is made, never by what a rule says of it. Where in a session the class
was steady, or carried audio, is in the session's own intervals (scoring.py): a class with silence suppression is steady
only in stretches that last a window. A class the registration adds is added here first, and a rate or a size that a class
could have more than one of is a class each, so that a row of the table is never split by a plan's own choice.

**Classes near the border.** The definition uses the rule's own words, so a set of classes far from its edges would be told apart
by any constants at all, and its "no false statement" would be arithmetic (a review of 2026-12-22). BORDER lists classes that miss
"steady and small" by one of its words alone, and say which. ARITHMETIC lists those that no constants of fit.py's grid could
state on a phone that sends what the plan says: too few packets or too few small ones. Their zero is no evidence for the
rule, and no bound is given for it. test_fit.py holds both lists to the plans.
"""
MIN_PER_S = 10
SMALL_PM = 750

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
    "liveroom-speaker": (True, True),
    "dictation-opus": (True, True),
    # Audio, but not steady and small.
    "videocall": (False, True),
    "dictation-pcm": (False, True),
    "voice-message": (False, True),
    "push-to-talk": (False, True),
    # Steady and small, not audio: a statement about them is right by the primary target.
    "game-sync-20": (True, False),
    "game-sync-30": (True, False),
    "game-sync-60": (True, False),
    "game-input-60": (True, False),
    "game-input-125": (True, False),
    "datachannel-15": (True, False),
    "datachannel-40": (True, False),
    "sensor-12": (True, False),
    "game-snapshot": (True, False),
    # Neither, by one word of the definition.
    "sensor-5": (False, False),
    "sensor-8": (False, False),
    "typing": (False, False),
    "remote-input": (False, False),
    "game-play": (False, False),
    "stream-paused": (False, False),
    "data-mixed": (False, False),
    # Neither, by far.
    "telemetry": (False, False),
    "location": (False, False),
    "mqtt": (False, False),
    "messenger-idle": (False, False),
    "wearable": (False, False),
    "keepalive-burst": (False, False),
    "medium-even": (False, False),
    "tunnel-keepalive": (False, False),
    "liveroom-listener": (False, False),
    "screen-share-5": (False, False),
    "screen-share-15": (False, False),
    "upload": (False, False),
    "backup": (False, False),
    # Acknowledgements of a download are no upload, and ADR 0061 decision 8 asks for no statement about them; over QUIC
    # they are small datagrams at a steady rate, which R1, reading only what is sent, cannot tell apart.
    "acks-tcp": (False, False),
    "acks-quic": (False, False),
}

# The word each misses the definition by, and what it stands for. The senders named are known to send so in kind; the rates and
# sizes are the lab's choice, not measured of any app.
BORDER = {
    "sensor-5": ("rate", "readings of a motion or heart sensor, five small packets a second"),
    "sensor-8": ("rate", "the same at eight a second, just under the definition's ten"),
    "typing": ("rate", "keystrokes sent as they come, about five a second, unevenly"),
    "remote-input": ("spread", "a remote desktop's pointer: as fast as the screen while the hand moves, then nothing"),
    "game-play": ("spread", "a game that sends when something moves: a rate that changes by half or more within five seconds"),
    "stream-paused": ("length", "an even stream that stops for two seconds in every twenty, as where the radio looks round"),
    "push-to-talk": ("length", "voice frames for 10 to 25 seconds, then the key is let go"),
    "data-mixed": ("small", "a data channel's control messages between its data: 60 in 100 small"),
}
# Two of them were made to be near and are not. keepalive-burst is an app of peers that greets sixty of them at once every five
# seconds, twelve small packets a second on average: its spread is far past the grid. medium-even, even records of 280 to 400 bytes, as voice at a higher rate of bits, one in six small, is near only where
# the size of a small packet moves.
ARITHMETIC = ("dictation-pcm", "voice-message", "videocall", "telemetry", "location", "mqtt", "messenger-idle", "wearable", "keepalive-burst", "medium-even", "tunnel-keepalive", "liveroom-listener",
              "screen-share-5", "screen-share-15", "upload", "backup", "acks-tcp")
