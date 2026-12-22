#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The person beside the phone, played for a test of lab/run-phone-attended.sh; never part of a counted session.

    lab/gaps-tools/attended-person.py [--pause S] [--answers y|n,...] [--no-tap] [--interrupt WORDS | --hang-up WORDS | --kill WORDS] [--log FILE]
                                       --tap COMMAND -- RUNNER ARGUMENTS...

Runs the runner at a terminal of its own, reads what it says, and does what each ">>>" line asks for: it types what is to be
typed, answers the questions of indicators (--answers, in the order they come, "n,n,n" by default: a "y" is asked about once more), and for a tap runs COMMAND, S seconds after
it was asked (a person's slowness, 5 in the dry run on an emulator). At the line that holds WORDS it presses Ctrl-C (--interrupt), closes
the terminal (--hang-up), or kills the runner and closes the terminal, as a computer that dies (--kill), in the place of an answer, once. The runner refuses to start without a terminal and cannot
tell this one from a person's: so this file refuses a phone (only a fake phone, or --test-emulator)."""
import os
import pty
import re
import select
import signal
import subprocess
import sys
import time


def main(args):
    pause, answers, tap, log, tapping, interrupt, hang_up, kill = 0.0, ["n", "n", "n"], None, None, True, None, None, None
    while args and args[0] != "--":
        flag = args.pop(0)
        if flag == "--pause":
            pause = float(args.pop(0))
        elif flag == "--answers":
            answers = args.pop(0).split(",")
        elif flag == "--tap":
            tap = args.pop(0)
        elif flag == "--no-tap":
            tapping = False
        elif flag == "--interrupt":
            interrupt = args.pop(0)
        elif flag == "--hang-up":
            hang_up = args.pop(0)
        elif flag == "--kill":
            kill = args.pop(0)
        elif flag == "--log":
            log = args.pop(0)
        else:
            sys.exit(__doc__)
    command = args[1:]
    if not command or not tap:
        sys.exit(__doc__)
    if "--test-emulator" not in command and "FAKE_PHONE" not in os.environ:
        sys.exit("a person is played for a fake phone or an emulator, never for a phone")
    child, terminal = pty.fork()
    if child == 0:
        # As a person's own terminal gives them: one that was started in the background would leave Ctrl-C ignored, and bash cannot trap that.
        for given in (signal.SIGINT, signal.SIGQUIT, signal.SIGPIPE):
            signal.signal(given, signal.SIG_DFL)
        os.execvp(command[0], command)
    out = open(log, "wb") if log else sys.stdout.buffer
    text = ""
    left = list(answers)
    ended = False

    def type_line(words):
        time.sleep(pause)
        os.write(terminal, (words + "\n").encode())

    while not ended:
        ready, _, _ = select.select([terminal], [], [], 1)
        if ready:
            try:
                data = os.read(terminal, 65536)
            except OSError:
                data = b""
            ended = not data
            out.write(data)
            out.flush()
            text += data.decode("utf-8", "replace")
        while True:
            asked = re.search(r">>> ([^\r\n]*)[\r\n]", text)
            if not asked:
                break
            text = text[asked.end():]
            words = asked.group(1)
            if interrupt and interrupt in words:
                interrupt = None
                time.sleep(0.3)
                os.write(terminal, b"\x03")
            elif hang_up and hang_up in words or kill and kill in words:
                time.sleep(0.3)
                if kill:
                    os.kill(child, signal.SIGKILL)
                os.close(terminal)
                ended = True
                break
            elif words.startswith("TYPE here"):
                type_line("here")
            elif "TYPE y OR n" in words:
                type_line(left.pop(0))
                left = left or list(answers)
            elif words.startswith("TAP "):
                if tapping:
                    time.sleep(pause)
                    subprocess.Popen(tap, shell=True, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            else:
                type_line("")
    status = os.waitpid(child, 0)[1]
    return 128 + os.WTERMSIG(status) if os.WIFSIGNALED(status) else os.WEXITSTATUS(status)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
