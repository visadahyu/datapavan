// SPDX-License-Identifier: Apache-2.0
// Tests scripts/key-shares.mjs (ADR 0049, decision 4) with fixed vectors and round trips. Part of scripts/check.sh.
//
//   node scripts/key-shares-test.mjs
//
// The fixed vectors are shares that the vendored shamir-secret-sharing 0.0.4 made on 2026-11-30. Each pair of them
// must combine to the vector's secret, through the library and through this file's own interpolation over GF(2^8)
// (x^8 + x^4 + x^3 + x + 1, the field the library names), written without the library's tables, so that a change of
// the vendored code, or of its field, shows here. The round trips split random bundles and the throwaway bundle of
// a rehearsal into share files and recover them from every pair, and damaged, mixed or repeated shares must be
// refused.

import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync, rmSync, statSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import {
    loadLibrary, splitBundle, parseShare, combineParsed, formatShare, sha256, ShareError, SHARES, THRESHOLD, mountType,
    requireMemory,
} from './key-shares.mjs';

// The bundle is handled in memory only (decision 4; the review's K-9): the round trips through files run in /dev/shm,
// which is tmpfs on Linux, CI's runners included.
const MEMORY = '/dev/shm';

const SCRIPT = fileURLToPath(new URL('./key-shares.mjs', import.meta.url));
const VECTORS = [
    {
        secret: Buffer.from('Datapavan key shares, fixed vector 1'),
        shares: [
            '061b29fdf6c5d3a59bfa90989eca6a75e70b71fd37f5b3fd53d6eb4e6dbcf9b50a99efd00b',
            'bab5569419beeef69a2c189f1f08263a086f7e14f7ecaa92876844efada01fa3671d70dec7',
            '90598664a388af662e3110be7446f52eb21a883bca3a7cf7e9311cf59024c6837124ec9ccb',
        ],
    },
    {
        secret: Buffer.from(Array.from({ length: 64 }, (_, i) => (i * 37 + 11) & 255)),
        shares: [
            '8a58b96ab12cf41308726715cef1c487e379da50e301d710fbb6bb3d4418881180071922eb67f721af7694c0db11afe216e1cff31b5180367b9ccce3eff6375048',
            '6ab340e935b349aefd901b3e964cfbf9c5f1735849701db393ac4a7e5a638327f60be07040c0ca58a19bb8879bd8b51a7b3b445c8af061b40e3731d39a14fca1be',
            '51955077a2099572f9ad9f437e90ba7baf729340ace3584d2b8242bb78ee9e7d6c1ff086a6328dd3b3b7cc4e5b989b09cc4ec2b62208592991d12d830529baa9bf',
        ],
    },
];

/** Multiplication in GF(2^8) modulo x^8 + x^4 + x^3 + x + 1, bit by bit. */
function gfMul(a, b) {
    let result = 0;
    while (b) {
        if (b & 1) result ^= a;
        a <<= 1;
        if (a & 0x100) a ^= 0x11b;
        b >>= 1;
    }
    return result;
}

function gfInverse(a) {
    // a^254 is a's inverse in GF(2^8).
    let result = 1;
    for (let i = 0; i < 254; i++) result = gfMul(result, a);
    return result;
}

/** The secret two shares give, by Lagrange interpolation at 0, each byte on its own. */
function interpolate(first, second) {
    const x1 = first[first.length - 1];
    const x2 = second[second.length - 1];
    const sum = x1 ^ x2;
    // At 0: l1 = x2 / (x1 + x2), l2 = x1 / (x1 + x2); addition is XOR.
    const l1 = gfMul(x2, gfInverse(sum));
    const l2 = gfMul(x1, gfInverse(sum));
    return Buffer.from(Array.from({ length: first.length - 1 }, (_, i) => gfMul(first[i], l1) ^ gfMul(second[i], l2)));
}

const pairs = [[0, 1], [0, 2], [1, 2]];
let count = 0;

async function test(name, body) {
    await body();
    count++;
    console.log(`ok: ${name}`);
}

await test('the vendored library is the pinned one', () => {
    const { split, combine } = loadLibrary();
    assert.equal(typeof split, 'function');
    assert.equal(typeof combine, 'function');
});

