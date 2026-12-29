import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import test from 'node:test';
import { FolderKey, NameTooLong, b64u, code, folderKey, hmac, link, newPairing, openMessage, recoveryKey, unb64u } from '../src/format.mjs';
import { merge } from '../src/merge.mjs';

const file = new URL('./vectors.json', import.meta.url);

/** Made once, with this side's code; the phone's tests read the same file. LILYPAD_VECTORS=write makes it again. */
function makeVectors() {
  const bytes = (n, from) => Buffer.from(Array.from({ length: n }, (_, i) => (i * 7 + from) & 255));
  const master = bytes(32, 3);
  const salt = Buffer.concat([Buffer.from([0, 0, 0, 1]), bytes(12, 90)]);
  const key = new FolderKey(folderKey(master, salt));
  const pairing = { id: '00112233445566778899aabbccddeeff', name: 'Office PC', priv: b64u(bytes(32, 11)), secret: b64u(bytes(16, 200)) };
  const text = '# Diary\n\nDéjà vu, 日本 \u{1F438}\n';
  return {
    about: 'Synthetic keys, for the tests only.',
    master: b64u(master), recovery: recoveryKey(master), salt: b64u(salt), folderKey: b64u(key.key), id: key.id, unlocked: key.unlocked,
    names: Object.fromEntries(['Diary.md', 'Été à la mer.md', 'resources', 'a', '日本 \u{1F438}.md', 'n'.repeat(169)].map((n) => [n, key.sealName(n)])),
    file: { text, sealed: b64u(key.seal(Buffer.from(text))) },
    computer: { ...pairing, link: link(pairing), code: code(pairing) },
  };
}
if (process.env.LILYPAD_VECTORS === 'write') fs.writeFileSync(file, `${JSON.stringify(makeVectors(), null, 2)}\n`);
const v = JSON.parse(fs.readFileSync(file, 'utf8'));

test('the vectors are read', () => {
  const now = makeVectors();
  for (const k of ['recovery', 'folderKey', 'id', 'unlocked', 'names', 'computer']) assert.deepEqual(now[k], v[k], k);
  const key = new FolderKey(unb64u(v.folderKey));
  for (const [name, sealed] of Object.entries(v.names)) assert.equal(key.openName(sealed), name);
  assert.equal(key.open(unb64u(v.file.sealed)).toString(), v.file.text);
});

test('names and contents are authenticated', () => {
  const key = new FolderKey(crypto.randomBytes(32));
  const other = new FolderKey(crypto.randomBytes(32));
  const name = key.sealName('plan.md');
  assert.equal(other.openName(name), null);
  assert.equal(key.openName('plan.md'), null);
  assert.equal(key.openName('.lilypad'), null);
  assert.throws(() => key.sealName('n'.repeat(170)), NameTooLong);
  const data = key.seal(Buffer.from('hello'));
  for (let i = 0; i < data.length; i++) {
    const bad = Buffer.from(data);
    bad[i] ^= 1;
    assert.throws(() => key.open(bad), `byte ${i}`);
  }
  for (let n = 0; n < data.length; n++) assert.throws(() => key.open(data.subarray(0, n)));
  assert.throws(() => other.open(data));
});

/** As the phone does it (Computer.seal). */
export function phoneSays(pairing, what) {
  const [, id, k, s] = /id=(\w+)&k=([\w-]+)&s=([\w-]+)/.exec(link(pairing));
  const ecdh = crypto.createECDH('prime256v1');
  const epk = ecdh.generateKeys();
  const pk = unb64u(k);
  const key = hmac(hmac(unb64u(s), ecdh.computeSecret(pk)), 'lilypad bridge keys', epk, pk, Buffer.from([1]));
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv).setAAD(Buffer.from(`lilypad bridge ${id}`));
  const ct = Buffer.concat([iv, c.update(JSON.stringify(what)), c.final(), c.getAuthTag()]);
  return Buffer.from(JSON.stringify({ v: 1, epk: b64u(epk), ct: b64u(ct) }));
}

test('only the paired computer reads the phone, and only the paired phone is believed', () => {
  const p = newPairing('Bureau & maison');
  assert.match(link(p), /^lilypad:\/\/computer\?v=1&id=[0-9a-f]{32}&k=[\w-]{87}&s=[\w-]{22}&n=Bureau%20%26%20maison$/);
  assert.match(code(p), /^\d{6}$/);
  assert.deepEqual(openMessage(p, phoneSays(p, { folders: {} })), { folders: {} });
  assert.throws(() => openMessage(newPairing('x'), phoneSays(p, {})));
  // One who knows the public key but not what the QR code showed.
  assert.throws(() => openMessage(p, phoneSays({ ...p, secret: b64u(crypto.randomBytes(16)) }, {})));
});

test('the phone wrote this one', { skip: !fs.existsSync(new URL('./phone.json', import.meta.url)) }, () => {
  const said = fs.readFileSync(new URL('./phone.json', import.meta.url));
  assert.deepEqual(openMessage(v.computer, said), { notes: 'Notes', folders: { Private: { id: v.id, key: v.folderKey } } });
});

test('lines are merged as on the phone', () => {
  assert.equal(merge('a\nb\nc\n', 'A\nb\nc\n', 'a\nb\nC\n'), 'A\nb\nC\n');
  assert.equal(merge('a\nb\n', 'a\nx\n', 'a\ny\n'), null);
  assert.equal(merge('a\nb\n', 'a\nb\nx\n', 'a\nb\ny\n'), null);
  assert.equal(merge('a\nb\n', 'a\nx\n', 'a\nx\n'), 'a\nx\n');
  assert.equal(merge('1\n2\n3\n4\n5', '1\n3\n4\n5', '1\n2\n3\n4\nfive'), '1\n3\n4\nfive');
  assert.equal(merge('', 'a', 'b'), null);
});
