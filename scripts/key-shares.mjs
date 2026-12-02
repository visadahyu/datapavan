// SPDX-License-Identifier: Apache-2.0
// Splits a signing key's bundle into three shares, any two of which recover it, and combines them again (ADR 0049,
// decision 4). It runs on the offline system, under Debian's own Node.js, on a bundle made in memory (tmpfs): the
// PKCS12 keystore, its passphrase, the certificate and a short text on how to restore. It uses no network and no
// dependency but Privy's shamir-secret-sharing, kept beside it in scripts/vendor/ as npm published it.
//
//   node scripts/key-shares.mjs split BUNDLE --key NAME --out DIRECTORY [--date YYYY-MM-DD]
//       writes DIRECTORY/NAME-share-1-of-3.txt, -2-of-3.txt and -3-of-3.txt, after combining each of the three pairs
//       in memory and comparing the result's SHA-256 with the bundle's. NAME is the key's name, such as
//       datapavan-advanced; the date is today's (UTC) unless given. BUNDLE must be in memory (tmpfs).
//   node scripts/key-shares.mjs combine SHARE SHARE [SHARE] --out FILE
//       writes the bundle to FILE, a new file only its owner can read, once the shares agree on their key, date and
//       bundle, each share's bytes match its header's hash, and the result's SHA-256 is the bundle's in the headers.
//       FILE's folder must be in memory (tmpfs).
//
// The bundle is never read from or written to a medium (decision 4): a BUNDLE, or a FILE's folder, that
// /proc/self/mounts does not place on tmpfs or ramfs is refused before anything is read or written (the review of
// 2026-12-02, K-9).
//   node scripts/key-shares.mjs check SHARE...
//       the yearly check: reads each share and compares its bytes with its header's hash. Needs no other share.
//
// The library. shamir-secret-sharing 0.0.4 from the npm registry, fetched on 2026-11-30 with the maintainer's word:
// the tarball's integrity is sha512-ui8u/cIg2j16b9on/LH3V/glL6wHdwiTo/Iajzqx0STniBvuOzl6VYUxhrow3waF0dggovJfYiBZSWfTAN4XLQ==
// (sha256 55afc13e8c2da556d4779073c3339dda77f98cbf12cccd94ce574f574eb4d152), its gitHead ab8673658aee. Its src/,
// LICENSE and package.json are the repository's at that commit, and the compiled index.js was read against src/.
// Only the files that run under Node are kept, each pinned below by its SHA-256 and checked before it is loaded. The
// library splits each byte of the secret over GF(2^8) with uniformly random coefficients, which is what keeps one
// share independent of the secret, whatever the bundle holds; it does not check what it reconstructs, so this
// script compares SHA-256 after combining. What was read of the diff from the code Cure53 audited is in ADR 0049's
// record.
//
// The share file. A plain header, then the share's bytes in base64, so that a share can also be printed:
//
//   datapavan key share
//   format: 1
//   key: datapavan-advanced
//   share: 1 of 3, any 2 of them recover the key
//   date: 2026-12-05
//   tool: scripts/key-shares.mjs, shamir-secret-sharing 0.0.4 (sha512-ui8u/…)
//   bundle-sha256: <the bundle's SHA-256>
//   share-sha256: <the share's bytes' SHA-256, for the yearly check>
//   share-bytes: <the share's length>
//   (an empty line, then the share's bytes in base64, 76 characters to a line)
//
// The share's bytes are the library's: the bundle's length plus one byte, its last byte the share's x coordinate.
//
// What bundle-sha256 costs. Shamir's scheme alone makes one share say nothing of the bundle, whatever an attacker's
// computing power. The header's SHA-256, in every share, lets whoever holds one share, or only reads its header,
// check a guess of the whole bundle offline, so one share's secrecy then rests on SHA-256 and on the bundle being
// beyond guessing: computational, not information-theoretic. The bundle holds an RSA 4096 private key, which no one
// can guess, so this costs nothing in practice; it is the price of a combine that can tell a damaged or forged
// share from the right bundle, which the library does not.

