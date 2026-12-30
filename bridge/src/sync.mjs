// Keeps a plain copy of one locked folder, both ways. The locked side is the folder the Murena desktop client
// syncs; the plain side is a local folder that Obsidian or another editor opens.
//
// Nothing is deleted for good: on the locked side a file goes to LilyPad/trash, as on the phone; on the plain side
// what is replaced or removed goes to a folder next to the state. What this program does not understand (a file
// not whole yet, or made with another key) is left alone, and never taken for a deletion.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { EXTENSION, FolderKey, MARKER, NameTooLong } from './format.mjs';
import { merge } from './merge.mjs';

const hash = (data) => crypto.createHash('sha256').update(data).digest('hex');
const isText = (rel) => /\.(md|txt)$/i.test(rel);
const parent = (rel) => rel.split('/').slice(0, -1).join('/');
const join = (a, b) => (a ? `${a}/${b}` : b);

/** Names a program uses while it writes, and hidden ones: nobody's notes. */
const ignored = (name) => name.startsWith('.') || name.startsWith('~') || name.endsWith('~') || /\.(tmp|part|crdownload|swp)$/i.test(name)
  || ['desktop.ini', 'thumbs.db', MARKER].includes(name.toLowerCase());

/** Names a computer cannot hold as they are. */
export const unusable = (name) => /[<>:"|?*\\/\u0000-\u001f]/.test(name) || /[. ]$/.test(name) || /^(con|prn|aux|nul|com\d|lpt\d)(\.|$)/i.test(name) || name === '' || name === '.' || name === '..';

/** Whole or not at all. */
export function writeSafely(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const temp = path.join(path.dirname(file), `.lilypad-${crypto.randomBytes(6).toString('hex')}.tmp`);
  try {
    fs.writeFileSync(temp, data, { flush: true });
    fs.renameSync(temp, file);
  } catch (e) {
    fs.rmSync(temp, { force: true });
    throw e;
  }
}

function conflictName(rel, date, taken) {
  const name = rel.split('/').pop();
  const dot = name.lastIndexOf('.');
  const stem = dot > 0 ? name.slice(0, dot) : name;
  const ext = dot > 0 ? name.slice(dot) : '';
  for (let n = 1; ; n++) {
    const tried = join(parent(rel), `${stem} (conflict ${date})${n > 1 ? ` (${n})` : ''}${ext}`);
    if (!taken(tried)) return tried;
  }
}

/** Local time, as the phone writes and reads it. */
const stamp = (now) => new Date(now - new Date(now).getTimezoneOffset() * 60000).toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);

export class FolderSync {
  /**
   * @param o.murena   the folder the Murena client syncs (it holds "Notes" and "LilyPad")
   * @param o.notes    the notes folder in it
   * @param o.folder   the locked folder in that one
   * @param o.key      its key, 32 bytes
   * @param o.plain    the plain copy
   * @param o.state    where to remember what was the same on both sides
   * @param o.settleMs a file changed more recently is left for the next run: it may still be written
   */
  constructor(o) {
    this.o = { settleMs: 2000, percent: 20, now: Date.now, log: () => {}, ...o };
    this.key = new FolderKey(o.key);
    this.locked = path.join(o.murena, ...o.notes.split('/'), o.folder);
    this.stateFile = path.join(o.state, 'state.json');
    this.bases = path.join(o.state, 'bases');
    this.aside = path.join(o.state, 'removed');
  }

  load() {
    return fs.existsSync(this.stateFile) ? JSON.parse(fs.readFileSync(this.stateFile, 'utf8')) : { files: {} };
  }

  save(state) {
    writeSafely(this.stateFile, JSON.stringify(state));
  }

