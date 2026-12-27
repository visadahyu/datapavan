# The microphone's study on one phone

[The study](../README.md#the-microphones-study) asked on emulators which app each of thirteen ways of naming points at while the microphone is open. This folder asks the same of
one phone of the lab, a Galaxy A40 (SM-A405FN) with Android 11: does it bear out what the plans foretold, and what the emulators of Android 11 gave? **One phone and one version: no rate,
and no word on any other phone.** Nothing here has been run on the phone yet.

Everything that plays or sends is the project's own: Datapavan Advanced's lab build, and the study's recorder twice, in a build that runs on this one model and nowhere else
([../../shapes-recorder/build-phone.sh](../../shapes-recorder/build-phone.sh)). No other maker's app takes part. The recorder drops what it hears as it is read, and yet its microphone is a real one: a
run asks for the maintainer's word that nobody is in the room.

## The sessions

48, in the order that `order.py list` prints: situations 1 to 12 and 25, three each, by the very plan files that study 1's Android 11 was played by; and situation 10, two apps that record at once,
nine times more. 13 needs a switch that Android 11 has not; 14 needs a tool that looks up names, and a phone has no firewall to hold it; 15 to 24 were on Android 14 alone.

What judges a session and what names an app is study 1's code, unchanged: a set takes study 1's own frozen copies, and [study1.tsv](study1.tsv) holds the files of this repository against them. What is
new is what a phone has not:

| An emulator had | Here |
|---|---|
| a capture beside each count of the engine's | the totals of the peer, held against the app's own log, by channel ([study_phone.py](study_phone.py)) |
| a firewall that refused strangers and counted | apps that take one private address at their start, and look up no name |
| no sound from the room | the maintainer's word that the room is empty |
| a phone that is nobody's | nothing written that is somebody's ([reads.py](reads.py)), and every kept file searched for it ([private.py](private.py)) |

## In their order

By the maintainer, by hand, before anything:

1. The released Datapavan Advanced: its tunnel off and, in Android's settings, Always-on VPN off. No runner touches it.
2. This computer's ports, for the phone alone, with the phone's address as its Wi-Fi settings show it; and closed again after the study by the same two lines with `delete` after `ufw`:

   ```
   sudo ufw allow proto tcp from PHONE to any port 18850:18859
   sudo ufw allow proto udp from PHONE to any port 18850:18859
   ```

3. The three apps, from a terminal of theirs and with the phone in sight: `lab/shapes/phone/install.sh SET`. It says which files the phone holds then.

Then:

```
lab/shapes-recorder/build-phone.sh                                               the recorders for this phone; Advanced's build is there already (build/shapes-phone)
python3 -I lab/shapes/phone/order.py freeze SET --study STUDY [--trial]          the set: its list, its sessions, its tools and its three apps, made once. --trial: six sessions, no part of the study
lab/shapes/phone/run.sh check SET                                                whether the phone is as a session needs it; changes nothing
lab/shapes/phone/run.sh prepare SET                                              what the phone is, as digests; the three grants; the tunnel up; whether Android's record can be read
ROOM=empty lab/shapes/phone/run.sh run SET 4                                     the next four sessions; without a number all that are missing
lab/shapes/phone/run.sh stop SET                                                 from another terminal: ends the run after the session being played
lab/shapes/phone/run.sh private SET                                              whether anything kept is somebody's
lab/shapes/phone/run.sh restore SET                                              the three apps off, the setting as it was, and the phone read back
lab/shapes/phone/run.sh recover SET                                              after a crash or a killed runner
python3 -I SET/frozen/shapes/phone/study_phone.py table SET --study STUDY        what each way named here beside study 1's Android 11; refused while a session is missing
```

`check` and `prepare` want the phone's home screen, or one of the study's own apps, in front: after Android's settings press Home. Where Android asks at `prepare` whether the VPN may be set up, the maintainer
answers it and runs `prepare` again.

The freeze comes before the installs, which are of its files. A session of the study itself, not of a trial, waits for its registration: `run` is then given `REGISTRATION=FILE`, and FILE holds the sum that
`order.py registered SET` prints. All commands but `freeze` go by the set's own copies.

**What a list of this computer's processes shows meanwhile.** adb is given the phone's serial as a word, and the recorders' start and the ports' check the address of this computer; and peer.py, which is study 1's and stays as it
is, the address it listens at. Anybody with an account on this computer can read that while a run goes on; no file holds it. The programs of this folder are given addresses on their standard input.

[run.sh](run.sh)'s head says what is changed on the phone, what never is, what a try and an interruption are, and what ends the study. What departs from the plan while it goes on is written by hand into
`deviations.txt` in the set's folder; the table prints it.

## Tests

`lab/shapes/phone/test.sh`, one to two minutes: no phone, no emulator, no adb. [standins/adb.py](standins/adb.py) stands in for the phone and gives away all that a phone knows in every answer, so that a test
can find it where it was kept or said; every call it gets is held against [standins/allowed.txt](standins/allowed.txt). `test.sh without` takes each rule of [without.tsv](without.tsv) out of a copy and shows that its test
fails then.
