import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { FolderKey, MARKER } from '../src/format.mjs';
import { FolderSync } from '../src/sync.mjs';
import { setup } from './world.mjs';

const both = (w, files) => {
  assert.deepEqual(w.onPhone(), files);
  assert.deepEqual(w.onComputer(), files);
};
const quiet = (w) => {
  const r = w.run();
  assert.deepEqual([r.up, r.down, r.trashed, r.conflicts.length, r.waiting], [0, 0, 0, 0, 0]);
};

test('the plain copy is made, and changes go both ways', () => {
  const w = setup({ 'a.md': 'a\n', 'sub/deep/été.md': 'summer\n' });
  assert.equal(w.run().down, 2);
  both(w, { 'a.md': 'a\n', 'sub/deep/été.md': 'summer\n' });
  quiet(w);
  w.edit('a.md', 'a, edited\n');
  w.edit('new/b.md', 'b\n');
  w.phone('sub/deep/été.md', 'autumn\n');
  w.phone('c.md', 'c\n');
  w.run();
  both(w, { 'a.md': 'a, edited\n', 'new/b.md': 'b\n', 'sub/deep/été.md': 'autumn\n', 'c.md': 'c\n' });
  quiet(w);
  for (const f of fs.readdirSync(w.locked, { recursive: true })) assert.ok(!/a\.md|new|sub/.test(f), f);
});

test('what is deleted goes to the trash, never for good', () => {
  const w = setup({ 'a.md': 'a', 'sub/b.md': 'b', 'c.md': 'c' });
  w.run();
  fs.rmSync(path.join(w.plain, 'sub'), { recursive: true });
  w.phoneDeletes('c.md');
  w.run();
  both(w, { 'a.md': 'a' });
  assert.equal(w.trash().length, 1);
  assert.equal(fs.existsSync(w.at('sub')), false, 'the emptied folder went');
  const kept = fs.readdirSync(path.join(w.root, 'state', 'removed'), { recursive: true });
  assert.ok(kept.some((f) => f.endsWith('c.md')));
  quiet(w);
});

test('deleted on one side and changed on the other: the change wins', () => {
  const w = setup({ 'a.md': 'a', 'b.md': 'b' });
  w.run();
  w.phoneDeletes('a.md');
  w.edit('a.md', 'a2');
  fs.rmSync(path.join(w.plain, 'b.md'));
  w.phone('b.md', 'b2');
  w.run();
  both(w, { 'a.md': 'a2', 'b.md': 'b2' });
});

test('both sides changed: merged, or both kept', () => {
  const w = setup({ 'a.md': '1\n2\n3\n', 'b.md': 'x\n', 'pic.png': 'old' });
  w.run();
  w.phone('a.md', 'one\n2\n3\n');
  w.edit('a.md', '1\n2\nthree\n');
  w.phone('b.md', 'phone\n');
  w.edit('b.md', 'computer\n');
  w.phone('pic.png', 'phone');
  w.edit('pic.png', 'computer');
  const r = w.sync({ now: () => Date.parse('2027-01-02T10:00:00Z') }).run();
  assert.equal(r.conflicts.length, 2);
  both(w, {
    'a.md': 'one\n2\nthree\n', 'b.md': 'phone\n', 'b (conflict 2027-01-02).md': 'computer\n',
    'pic.png': 'phone', 'pic (conflict 2027-01-02).png': 'computer',
  });
  quiet(w);
});

test('the same new file on both sides is one; two different ones are both kept', () => {
  const w = setup({ 'a.md': 'same' });
  w.edit('a.md', 'same');
  w.edit('b.md', 'mine');
  w.phone('b.md', 'theirs');
  w.run();
  assert.equal(Object.keys(w.onPhone()).length, 3);
  assert.deepEqual(w.onPhone(), w.onComputer());
});

test('many deletions are asked about', () => {
  const files = Object.fromEntries(Array.from({ length: 10 }, (_, i) => [`n${i}.md`, `${i}`]));
  const w = setup(files);
  w.run();
  for (const i of [1, 2, 3]) fs.rmSync(path.join(w.plain, `n${i}.md`));
  w.edit('n5.md', 'edited');
  assert.equal(w.run().stopped, 3);
  assert.deepEqual(w.onPhone(), files, 'nothing was done');
  assert.equal(w.run({ allow: true }).trashed, 3);
  assert.equal(Object.keys(w.onPhone()).length, 7);
  assert.equal(w.onPhone()['n5.md'], 'edited');
});