  walk(root, open) {
    const files = new Map();
    const unread = new Set(); // what is under these is unknown, not gone
    const go = (dir, rel) => {
      for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
        if (ignored(e.name) || e.isSymbolicLink()) continue;
        const name = open(e.name);
        if (name === null) {
          if (e.name.endsWith(EXTENSION) && root === this.locked) this.foreign++;
          continue;
        }
        const at = path.join(dir, e.name);
        const to = join(rel, name);
        if (unusable(name)) {
          unread.add(to);
          this.skipped.add(to);
        } else if (e.isDirectory()) go(at, to);
        else if (e.isFile()) {
          const s = fs.statSync(at);
          files.set(to, { at, size: s.size, mtime: s.mtimeMs });
        }
      }
    };
    go(root, '');
    return { files, unread };
  }

  /** Its content and hash, or what is remembered when the file has not changed; null when it cannot be read now. */
  read(file, known, sealed) {
    if (known && known.size === file.size && known.mtime === file.mtime) return { hash: known.hash };
    const age = this.o.now() - file.mtime;
    // Either way: file times are finer than the clock, so a file just written can look newer than now.
    if (Math.abs(age) < this.o.settleMs) return null;
    try {
      let data = fs.readFileSync(file.at);
      if (sealed) data = this.key.open(data);
      return { hash: hash(data), data };
    } catch (e) {
      this.o.log(`not read: ${e.message}`);
      return null;
    }
  }

  content(side, file) {
    const data = fs.readFileSync(file.at);
    return side === 'locked' ? this.key.open(data) : data;
  }

  sealedPath(rel) {
    return path.join(this.locked, ...rel.split('/').map((n) => this.key.sealName(n)));
  }

  plainPath(rel) {
    return path.join(this.o.plain, ...rel.split('/'));
  }

  /** What is replaced on either side, or removed from the plain copy, is kept for a while. */
  keep(rel, data) {
    const target = path.join(this.aside, stamp(this.o.now()), ...rel.split('/'));
    let free = target;
    for (let n = 2; fs.existsSync(free); n++) free = `${target}.${n}`;
    writeSafely(free, data);
  }

  prune(days = 30) {
    if (!fs.existsSync(this.aside)) return;
    const oldest = stamp(this.o.now() - days * 86_400_000);
    for (const d of fs.readdirSync(this.aside)) if (/^\d{8}-\d{6}$/.test(d) && d < oldest) fs.rmSync(path.join(this.aside, d), { recursive: true, force: true });
  }

  emptied(dir, root) {
    for (let at = dir; at !== root && at.startsWith(root); at = path.dirname(at)) {
      try {
        fs.rmdirSync(at); // only an empty one
      } catch {
        return;
      }
    }
  }

  /**
   * One round. Returns { up, down, conflicts, trashed, skipped, foreign, waiting, stopped }: stopped is how many
   * files would be removed when that is so many that the user is to be asked; go on with { allow: true }.
   */
  run({ allow = false } = {}) {
    this.skipped = new Set();
    this.foreign = 0;
    const result = { up: 0, down: 0, trashed: 0, conflicts: [], skipped: [], foreign: 0, waiting: 0, stopped: 0 };
    // A folder that is not there is no reason to empty the other side.
    if (!fs.existsSync(path.join(this.locked, MARKER))) throw new Error('the locked folder is not there');
    const marker = JSON.parse(fs.readFileSync(path.join(this.locked, MARKER), 'utf8'));
    if (marker.id !== this.key.id || marker.unlocked) throw new Error('the folder is locked with another key, or not locked any more');
    const state = this.load();
    const known = state.files;
    if (!fs.existsSync(this.o.plain)) {
      if (Object.keys(known).length) throw new Error('the plain copy is not there');
      fs.mkdirSync(this.o.plain, { recursive: true });
    }

    const locked = this.walk(this.locked, (n) => this.key.openName(n));
    const plain = this.walk(this.o.plain, (n) => n.normalize('NFC'));
    // Two names of the phone that are one file on this computer: neither is touched.
    const seen = new Map();
    for (const rel of locked.files.keys()) {
      const low = rel.toLowerCase();
      if (seen.has(low)) {
        this.skipped.add(rel);
        this.skipped.add(seen.get(low));
      } else seen.set(low, rel);
    }

    const steps = [];
    let removals = 0;
    for (const rel of new Set([...locked.files.keys(), ...plain.files.keys(), ...Object.keys(known)])) {
      if (this.skipped.has(rel) || [...locked.unread, ...plain.unread].some((u) => rel === u || rel.startsWith(`${u}/`))) continue;
      const base = known[rel];
      const lf = locked.files.get(rel);
      const pf = plain.files.get(rel);
      const l = lf && this.read(lf, base?.locked, true);
      const p = pf && this.read(pf, base?.plain, false);
      if ((lf && !l) || (pf && !p)) {
        result.waiting++;
        continue;
      }
      const step = { rel, lf, pf, l, p, base };
      if (!l && !p) step.do = 'forget';
      else if (l && p && l.hash === p.hash) step.do = !base || base.hash !== l.hash || base.id !== this.key.id || !this.same(base, lf, pf) ? 'note' : null;
      else if (!base) step.do = l && p ? 'both' : l ? 'down' : 'up';
      // Not to be taken for deleted while the files come, encrypted with a new key.
      else if (!l) step.do = p.hash === base.hash && base.id === this.key.id ? 'removePlain' : 'up';
      else if (!p) step.do = l.hash === base.hash ? 'removeLocked' : 'down';
      else step.do = p.hash === base.hash ? 'down' : l.hash === base.hash ? 'up' : 'both';
      if (step.do) steps.push(step);
      if (step.do?.startsWith('remove')) removals++;
    }
    const all = Object.keys(known).length;
    if (!allow && removals >= 3 && removals * 100 > all * this.o.percent) return { ...result, stopped: removals };

    for (const s of steps) {
      try {
        this.apply(s, known, result, locked.files, plain.files);
      } catch (e) {
        if (e instanceof NameTooLong) this.skipped.add(s.rel);
        else {
          result.waiting++;
          this.o.log(`${s.do}: ${e.message}`);
        }
      }
      if (s.do !== 'note') this.save(state);
    }
    this.save(state);
    this.prune();
    return { ...result, skipped: [...this.skipped], foreign: this.foreign };
  }

  same(base, lf, pf) {
    return base.locked?.mtime === lf.mtime && base.locked?.size === lf.size && base.plain?.mtime === pf.mtime && base.plain?.size === pf.size;
  }

  remember(known, rel, data) {
    const h = hash(data);
    const of = (at) => {
      const s = fs.statSync(at);
      return { size: s.size, mtime: s.mtimeMs, hash: h };
    };
    // To merge with, when both sides change.
    if (isText(rel)) writeSafely(path.join(this.bases, hash(rel)), data);
    known[rel] = { hash: h, id: this.key.id, locked: of(this.sealedPath(rel)), plain: of(this.plainPath(rel)) };
  }

  forget(known, rel) {
    delete known[rel];
    fs.rmSync(path.join(this.bases, hash(rel)), { force: true });
  }

  /** Whether the file is still what it was when it was looked at: an editor or the client may have written since. */
  check(file, at) {
    const now = fs.existsSync(at) ? fs.statSync(at) : null;
    if (!!now !== !!file || (now && (now.size !== file.size || now.mtimeMs !== file.mtime))) throw new Error('changed meanwhile');
  }

  writeLocked(rel, file, data) {
    const at = this.sealedPath(rel);
    this.check(file, at);
    if (file) this.keep(rel, this.content('locked', file));
    writeSafely(at, this.key.seal(data));
  }

  writePlain(rel, file, data) {
    const at = this.plainPath(rel);
    this.check(file, at);
    if (file) this.keep(rel, fs.readFileSync(at));
    writeSafely(at, data);
  }

  trash(rel) {
    const sealed = this.sealedPath(rel);
    const inside = path.relative(this.o.murena, sealed);
    let target;
    // Deleted twice within a second: the next second, as the name tells where it goes back.
    for (let at = this.o.now(); !target || fs.existsSync(target); at += 1000) {
      target = path.join(this.o.murena, 'LilyPad', 'trash', stamp(at), inside);
    }
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.renameSync(sealed, target);
    this.emptied(path.dirname(sealed), this.locked);
  }

  apply({ do: what, rel, lf, pf, l, p, base }, known, result, lockedFiles, plainFiles) {
    const data = (side) => (side === 'locked' ? l.data ?? this.content('locked', lf) : p.data ?? this.content('plain', pf));
    switch (what) {
      case 'forget':
        this.forget(known, rel);
        break;
      case 'note':
        this.remember(known, rel, data('plain'));
        break;
      case 'down': {
        const d = data('locked');
        this.writePlain(rel, pf, d);
        this.remember(known, rel, d);
        result.down++;
        break;
      }
      case 'up': {
        const d = data('plain');
        this.writeLocked(rel, lf, d);
        this.remember(known, rel, d);
        result.up++;
        break;
      }
      case 'removePlain':
        this.check(pf, this.plainPath(rel));
        this.keep(rel, data('plain'));
        fs.rmSync(this.plainPath(rel));
        this.emptied(path.dirname(this.plainPath(rel)), this.o.plain);
        this.forget(known, rel);
        result.trashed++;
        break;
      case 'removeLocked':
        this.check(lf, this.sealedPath(rel));
        this.trash(rel);
        this.forget(known, rel);
        result.trashed++;
        break;
      case 'both': {
        const theirs = data('locked');
        const ours = data('plain');
        const baseFile = path.join(this.bases, hash(rel));
        const old = base && isText(rel) && fs.existsSync(baseFile) ? fs.readFileSync(baseFile) : null;
        const texts = old && hash(old) === base.hash ? [old, ours, theirs].map(utf8) : [null];
        const merged = texts.every((t) => t !== null) ? merge(...texts) : null;
        if (merged !== null) {
          const d = Buffer.from(merged, 'utf8');
          this.writePlain(rel, pf, d);
          this.writeLocked(rel, lf, d);
          this.remember(known, rel, d);
          result.up++;
          result.down++;
          break;
        }
        // The copy first: both texts are then safe, whatever happens next.
        const day = new Date(this.o.now()).toISOString().slice(0, 10);
        const copy = conflictName(rel, day, (n) => lockedFiles.has(n) || plainFiles.has(n) || fs.existsSync(this.plainPath(n)) || fs.existsSync(this.sealedPath(n)));
        this.writeLocked(copy, undefined, ours);
        this.writePlain(copy, undefined, ours);
        this.remember(known, copy, ours);
        this.writePlain(rel, pf, theirs);
        this.remember(known, rel, theirs);
        result.conflicts.push(copy);
        break;
      }
    }
  }
}

/** Null when it is not text: it could not be written back as it was. */
function utf8(data) {
  const text = data.toString('utf8');
  return Buffer.from(text, 'utf8').equals(data) ? text : null;
}
