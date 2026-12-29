import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { FolderKey, MARKER } from '../src/format.mjs';
import { FolderSync } from '../src/sync.mjs';

// What the tests of the sync work on.
const roots = [];
test.after(() => roots.forEach((r) => fs.rmSync(r, { recursive: true, force: true })));

/** A computer, and the phone seen through the folder the Murena client syncs. */
export function setup(files = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'lilypad-bridge-'));
  roots.push(root);
  const murena = path.join(root, 'Murena');
  const locked = path.join(murena, 'Notes', 'Private');
  const plain = path.join(root, 'plain');
  const secret = crypto.randomBytes(32);
  const w = {
    root, murena, locked, plain, key: new FolderKey(secret), secret,
    at: (rel) => path.join(locked, ...rel.split('/').map((n) => w.key.sealName(n))),
    phone(rel, text) {
      fs.mkdirSync(path.dirname(w.at(rel)), { recursive: true });
      fs.writeFileSync(w.at(rel), w.key.seal(Buffer.from(text)));
    },
    phoneDeletes: (rel) => fs.rmSync(w.at(rel)),
    edit(rel, text) {
      const file = path.join(plain, rel);
      fs.mkdirSync(path.dirname(file), { recursive: true });
      fs.writeFileSync(file, text);
    },
    mark: () => fs.writeFileSync(path.join(locked, MARKER), JSON.stringify({ v: 1, id: w.key.id })),
    sync: (o = {}) => new FolderSync({ murena, notes: 'Notes', folder: 'Private', key: secret, plain, state: path.join(root, 'state'), settleMs: 0, ...o }),
    run: (o) => w.sync().run(o),
    onPhone: () => tree(locked, (n) => w.key.openName(n), (d) => w.key.open(d)),
    onComputer: () => tree(plain, (n) => n, (d) => d),
    trash: () => (fs.existsSync(path.join(murena, 'LilyPad', 'trash')) ? fs.readdirSync(path.join(murena, 'LilyPad', 'trash'), { recursive: true, withFileTypes: true }).filter((e) => e.isFile()) : []),
  };
  fs.mkdirSync(locked, { recursive: true });
  w.mark();
  for (const [rel, text] of Object.entries(files)) w.phone(rel, text);
  return w;
}

function tree(dir, name, data, rel = '', out = {}) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (e.name === MARKER) continue;
    const n = name(e.name);
    if (n === null) continue;
    if (e.isDirectory()) tree(path.join(dir, e.name), name, data, `${rel}${n}/`, out);
    else out[rel + n] = data(fs.readFileSync(path.join(dir, e.name))).toString();
  }
  return out;
}
