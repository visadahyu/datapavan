#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""The lab's own server for BH7's connection fixtures (lab/own-connection/fixture): the other end of each connection they
keep, and the truth the check compares the engine's view with.

    lab/own-connection/server.py --port P --pem FILE --log FILE [--bind ADDRESS]
    lab/own-connection/server.py --self-test

TLS 1.3 alone, with the throwaway certificate the fixtures' build made (--pem: its key and certificate), which the
fixtures pin. Each request is a GET whose path says what the connection is for, `role` and `conn` naming the app and its
connection's number, and `at` the device's clock in milliseconds, so that the two clocks can be compared:

    /ws      a WebSocket (RFC 6455). A ping is answered by its pong, an empty text by an empty text, {"beat":"N"} by
             {"ok":"N"}. drop=S: the server ends the connection after S seconds; quiet=S: it ends it once nothing came for
             S seconds, as servers do; push=1: it sends a message of its own now and then, which the app answers; says=A.B.C:
             it does so A, B and C seconds after the connection opened; pings=S: a ping each S seconds, which the app answers;
             ticks=S: a message each S seconds, which the app does not answer
    /get     size=N: a body of N made-up bytes; idle=S: the connection is ended once nothing was asked for S seconds, 0
             for never; wait=S: the answer comes S seconds late. Any number of requests on one connection
    /down    pace=N: a body with no end, N bytes a second