test('a side that is not there empties nothing', () => {
  const w = setup({ 'a.md': 'a' });
  w.run();
  fs.renameSync(w.plain, `${w.plain}-moved`);
  assert.throws(() => w.run(), /not there/);
  fs.renameSync(`${w.plain}-moved`, w.plain);
  fs.renameSync(w.locked, `${w.locked}-moved`);
  assert.throws(() => w.run(), /not there/);
  fs.renameSync(`${w.locked}-moved`, w.locked);
  fs.writeFileSync(path.join(w.locked, MARKER), JSON.stringify({ v: 1, id: 'other' }));
  assert.throws(() => w.run(), /another key/);
  w.mark();
  both(w, { 'a.md': 'a' });
});

test('what cannot be read is left alone, on both sides', () => {
  const w = setup({ 'a.md': 'a', 'b.md': 'b' });
  w.run();
  // Half downloaded.
  fs.writeFileSync(w.at('a.md'), w.key.seal(Buffer.from('a much longer text')).subarray(0, 25));
  fs.writeFileSync(path.join(w.locked, new FolderKey(crypto.randomBytes(32)).sealName('x.md')), 'x');
  w.edit('.obsidian/app.json', '{}');
  w.edit('~$b.md', 'lock');
  const r = w.run();
  assert.deepEqual([r.waiting, r.foreign, r.trashed, r.up, r.down], [1, 1, 0, 0, 0]);
  assert.equal(fs.readFileSync(path.join(w.plain, 'a.md'), 'utf8'), 'a');
  w.phone('a.md', 'a much longer text');
  w.run();
  assert.equal(fs.readFileSync(path.join(w.plain, 'a.md'), 'utf8'), 'a much longer text');
});

test('names a computer cannot hold are left on the phone', () => {
  const w = setup({ 'what: why?.md': 'x', 'con.md': 'x', 'ok.md': 'x', 'dir./in.md': 'x' });
  const r = w.run();
  assert.equal(r.skipped.length, 3);
  assert.deepEqual(w.onComputer(), { 'ok.md': 'x' });
  assert.equal(Object.keys(w.onPhone()).length, 4);
  w.edit(`${'n'.repeat(175)}.md`, 'too long');
  assert.equal(w.run().skipped.length, 4);
  assert.equal(Object.keys(w.onPhone()).length, 4);
});

test('a file still being written waits', () => {
  const w = setup({ 'a.md': 'a' });
  w.run();
  w.edit('a.md', 'half');
  assert.equal(w.sync({ settleMs: 60_000 }).run().waiting, 1);
  // File times are finer than the clock: just written, it can look newer than now.
  assert.equal(w.sync({ settleMs: 60_000, now: () => Math.floor(fs.statSync(w.at('a.md')).mtimeMs) - 1 }).run().waiting, 1);
  assert.equal(w.onPhone()['a.md'], 'a');
  w.run();
  assert.equal(w.onPhone()['a.md'], 'half');
});

test('locked again with a new key: nothing looks deleted while the files come', () => {
  const w = setup({ 'a.md': 'a', 'b.md': 'b' });
  w.run();
  fs.rmSync(w.locked, { recursive: true });
  fs.mkdirSync(w.locked);
  w.secret = crypto.randomBytes(32);
  w.key = new FolderKey(w.secret);
  w.mark();
  w.phone('a.md', 'a');
  const s = () => new FolderSync({ murena: w.murena, notes: 'Notes', folder: 'Private', key: w.secret, plain: w.plain, state: path.join(w.root, 'state'), settleMs: 0 });
  s().run();
  both(w, { 'a.md': 'a', 'b.md': 'b' });
  fs.rmSync(path.join(w.plain, 'b.md'));
  s().run();
  both(w, { 'a.md': 'a' });
});

test('a file deleted twice within a second keeps its name in the trash, dated as the phone reads it', () => {
  const w = setup();
  const now = () => new Date(2026, 11, 29, 22, 5, 7).getTime(); // local time
  for (const text of ['one', 'two', 'three']) {
    w.phone('a.md', text);
    w.sync({ now }).run();
    fs.rmSync(path.join(w.plain, 'a.md'));
    w.sync({ now }).run({ allow: true });
  }
  const trash = path.join(w.murena, 'LilyPad', 'trash');
  assert.deepEqual(fs.readdirSync(trash).sort(), ['20261229-220507', '20261229-220508', '20261229-220509']);
  const texts = fs.readdirSync(trash).sort().map((s) => w.key.open(fs.readFileSync(path.join(trash, s, 'Notes', 'Private', w.key.sealName('a.md')))).toString());
  assert.deepEqual(texts, ['one', 'two', 'three']);
});