import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync, existsSync, realpathSync } from 'node:fs';
import { createRequire } from 'node:module';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const SHARES = 3;
export const THRESHOLD = 2;
export const LIBRARY = 'shamir-secret-sharing 0.0.4';
export const INTEGRITY = 'sha512-ui8u/cIg2j16b9on/LH3V/glL6wHdwiTo/Iajzqx0STniBvuOzl6VYUxhrow3waF0dggovJfYiBZSWfTAN4XLQ==';
export const TOOL = `scripts/key-shares.mjs, ${LIBRARY} (${INTEGRITY})`;
const LIBRARY_DIR = join(dirname(fileURLToPath(import.meta.url)), 'vendor', 'shamir-secret-sharing-0.0.4');
// The vendored files' SHA-256, as the tarball above holds them.
const PINNED = {
    'package.json': '29fd1b19f39ba605bfba6abc4a26ba4e3d29d4e2d297163808e813c0483db8ff',
    'index.js': '0fc3dc511ada7b393cadbddabe0cefec8852457fed16fafb21b5055a27cecff2',
    'csprng.node.js': 'efb8c2d38b027b935f27cfd749f0d98f1287beef133f70b480d913f01ed39591',
    'LICENSE': 'c8e3e7049fce8e181ae7c80fb735652a916c99614dfb022cf0d516341559086a',
};
const NAME = /^[a-z0-9][a-z0-9-]{0,63}$/;
const DATE = /^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])$/;
const HEX = /^[0-9a-f]{64}$/;

export class ShareError extends Error {}

export function sha256(bytes) {
    return createHash('sha256').update(bytes).digest('hex');
}

let library;

/** The library's split and combine, once every vendored file is the pinned one. */
export function loadLibrary() {
    if (library) return library;
    for (const [file, digest] of Object.entries(PINNED)) {
        const path = join(LIBRARY_DIR, file);
        if (!existsSync(path) || sha256(readFileSync(path)) !== digest) {
            throw new ShareError(`${path} is not the pinned ${LIBRARY} file`);
        }
    }
    // The CommonJS build: its own package.json's name and exports resolve its random source, node:crypto's.
    library = createRequire(import.meta.url)(join(LIBRARY_DIR, 'index.js'));
    return library;
}

/** One share file's text. */
export function formatShare({ key, number, date, bundleSha256, share }) {
    const body = Buffer.from(share).toString('base64').match(/.{1,76}/g).join('\n');
    return [
        'datapavan key share',
        'format: 1',
        `key: ${key}`,
        `share: ${number} of ${SHARES}, any ${THRESHOLD} of them recover the key`,
        `date: ${date}`,
        `tool: ${TOOL}`,
        `bundle-sha256: ${bundleSha256}`,
        `share-sha256: ${sha256(share)}`,
        `share-bytes: ${share.length}`,
        '',
        body,
        '',
    ].join('\n');
}

/** Reads one share file's text, and checks its bytes against its header. */
export function parseShare(text, name = 'the share') {
    const [head, body] = text.split('\n\n', 2);
    const lines = head.split('\n');
    if (lines[0] !== 'datapavan key share' || lines[1] !== 'format: 1') {
        throw new ShareError(`${name} is not a share in format 1`);
    }
    const fields = {};
    for (const line of lines.slice(2)) {
        const at = line.indexOf(': ');
        if (at < 1 || line.slice(0, at) in fields) throw new ShareError(`${name}: a header line is malformed: ${line}`);
        fields[line.slice(0, at)] = line.slice(at + 2);
    }
    const expected = ['key', 'share', 'date', 'tool', 'bundle-sha256', 'share-sha256', 'share-bytes'];
    if (Object.keys(fields).join() !== expected.join()) throw new ShareError(`${name}: the header's lines are not ${expected.join(', ')}`);
    const number = /^([1-9]) of 3, any 2 of them recover the key$/.exec(fields.share);
    if (!NAME.test(fields.key) || !number || Number(number[1]) > SHARES || !DATE.test(fields.date)
        || !HEX.test(fields['bundle-sha256']) || !HEX.test(fields['share-sha256']) || !/^[1-9][0-9]*$/.test(fields['share-bytes'])) {
        throw new ShareError(`${name}: a header value is malformed`);
    }
    if (body === undefined || !/^[A-Za-z0-9+/=\n]+$/.test(body)) throw new ShareError(`${name}: the share's bytes are missing`);
    const share = new Uint8Array(Buffer.from(body.replace(/\n/g, ''), 'base64'));
    if (share.length !== Number(fields['share-bytes']) || sha256(share) !== fields['share-sha256']) {
        throw new ShareError(`${name}: the share's bytes do not match its header (share-sha256): this share is damaged`);
    }
    return { key: fields.key, number: Number(number[1]), date: fields.date, tool: fields.tool, bundleSha256: fields['bundle-sha256'], share };
}