FILE gets a line of JSON for each event: `t` (this computer's clock, in milliseconds), `role`, `conn`, and `what`: open
(the request read, with the device's `at`), beat (a frame of the app's, with its kind and its payload's bytes), push, tick, get,
or closed (with `why` and, for a body with no end, `sent`); and `in` and `out`, the bytes TCP has brought from the app on the
connection and those the app's side has acknowledged so far, TLS's among them, as Linux counts them. No address is kept. It listens on 127.0.0.1 by default, which
the emulator reaches as 10.0.2.2; for the lab's phone, --bind names the lab's computer's address on the phone's network.
"""
import argparse
import asyncio
import base64
import contextlib
import hashlib
import json
import os
import pathlib
import random
import signal
import socket
import ssl
import struct
import subprocess
import sys
import tempfile
import time
import urllib.parse

GUID = b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
TEXT, CLOSE, PING, PONG = 1, 8, 9, 10
KINDS = {TEXT: "text", PING: "ping", PONG: "pong"}
BLOCK = random.Random(7).randbytes(64 * 1024)


def frame(opcode, payload):
    """A server's frame: whole, with no mask (RFC 6455, 5.1)."""
    size = len(payload)
    head = bytes([0x80 | opcode]) + (bytes([size]) if size < 126 else b"\x7e" + size.to_bytes(2, "big"))
    return head + payload


async def read_frame(reader):
    """The app's next frame, (opcode, payload); the fixture sends none longer than 65,535 bytes and none in parts."""
    first, second = await reader.readexactly(2)
    size = second & 0x7F
    if size == 126:
        size = int.from_bytes(await reader.readexactly(2), "big")
    if not first & 0x80 or not second & 0x80 or size == 127:
        raise ValueError("a frame in parts, with no mask, or too long")
    mask = await reader.readexactly(4)
    payload = await reader.readexactly(size)
    return first & 0x0F, bytes(b ^ mask[i % 4] for i, b in enumerate(payload))


def clock():
    """This computer's clock, in milliseconds; in lab/own-connection/test-run.sh the made-up device's, from the file it names."""
    made_up = os.environ.get("OWN_CONNECTION_CLOCK")
    return int(pathlib.Path(made_up).read_text(encoding="ascii")) if made_up else int(time.time() * 1000)


def carried(writer):
    """What TCP brought from the app and what its side acknowledged: Linux's tcpi_bytes_received and tcpi_bytes_acked (tcp_info,
    since 4.1), the second without the opening's own number."""
    sock = writer.get_extra_info("socket")
    try:
        info = sock.getsockopt(socket.IPPROTO_TCP, socket.TCP_INFO, 136)
        acked, received = struct.unpack_from("=QQ", info, 120)
    except (OSError, AttributeError, struct.error):
        return {}
    return {"in": received, "out": max(0, acked - 1)}


class Server:
    def __init__(self, log, seed=7):
        self.log, self.random, self.serving = log, random.Random(seed), set()

    def note(self, ask, what, writer=None, **more):
        line = {"t": clock(), "role": ask.get("role", "-"), "conn": int(ask.get("conn", 0)), "what": what} | (carried(writer) if writer else {})
        self.log.write(json.dumps(line | more) + "\n")
        self.log.flush()

    async def serve(self, reader, writer):
        ask, why, first = {}, "asked-nothing", True
        self.serving.add(asyncio.current_task())
        try:
            while True:
                limit = float(ask.get("idle", 0)) or None
                try:
                    head = await asyncio.wait_for(reader.readuntil(b"\r\n\r\n"), limit if not first else 30)
                except asyncio.TimeoutError:
                    why = "idle"
                    break
                except asyncio.IncompleteReadError:
                    why = "app-closed"
                    break
                lines = head.decode("latin-1").split("\r\n")
                url = urllib.parse.urlsplit(lines[0].split(" ")[1])
                ask = dict(urllib.parse.parse_qsl(url.query))
                if first:
                    self.note(ask, "open", writer, path=url.path, at=int(ask.get("at", 0)))
                    first = False
                if url.path == "/ws":
                    fields = {k.lower(): v.strip() for k, _, v in (line.partition(":") for line in lines[1:])}
                    why = await self.websocket(reader, writer, ask, fields.get("sec-websocket-key", ""))
                    break
                if url.path == "/down":
                    why = await self.down(writer, ask)
                    break
                if url.path != "/get":
                    why = "no-such-path"
                    break
                size = int(ask.get("size", 0))
                if int(ask.get("wait", 0)):
                    self.note(ask, "asked", writer)
                    await asyncio.sleep(int(ask["wait"]))
                writer.write(f"HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {size}\r\n\r\n".encode())
                while size > 0:
                    writer.write(BLOCK[: min(size, len(BLOCK))])
                    size -= len(BLOCK)
                    await writer.drain()
                self.note(ask, "get", writer, size=int(ask.get("size", 0)))
        except (OSError, ssl.SSLError, ValueError, IndexError, asyncio.LimitOverrunError) as e:
            why = f"broken:{type(e).__name__}"
        except asyncio.CancelledError:
            why = "server-stopped"
            raise
        finally:
            if not first:
                self.note(ask, "closed", writer, why=why.split("|")[0], **({"sent": int(why.split("|")[1])} if "|" in why else {}))
            self.serving.discard(asyncio.current_task())
            writer.close()
            with contextlib.suppress(OSError, ssl.SSLError, asyncio.TimeoutError):
                await asyncio.wait_for(writer.wait_closed(), 5)

    async def down(self, writer, ask):
        pace, sent, begun = int(ask["pace"]), 0, time.monotonic()
        writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n\r\n")
        try:
            while True:
                writer.write(BLOCK[: min(pace, len(BLOCK))])
                sent += min(pace, len(BLOCK))
                await asyncio.wait_for(writer.drain(), 120)
                await asyncio.sleep(max(0.0, sent / pace - (time.monotonic() - begun)))
        except asyncio.TimeoutError:
            return f"stalled|{sent}"
        except OSError:
            return f"app-closed|{sent}"

    async def websocket(self, reader, writer, ask, key):
        accept = base64.b64encode(hashlib.sha1(key.encode() + GUID).digest()).decode()
        writer.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                      f"Sec-WebSocket-Accept: {accept}\r\n\r\n").encode())
        now = time.monotonic
        ends = now() + float(ask["drop"]) if "drop" in ask else float("inf")
        quiet = float(ask.get("quiet", 0)) or float("inf")
        opened, pushed, heard = now(), 0, now()
        ticks, pings = float(ask.get("ticks", 0)), float(ask.get("pings", 0))
        beat, ticked = opened + (ticks or pings or float("inf")), 0
        says = [opened + int(s) for s in ask["says"].split(".")] if "says" in ask else None

        def after(at):
            """When the server speaks next."""
            if says is not None:
                return says.pop(0) if says else float("inf")
            return at + self.random.uniform(40, 400) if ask.get("push") == "1" else float("inf")

        next_push = after(opened)
        reading = asyncio.ensure_future(read_frame(reader))
        try:
            while True:
                until = min(ends, next_push, heard + quiet, beat)
                done, _ = await asyncio.wait({reading}, timeout=None if until == float("inf") else max(0.0, until - now()))
                if done:
                    try:
                        opcode, payload = reading.result()
                    except asyncio.IncompleteReadError:
                        return "app-closed"
                    heard = now()
                    if opcode == CLOSE:
                        return "app-closed"
                    self.note(ask, "beat", writer, kind=KINDS.get(opcode, str(opcode)), size=len(payload))
                    if opcode == PING:
                        writer.write(frame(PONG, payload))
                    elif opcode == TEXT and not payload:
                        writer.write(frame(TEXT, b""))
                    elif opcode == TEXT and payload.startswith(b'{"beat"'):
                        writer.write(frame(TEXT, payload.replace(b"beat", b"ok")))
                    reading = asyncio.ensure_future(read_frame(reader))
                elif now() >= ends:
                    return "dropped"
                elif now() >= heard + quiet:
                    return "quiet"
                elif now() >= beat:
                    ticked += 1
                    writer.write(frame(TEXT, f'{{"tick":"{ticked:06d}"}}'.encode()) if ticks else frame(PING, b""))
                    self.note(ask, "tick" if ticks else "push", writer, n=ticked)
                    beat += ticks or pings
                elif now() >= next_push:
                    pushed += 1
                    writer.write(frame(TEXT, f'{{"msg":"{pushed:06d}","text":"made up by the lab"}}'.encode()))
                    self.note(ask, "push", writer, n=pushed)
                    next_push = after(now())
        finally:
            reading.cancel()
            with contextlib.suppress(BaseException):
                await reading


