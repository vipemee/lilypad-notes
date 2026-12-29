import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { Bridge, overlap } from '../src/bridge.mjs';
import { b64u, hmac, link, unb64u } from '../src/format.mjs';
import { texts } from '../electron/texts.mjs';
import { setup } from './world.mjs';

/** As the phone does it (Computer.seal). */
function phoneSays(w, pairing, what) {
  const [, id, k, s] = /id=(\w+)&k=([\w-]+)&s=([\w-]+)/.exec(link(pairing));
  const ecdh = crypto.createECDH('prime256v1');
  const epk = ecdh.generateKeys();
  const pk = unb64u(k);
  const key = hmac(hmac(unb64u(s), ecdh.computeSecret(pk)), 'lilypad bridge keys', epk, pk, Buffer.from([1]));
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv).setAAD(Buffer.from(`lilypad bridge ${id}`));
  const ct = Buffer.concat([iv, c.update(JSON.stringify(what)), c.final(), c.getAuthTag()]);
  const dir = path.join(w.murena, 'LilyPad', 'bridges');
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(path.join(dir, `${id}.json`), JSON.stringify({ v: 1, epk: b64u(epk), ct: b64u(ct) }));
}

function start(files) {
  const w = setup(files);
  let kept = null;
  const secrets = { read: () => structuredClone(kept), write: (o) => { kept = structuredClone(o); } };
  const make = () => new Bridge({ dir: path.join(w.root, 'app'), secrets, name: 'PC', sync: { settleMs: 0 } });
  return { w, make, kept: () => kept, copies: path.join(w.root, 'copies') };
}

const folders = (w) => ({ notes: 'Notes', folders: { Private: { id: w.key.id, key: b64u(w.secret) } } });

test('from the first start to the plain copy, and back', async () => {
  const { w, make, kept, copies } = start({ 'a.md': 'a' });
  let b = make();
  b.round();
  assert.equal(b.setMurena(w.root), 'noLilypad');
  fs.mkdirSync(path.join(w.murena, 'LilyPad'));
  assert.equal(b.setMurena(w.murena), null);
  assert.equal(b.setPlain(path.join(w.murena, 'copy')), 'overlap');
  assert.equal(b.setPlain(w.locked), 'overlap');
  assert.equal(b.setPlain(path.join(w.root)), 'overlap');
  fs.mkdirSync(path.join(w.root, 'full'));
  fs.writeFileSync(path.join(w.root, 'full', 'x'), 'x');
  assert.equal(b.setPlain(path.join(w.root, 'full')), 'notEmpty');
  assert.equal(b.setPlain(copies), null);
  const shown = b.startPairing();
  b.round();
  assert.equal(b.state().paired, false);

  phoneSays(w, b.pairing, folders(w));
  b = make(); // started again in between
  assert.deepEqual(b.startPairing(), shown, 'the same code');
  b.round();
  assert.equal(b.state().paired, true);
  assert.equal(fs.readFileSync(path.join(copies, 'Private', 'a.md'), 'utf8'), 'a');
  fs.writeFileSync(path.join(copies, 'Private', 'b.md'), 'b');
  b.round();
  assert.equal(w.onPhone()['b.md'], 'b');
  assert.equal(b.unsent(), false);
  assert.ok(!fs.readFileSync(path.join(w.root, 'app', 'settings.json'), 'utf8').includes(b64u(w.secret)), 'the keys are only in the key store');

  // A message that is not whole changes nothing.
  const file = path.join(w.murena, 'LilyPad', 'bridges', `${b.pairing.id}.json`);
  const whole = fs.readFileSync(file);
  fs.writeFileSync(file, whole.subarray(0, 40));
  b.round();
  assert.equal(b.state().paired, true);

  phoneSays(w, b.pairing, { unpaired: true });
  b.round();
  assert.deepEqual([b.state().paired, b.state().unpaired, kept()], [false, true, null]);
  assert.equal(b.unsent(), true, 'cannot be known without the keys');
  fs.mkdirSync(path.join(copies, 'mine'));
  const gone = [];
  await b.removePlain((d) => { gone.push(path.basename(d)); fs.rmSync(d, { recursive: true }); });
  assert.deepEqual(gone, ['Private'], 'only what the program made');
  assert.ok(fs.existsSync(path.join(copies, 'mine')));
  assert.equal(Object.keys(w.onPhone()).length, 2);
});

test('a folder named by the phone cannot lead elsewhere', () => {
  const { w, make, copies } = start({ 'a.md': 'a' });
  fs.mkdirSync(path.join(w.murena, 'LilyPad'), { recursive: true });
  const b = make();
  b.setMurena(w.murena);
  b.setPlain(copies);
  b.startPairing();
  const key = folders(w).folders.Private;
  phoneSays(w, b.pairing, { notes: 'Notes', folders: { '..': key, 'a/../../b': key, '.x': key, Private: key } });
  b.round();
  assert.deepEqual(Object.keys(b.results), ['Private']);
  phoneSays(w, b.pairing, { notes: '../Notes', folders: { Private: key } });
  b.results = {};
  b.round();
  assert.deepEqual(b.results, {});
});

test('folders that hold each other', () => {
  assert.ok(overlap('/a/b', '/a/b/c') && overlap('/a/b/c', '/a/b') && overlap('/a', '/a/'));
  assert.ok(!overlap('/a/b', '/a/bc'));
});

test('every text is there in both languages', () => {
  const en = texts('en-GB');
  const fr = texts('fr-FR');
  for (const k of Object.keys(en)) assert.ok(en[k] && fr[k] && en[k] !== fr[k], k);
  const page = fs.readFileSync(new URL('../electron/index.html', import.meta.url), 'utf8');
  for (const [, k] of page.matchAll(/data-t="(\w+)"/g)) assert.ok(en[k], k);
});
