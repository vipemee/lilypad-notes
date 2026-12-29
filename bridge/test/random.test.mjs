import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { FolderSync } from '../src/sync.mjs';
import { setup } from './world.mjs';

/** Random work on both sides, cut anywhere: no text that was written is ever nowhere, and both sides agree. */
test('nothing is lost, whatever happens', () => {
  let seed = 7;
  const random = (n) => {
    seed = (seed * 1103515245 + 12345) & 0x7fffffff;
    return (seed >> 8) % n;
  };
  for (let round = 0; round < 12; round++) {
    const w = setup({ 'a.md': 'a\n', 'b.md': 'b\n', 'd/c.md': 'c\n' });
    w.run();
    let n = 0;
    for (let step = 0; step < 14; step++) {
      for (let k = 0; k <= random(3); k++) {
        const rel = ['a.md', 'b.md', 'd/c.md', 'e.md', 'd/f.png'][random(5)];
        const text = `text ${round}-${n++}.\n`;
        const what = random(5);
        if (what < 2) w.phone(rel, text);
        else if (what < 4) w.edit(rel, text);
        else if (random(2)) fs.rmSync(w.at(rel), { force: true });
        else fs.rmSync(path.join(w.plain, rel), { force: true });
      }
      const before = [...Object.values(w.onPhone()), ...Object.values(w.onComputer())];
      const s = w.sync();
      if (random(2)) {
        // The program is stopped in the middle of a change.
        let dead = false;
        const cut = ['writeLocked', 'writePlain', 'remember', 'trash', 'forget'][random(5)];
        const after = random(2);
        for (const m of ['writeLocked', 'writePlain', 'remember', 'trash', 'forget', 'save', 'keep']) {
          s[m] = (...a) => {
            if (dead) throw new Error('stopped');
            if (m === cut && !after) dead = true;
            if (dead) throw new Error('stopped');
            FolderSync.prototype[m].apply(s, a);
            if (m === cut) dead = true;
            if (dead) throw new Error('stopped');
          };
        }
      }
      try {
        s.run({ allow: true });
      } catch (e) {
        assert.equal(e.message, 'stopped');
      }
      w.run({ allow: true });
      w.run({ allow: true });
      assert.deepEqual(w.onPhone(), w.onComputer(), `round ${round} step ${step}`);
      const kept = [...Object.values(w.onPhone()), ...everything(path.join(w.root, 'state', 'removed'), (d) => d),
        ...everything(path.join(w.murena, 'LilyPad'), (d) => w.key.open(d))];
      for (const text of before) assert.ok(kept.some((k) => k.includes(text)), `lost in round ${round} step ${step}: ${text}`);
    }
  }
});

function everything(dir, open) {
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir, { recursive: true, withFileTypes: true }).filter((e) => e.isFile()).map((e) => open(fs.readFileSync(path.join(e.parentPath, e.name))).toString());
}