await test('the fixed vectors combine from every pair, through the library and through an independent interpolation', async () => {
    const { combine } = loadLibrary();
    for (const vector of VECTORS) {
        const shares = vector.shares.map((hex) => new Uint8Array(Buffer.from(hex, 'hex')));
        for (const [i, j] of pairs) {
            assert.deepEqual(Buffer.from(await combine([shares[i], shares[j]])), vector.secret);
            assert.deepEqual(interpolate(shares[i], shares[j]), vector.secret);
        }
        assert.deepEqual(Buffer.from(await combine(shares)), vector.secret);
    }
});

await test('the library splits as the vectors say: three shares on distinct non-zero points, one byte longer', async () => {
    const { split } = loadLibrary();
    for (const length of [1, 2, 31, 32, 1000, 12345]) {
        const secret = new Uint8Array(randomBytes(length));
        const shares = await split(secret, SHARES, THRESHOLD);
        assert.equal(shares.length, 3);
        const points = shares.map((s) => s[s.length - 1]);
        assert.equal(new Set(points).size, 3);
        assert.ok(points.every((x) => x > 0));
        for (const share of shares) assert.equal(share.length, length + 1);
        for (const [i, j] of pairs) assert.deepEqual(interpolate(shares[i], shares[j]), Buffer.from(secret));
    }
});