/** Combines parsed shares, and checks the result against the bundle's hash in their headers. */
export async function combineParsed(parsed) {
    if (parsed.length < THRESHOLD || parsed.length > SHARES) throw new ShareError(`${THRESHOLD} or ${SHARES} shares are needed, not ${parsed.length}`);
    const [first] = parsed;
    for (const other of parsed) {
        if (other.key !== first.key || other.date !== first.date || other.bundleSha256 !== first.bundleSha256) {
            throw new ShareError('the shares are not of one split: their key, date or bundle differ');
        }
    }
    if (new Set(parsed.map((p) => p.number)).size !== parsed.length) throw new ShareError('the same share is given twice');
    const bundle = await loadLibrary().combine(parsed.map((p) => new Uint8Array(p.share)));
    if (sha256(bundle) !== first.bundleSha256) {
        bundle.fill(0);
        throw new ShareError("the combined bundle's SHA-256 is not the one in the shares' headers: a share is damaged or forged");
    }
    return bundle;
}

/** Every pair of the given share texts, combined in memory and compared with the bundle's hash. */
export async function checkPairs(texts, bundleSha256) {
    const parsed = texts.map((t, i) => parseShare(t, `share ${i + 1}`));
    for (let i = 0; i < parsed.length; i++) {
        for (let j = i + 1; j < parsed.length; j++) {
            const bundle = await combineParsed([parsed[i], parsed[j]]);
            const ok = sha256(bundle) === bundleSha256;
            bundle.fill(0);
            if (!ok) throw new ShareError(`shares ${i + 1} and ${j + 1} do not recover the bundle`);
        }
    }
}

/** Splits a bundle into the three share files' texts, once every pair of them recovers it. */
export async function splitBundle(bundle, { key, date }) {
    if (!NAME.test(key)) throw new ShareError(`the key's name "${key}" is not lowercase letters, digits and hyphens`);
    if (!DATE.test(date)) throw new ShareError(`"${date}" is not a date as YYYY-MM-DD`);
    if (bundle.length < 1) throw new ShareError('the bundle is empty');
    const bundleSha256 = sha256(bundle);
    const shares = await loadLibrary().split(new Uint8Array(bundle), SHARES, THRESHOLD);
    const texts = shares.map((share, i) => formatShare({ key, number: i + 1, date, bundleSha256, share }));
    shares.forEach((s) => s.fill(0));
    await checkPairs(texts, bundleSha256);
    return { texts, bundleSha256 };
}

/** The filesystem type of the mount that holds the resolved path real, from the text of /proc/self/mounts. */
export function mountType(real, mounts) {
    let best;
    for (const line of mounts.split('\n')) {
        const [, point, type] = line.split(' ');
        if (!point || !type) continue;
        // The kernel writes a space, a tab, a newline and a backslash in a mount point as octal escapes.
        const mount = point.replace(/\\(040|011|012|134)/g, (_, code) => String.fromCharCode(parseInt(code, 8)));
        const inside = real === mount || real.startsWith(mount.endsWith('/') ? mount : `${mount}/`);
        // A later mount on the same point, or a deeper one, hides the earlier.
        if (inside && (!best || mount.length >= best.length)) best = { length: mount.length, type };
    }
    return best?.type;
}