def context(pem):
    made = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    made.minimum_version = ssl.TLSVersion.TLSv1_3
    made.load_cert_chain(pem)
    return made


async def listen(port, bind, pem, log, ready=None, stop=None, seed=7):
    server = Server(log, seed)
    listening = await asyncio.start_server(server.serve, bind, port, ssl=context(pem), limit=1 << 17)
    if ready:
        ready(listening.sockets[0].getsockname()[1])
    await stop.wait()
    # Not waited for: Python 3.12 and later wait there for every open connection to end, and the lab's do not end by
    # themselves. Each is cancelled and says so while the log is still open.
    listening.close()
    serving = list(server.serving)
    for task in serving:
        task.cancel()
    await asyncio.gather(*serving, return_exceptions=True)


# --- The self-test ----------------------------------------------------------------------------------------------------

def masked(opcode, payload):
    mask = os.urandom(4)
    return bytes([0x80 | opcode, 0x80 | len(payload)]) + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(payload))


async def tests(folder):
    pem = folder / "server.pem"
    subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes", "-days", "1",
                    "-subj", "/CN=a lab test", "-keyout", folder / "key", "-out", folder / "crt"], check=True, capture_output=True)
    pem.write_bytes((folder / "key").read_bytes() + (folder / "crt").read_bytes())
    client, stop, port = ssl.create_default_context(cafile=folder / "crt"), asyncio.Event(), asyncio.get_running_loop().create_future()
    client.check_hostname = False
    with open(folder / "log", "w", encoding="utf-8") as log:
        running = asyncio.create_task(listen(0, "127.0.0.1", pem, log, port.set_result, stop))
        at = await port

        async def connect(path):
            reader, writer = await asyncio.open_connection("127.0.0.1", at, ssl=client, server_hostname="x.bh7.invalid")
            writer.write(f"GET {path} HTTP/1.1\r\nHost: x\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n".encode())
            return reader, writer, (await reader.readuntil(b"\r\n\r\n")).decode()

        reader, writer, head = await connect("/ws?role=a&conn=1&at=5&quiet=3")
        # RFC 6455's own example of a key and its answer.
        assert "101" in head and "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=" in head, head
        for sent, back in (((PING, b""), b"\x8a\x00"), ((TEXT, b""), b"\x81\x00"), ((TEXT, b'{"beat":"000017"}'), b'\x81\x0f{"ok":"000017"}')):
            writer.write(masked(*sent))
            assert await asyncio.wait_for(reader.readexactly(len(back)), 30) == back, sent
        assert await asyncio.wait_for(reader.read(), 30) == b"", "a quiet connection was not ended"
        reader, writer, _ = await connect("/ws?role=b&conn=1&at=5&drop=0.3")
        assert await asyncio.wait_for(reader.read(), 30) == b"", "the connection was not dropped"
        reader, writer, _ = await connect("/ws?role=c&conn=2&at=5")
        writer.write(masked(CLOSE, b""))
        assert await asyncio.wait_for(reader.read(), 30) == b""
        reader, writer, _ = await connect("/ws?role=g&conn=1&at=5&says=1.2")
        begun = time.monotonic()
        for n, by in ((b"000001", 1), (b"000002", 2)):
            assert n in await asyncio.wait_for(reader.readuntil(b"}"), 30) and time.monotonic() - begun > by - 0.2, "before its time"
        writer.close()
        reader, writer, _ = await connect("/ws?role=h&conn=1&at=5&ticks=1")
        assert b'{"tick":"000002"}' in await asyncio.wait_for(reader.readuntil(b'000002"}'), 30)
        writer.close()
        reader, writer, _ = await connect("/ws?role=i&conn=1&at=5&pings=1")
        assert await asyncio.wait_for(reader.readexactly(2), 30) == b"\x89\x00", "no ping of the server's"
        writer.write(masked(PONG, b""))
        assert await asyncio.wait_for(reader.readexactly(2), 30) == b"\x89\x00"
        writer.close()
        reader, writer, _ = await connect("/get?role=j&conn=1&at=5&size=3&wait=1")
        writer.close()
        reader, writer, head = await connect("/get?role=d&conn=1&at=5&size=100000&idle=3")
        assert "Content-Length: 100000" in head and len(await reader.readexactly(100000)) == 100000
        writer.write(b"GET /get?role=d&conn=1&at=6&size=3&idle=3 HTTP/1.1\r\n\r\n")
        assert (await asyncio.wait_for(reader.read(), 30)).endswith(b"\r\n\r\n" + BLOCK[:3]), "the second answer, then the idle end"
        reader, writer, _ = await connect("/down?role=e&conn=1&at=5&pace=20000")
        begun = time.monotonic()
        await reader.readexactly(30000)
        assert time.monotonic() - begun > 0.4, "the pace was not kept"
        writer.close()
        for _ in range(600):
            if '"role": "e", "conn": 1, "what": "closed"' in (folder / "log").read_text(encoding="utf-8"):
                break
            await asyncio.sleep(0.1)
        # Open when the server stops: it must not hold the stop back.
        await connect("/ws?role=f&conn=1&at=5")
        stop.set()
        await asyncio.wait_for(running, 30)
    lines = [json.loads(line) for line in (folder / "log").read_text(encoding="utf-8").splitlines()]
    found = [(r["role"], r["what"], r.get("kind", r.get("why"))) for r in lines]
    for want in (("a", "open", None), ("a", "beat", "ping"), ("a", "beat", "text"), ("a", "closed", "quiet"), ("b", "closed", "dropped"),
                 ("c", "closed", "app-closed"), ("d", "closed", "idle"), ("e", "closed", "app-closed"), ("f", "closed", "server-stopped")):
        assert want in found, (want, found)
    # What the kernel says it carried: the request and the answer, with TLS's own, and more as more is asked.
    asks = [(r["in"], r["out"]) for r in lines if r["role"] == "d" and r["what"] in ("open", "get", "closed")]
    assert asks[0][0] > 80 and asks == sorted(asks) and 100_000 < asks[-1][1] < 104_000, asks
    waited = [r["t"] for r in lines if r["role"] == "j" and r["what"] in ("asked", "get")]
    assert len(waited) == 2 and waited[1] - waited[0] >= 900, waited
    assert [r["what"] for r in lines if r["role"] == "i"][:3] == ["open", "push", "beat"] and [r["what"] for r in lines if r["role"] == "h"][:3] == ["open", "tick", "tick"], lines
    assert [r["size"] for r in lines if r["what"] == "get" and r["role"] == "d"] == [100000, 3] and all(r["at"] == 5 for r in lines if r["what"] == "open"), lines


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int)
    parser.add_argument("--pem")
    parser.add_argument("--log")
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--seed", type=int, default=7, help="of the times at which push=1 sends its messages")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        with tempfile.TemporaryDirectory() as folder:
            asyncio.run(tests(pathlib.Path(folder)))
        print("== lab/own-connection/server.py's self-test passed")
        return 0
    if args.port is None or not args.pem or not args.log:
        parser.error("--port, --pem and --log are needed")

    async def run():
        stop = asyncio.Event()
        for sign in (signal.SIGTERM, signal.SIGINT):
            asyncio.get_running_loop().add_signal_handler(sign, stop.set)
        with open(args.log, "a", encoding="utf-8") as log:
            await listen(args.port, args.bind, args.pem, log,
                         lambda port: print(f"the connection server listens on port {port}", flush=True), stop, args.seed)

    asyncio.run(run())
    return 0


if __name__ == "__main__":
    sys.exit(main())