await test('a bundle splits into share files that every pair recovers, and the files check one by one', async () => {
    for (const length of [1, 4096, 20000]) {
        const bundle = randomBytes(length);
        const { texts, bundleSha256 } = await splitBundle(bundle, { key: 'datapavan-rehearsal', date: '2026-11-30' });
        assert.equal(bundleSha256, sha256(bundle));
        const parsed = texts.map((t) => parseShare(t));
        assert.deepEqual(parsed.map((p) => p.number), [1, 2, 3]);
        for (const p of parsed) {
            assert.equal(p.key, 'datapavan-rehearsal');
            assert.equal(p.date, '2026-11-30');
            assert.equal(p.bundleSha256, bundleSha256);
            assert.match(p.tool, /^scripts\/key-shares\.mjs, shamir-secret-sharing 0\.0\.4 \(sha512-ui8u\//);
        }
        for (const [i, j] of pairs) assert.deepEqual(Buffer.from(await combineParsed([parsed[i], parsed[j]])), bundle);
        assert.deepEqual(Buffer.from(await combineParsed(parsed)), bundle);
    }
});

await test('the header is the format ADR 0049 gives', async () => {
    const { texts } = await splitBundle(Buffer.from('bundle'), { key: 'datapavan-advanced', date: '2026-12-05' });
    const lines = texts[1].split('\n');
    assert.deepEqual(lines.slice(0, 5), [
        'datapavan key share', 'format: 1', 'key: datapavan-advanced', 'share: 2 of 3, any 2 of them recover the key', 'date: 2026-12-05',
    ]);
    assert.match(lines[5], /^tool: scripts\/key-shares\.mjs, shamir-secret-sharing 0\.0\.4 \(sha512-[A-Za-z0-9+/=]{88}\)$/);
    assert.equal(lines[6], `bundle-sha256: ${sha256(Buffer.from('bundle'))}`);
    assert.match(lines[7], /^share-sha256: [0-9a-f]{64}$/);
    assert.equal(lines[8], 'share-bytes: 7');
    assert.equal(lines[9], '');
});

await test('a damaged share is refused by its own header, before any other share is read', async () => {
    const { texts } = await splitBundle(randomBytes(3000), { key: 'datapavan-rehearsal', date: '2026-11-30' });
    const [head, body] = texts[0].split('\n\n');
    const bytes = Buffer.from(body.replace(/\n/g, ''), 'base64');
    bytes[100] ^= 1;
    const damaged = `${head}\n\n${bytes.toString('base64')}\n`;
    assert.throws(() => parseShare(damaged), /damaged/);
});

await test('a forged share whose header matches its own bytes is caught by the bundle hash after combining', async () => {
    const bundle = randomBytes(500);
    const { texts } = await splitBundle(bundle, { key: 'datapavan-rehearsal', date: '2026-11-30' });
    const parsed = texts.map((t) => parseShare(t));
    const forged = new Uint8Array(parsed[0].share);
    forged[7] ^= 0x40;
    const refreshed = parseShare(formatShare({ key: parsed[0].key, number: 1, date: parsed[0].date, bundleSha256: parsed[0].bundleSha256, share: forged }));
    await assert.rejects(combineParsed([refreshed, parsed[1]]), /damaged or forged/);
});

await test('shares of two splits, the same share twice, or one share alone are refused', async () => {
    const bundle = randomBytes(256);
    const a = (await splitBundle(bundle, { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts.map((t) => parseShare(t));
    const b = (await splitBundle(randomBytes(256), { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts.map((t) => parseShare(t));
    await assert.rejects(combineParsed([a[0], b[1]]), /not of one split/);
    await assert.rejects(combineParsed([a[0], a[0]]), /twice/);
    await assert.rejects(combineParsed([a[0]]), ShareError);
    // Two splits of the same bundle on the same day agree on their headers, but their shares do not mix.
    // A share's last byte is its point, drawn at random: in about 1 of 255 runs share 1 of one split and share 2 of the other
    // stand on the same one, which the library itself refuses with other words (CI run 51081156995). A split's own shares
    // never share a point, so of its second and third at least one stands elsewhere than a[0].
    const c = (await splitBundle(bundle, { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts.map((t) => parseShare(t));
    const point = (parsed) => parsed.share[parsed.share.length - 1];
    const elsewhere = c.slice(1).find((parsed) => point(parsed) !== point(a[0]));
    await assert.rejects(combineParsed([a[0], elsewhere]), /damaged or forged/);
    const samePoint = { ...c[1], share: new Uint8Array(c[1].share) };
    samePoint.share[samePoint.share.length - 1] = point(a[0]);
    await assert.rejects(combineParsed([a[0], samePoint]), /duplicate/);
});

await test('malformed headers, names and dates are refused', async () => {
    const { texts } = await splitBundle(Buffer.from('x'), { key: 'datapavan-rehearsal', date: '2026-11-30' });
    assert.throws(() => parseShare(texts[0].replace('format: 1', 'format: 2')), /format 1/);
    assert.throws(() => parseShare(texts[0].replace('share: 1 of 3', 'share: 4 of 3')), /malformed/);
    assert.throws(() => parseShare(texts[0].replace(/^date: .*$/m, 'date: 2026-13-01')), /malformed/);
    assert.throws(() => parseShare(texts[0].replace(/^key: .*$/m, 'key: Datapavan')), /malformed/);
    assert.throws(() => parseShare(texts[0].replace(/^tool: .*\n/m, '')), /header's lines/);
    await assert.rejects(splitBundle(Buffer.from('x'), { key: '../x', date: '2026-11-30' }), /name/);
    await assert.rejects(splitBundle(Buffer.from('x'), { key: 'x', date: '30.11.2026' }), /date/);
    await assert.rejects(splitBundle(Buffer.alloc(0), { key: 'x', date: '2026-11-30' }), /empty/);
});

await test('a broken random source would show: shares are not the bundle, and two splits of one bundle differ', async () => {
    // With coefficients that were all zero, every share would be the bundle; with one coefficient for every byte, a
    // share of a bundle of zeros would repeat one value. The bounds are many standard deviations from the mean.
    const zeros = Buffer.alloc(4096);
    const first = (await splitBundle(zeros, { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts.map((t) => parseShare(t).share);
    const second = (await splitBundle(zeros, { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts.map((t) => parseShare(t).share);
    for (const share of [...first, ...second]) {
        const bytes = share.subarray(0, zeros.length);
        assert.ok(bytes.filter((b) => b === 0).length < 64, 'a share holds the bundle\'s bytes');
        assert.ok(new Set(bytes).size > 200, 'a share\'s bytes are not spread over the field');
    }
    for (let i = 0; i < SHARES; i++) {
        for (let j = 0; j < SHARES; j++) {
            assert.ok(!Buffer.from(first[i]).equals(Buffer.from(second[j])), 'two splits of one bundle gave the same share');
        }
    }
    // A random bundle too: no share's bytes are the bundle's, and few bytes agree by chance.
    const bundle = randomBytes(4096);
    for (const text of (await splitBundle(bundle, { key: 'datapavan-rehearsal', date: '2026-11-30' })).texts) {
        const bytes = parseShare(text).share.subarray(0, bundle.length);
        assert.ok(bytes.filter((b, i) => b === bundle[i]).length < 64, 'a share agrees with the bundle byte for byte');
    }
});

await test('the bundle must be in memory: mounts are read as the kernel writes them', () => {
    const mounts = [
        'proc /proc proc rw 0 0',
        '/dev/sda1 / ext4 rw 0 0',
        'tmpfs /dev/shm tmpfs rw 0 0',
        '/dev/sdb1 /dev/shm/stick vfat rw 0 0',
        'tmpfs /media/a\\040b tmpfs rw 0 0',
        '/dev/sdc1 /run ext4 rw 0 0',
        'tmpfs /run tmpfs rw 0 0',
    ].join('\n');
    assert.equal(mountType('/dev/shm/bundle.tar', mounts), 'tmpfs');
    assert.equal(mountType('/dev/shm/stick/bundle.tar', mounts), 'vfat');
    assert.equal(mountType('/dev/shmx/bundle.tar', mounts), 'ext4');
    assert.equal(mountType('/home/bundle.tar', mounts), 'ext4');
    assert.equal(mountType('/media/a b/bundle.tar', mounts), 'tmpfs');
    assert.equal(mountType('/run/bundle.tar', mounts), 'tmpfs');
    assert.throws(() => requireMemory(SCRIPT, 'the bundle', mounts), /not in memory/);
    assert.throws(() => requireMemory('/no/such/bundle', 'the bundle', mounts), /does not exist/);
});

await test('the command line refuses a bundle, or a combined bundle\'s folder, that is not in memory', () => {
    // This script's own folder is the repository's, on a disk wherever the check runs.
    const here = dirname(SCRIPT);
    const work = mkdtempSync(join(MEMORY, 'key-shares-test-'));
    try {
        const node = (...args) => spawnSync(process.execPath, [SCRIPT, ...args], { encoding: 'utf8' });
        let run = node('split', SCRIPT, '--key', 'datapavan-rehearsal', '--out', work, '--date', '2026-11-30');
        assert.notEqual(run.status, 0, 'a bundle on a disk must be refused');
        assert.match(run.stderr, /not in memory/);
        assert.deepEqual(readdirSync(work), [], 'nothing may be written for a refused bundle');
        const bundle = join(work, 'bundle.tar');
        writeFileSync(bundle, randomBytes(100), { mode: 0o600 });
        run = node('split', bundle, '--key', 'datapavan-rehearsal', '--out', work, '--date', '2026-11-30');
        assert.equal(run.status, 0, run.stderr);
        const shares = readdirSync(work).filter((f) => f.endsWith('.txt')).sort().map((f) => join(work, f));
        const out = join(here, 'key-shares-test-combined.tar');
        run = node('combine', shares[0], shares[1], '--out', out);
        assert.notEqual(run.status, 0, 'a combined bundle on a disk must be refused');
        assert.match(run.stderr, /not in memory/);
        assert.throws(() => statSync(out), 'nothing may be written for a refused folder');
    } finally {
        rmSync(work, { recursive: true, force: true });
    }
});

await test('the command line splits a throwaway bundle, checks each file and combines every pair', () => {
    const work = mkdtempSync(join(MEMORY, 'key-shares-test-'));
    try {
        const bundle = join(work, 'bundle.tar');
        writeFileSync(bundle, randomBytes(9000), { mode: 0o600 });
        const node = (...args) => spawnSync(process.execPath, [SCRIPT, ...args], { encoding: 'utf8' });
        const shares = join(work, 'shares');
        mkdirSync(shares);
        let run = node('split', bundle, '--key', 'datapavan-rehearsal', '--out', shares, '--date', '2026-11-30');
        assert.equal(run.status, 0, run.stderr);
        const files = readdirSync(shares).sort();
        assert.deepEqual(files, [1, 2, 3].map((n) => `datapavan-rehearsal-share-${n}-of-3.txt`));
        for (const file of files) assert.equal(statSync(join(shares, file)).mode & 0o777, 0o600);
        run = node('split', bundle, '--key', 'datapavan-rehearsal', '--out', shares, '--date', '2026-11-30');
        assert.notEqual(run.status, 0, 'a second split over the same files must be refused');
        run = node('check', ...files.map((f) => join(shares, f)));
        assert.equal(run.status, 0, run.stderr);
        for (const [i, j] of pairs) {
            const out = join(work, `combined-${i}-${j}`);
            run = node('combine', join(shares, files[i]), join(shares, files[j]), '--out', out);
            assert.equal(run.status, 0, run.stderr);
            assert.deepEqual(readFileSync(out), readFileSync(bundle));
            assert.equal(statSync(out).mode & 0o777, 0o600);
        }
        run = node('combine', join(shares, files[0]), join(shares, files[1]), '--out', join(work, 'combined-0-1'));
        assert.notEqual(run.status, 0, 'combining over an existing file must be refused');
    } finally {
        rmSync(work, { recursive: true, force: true });
    }
});

console.log(`key-shares-test: ${count} tests passed`);