/** Refuses path unless it is in memory: on tmpfs or ramfs, as /proc/self/mounts says. */
export function requireMemory(path, what, mounts) {
    let text = mounts;
    try {
        text ??= readFileSync('/proc/self/mounts', 'utf8');
    } catch {
        throw new ShareError(`cannot read /proc/self/mounts to see whether ${what} is in memory`);
    }
    if (!existsSync(path)) throw new ShareError(`${path} does not exist`);
    const type = mountType(realpathSync(path), text);
    if (type !== 'tmpfs' && type !== 'ramfs') {
        throw new ShareError(`${what} ${path} is on ${type ?? 'an unknown filesystem'}, not in memory (tmpfs): `
            + 'ADR 0049, decision 4, never puts the bundle unencrypted on a medium');
    }
}

function today() {
    return new Date().toISOString().slice(0, 10);
}

function option(args, name) {
    const at = args.indexOf(name);
    if (at < 0) return undefined;
    const value = args[at + 1];
    if (value === undefined || value.startsWith('--')) throw new ShareError(`${name} needs a value`);
    args.splice(at, 2);
    return value;
}

async function main(argv) {
    const [command, ...args] = argv;
    if (command === 'split') {
        const key = option(args, '--key');
        const out = option(args, '--out');
        const date = option(args, '--date') ?? today();
        if (args.length !== 1 || !key || !out) throw new ShareError('usage: key-shares.mjs split BUNDLE --key NAME --out DIRECTORY [--date YYYY-MM-DD]');
        const files = [1, 2, 3].map((n) => join(out, `${key}-share-${n}-of-${SHARES}.txt`));
        if (!existsSync(out)) throw new ShareError(`${out} does not exist`);
        for (const file of files) if (existsSync(file)) throw new ShareError(`${file} exists already`);
        requireMemory(args[0], 'the bundle');
        const bundle = readFileSync(args[0]);
        const { texts, bundleSha256 } = await splitBundle(bundle, { key, date });
        bundle.fill(0);
        texts.forEach((text, i) => writeFileSync(files[i], text, { flag: 'wx', mode: 0o600 }));
        console.log(`split ${basename(args[0])} (SHA-256 ${bundleSha256}) into ${SHARES} shares, any ${THRESHOLD} of which recover it; every pair was combined and checked:`);
        files.forEach((file) => console.log(`  ${file}`));
    } else if (command === 'combine') {
        const out = option(args, '--out');
        if (args.length < THRESHOLD || args.length > SHARES || !out) throw new ShareError('usage: key-shares.mjs combine SHARE SHARE [SHARE] --out FILE');
        requireMemory(dirname(resolve(out)), "the bundle's folder");
        const parsed = args.map((file) => parseShare(readFileSync(file, 'utf8'), file));
        const bundle = await combineParsed(parsed);
        writeFileSync(out, bundle, { flag: 'wx', mode: 0o600 });
        console.log(`combined ${parsed.length} shares of ${parsed[0].key} (${parsed[0].date}) into ${out}: SHA-256 ${parsed[0].bundleSha256}, as their headers say`);
        bundle.fill(0);
    } else if (command === 'check') {
        if (args.length < 1) throw new ShareError('usage: key-shares.mjs check SHARE...');
        for (const file of args) {
            const p = parseShare(readFileSync(file, 'utf8'), file);
            console.log(`ok: ${file}: share ${p.number} of ${SHARES} of ${p.key} (${p.date}), its bytes match its header`);
        }
    } else {
        throw new ShareError('usage: key-shares.mjs split|combine|check …');
    }
}

// Run as a command, not imported by the test: the entry's real path is this file's (a stick's folder may be a link).
if (process.argv[1] && existsSync(process.argv[1]) && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
    main(process.argv.slice(2)).catch((error) => {
        console.error(`KEY SHARES FAILED: ${error.message}`);
        process.exit(1);
    });
}
