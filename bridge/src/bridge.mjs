// What the program does, without its window: the pairing, then a round for each locked folder.
import fs from 'node:fs';
import path from 'node:path';
import { link, code, newPairing, openMessage, unb64u } from './format.mjs';
import { FolderSync, unusable, writeSafely } from './sync.mjs';

/** Whether one folder is the other or holds it. */
export function overlap(a, b) {
  const up = (x) => path.resolve(x).toLowerCase() + path.sep;
  return up(a).startsWith(up(b)) || up(b).startsWith(up(a));
}

export class Bridge {
  /**
   * @param o.dir     where this program keeps its own files
   * @param o.secrets { read(): object | null, write(object | null) }: the pairing, kept by the system's key store
   * @param o.sync    options for each FolderSync, for the tests
   */
  constructor({ dir, secrets, name, log = () => {}, now = Date.now, sync = {} }) {
    Object.assign(this, { dir, secrets, name, log, now, syncOptions: sync });
    this.settingsFile = path.join(dir, 'settings.json');
    this.settings = fs.existsSync(this.settingsFile) ? JSON.parse(fs.readFileSync(this.settingsFile, 'utf8')) : {};
    this.allowed = new Set();
    this.results = {};
    const kept = secrets.read();
    this.pairing = kept?.pairing ?? null;
    this.keys = kept?.keys ?? null;
  }

  keep() {
    this.secrets.write(this.pairing ? { pairing: this.pairing, keys: this.keys } : null);
  }

  set(changes) {
    Object.assign(this.settings, changes);
    writeSafely(this.settingsFile, JSON.stringify(this.settings));
  }

  /** The folder the Murena client syncs. Returns what is wrong with it, or null. */
  setMurena(folder) {
    if (!fs.existsSync(path.join(folder, 'LilyPad'))) return 'noLilypad';
    if (this.settings.plain && overlap(folder, this.settings.plain)) return 'overlap';
    this.set({ murena: folder });
    return null;
  }

  /** Never in the synced folder: the readable copy would go to the server. */
  setPlain(folder) {
    if (this.settings.murena && overlap(folder, this.settings.murena)) return 'overlap';
    if (path.resolve(folder) !== path.resolve(this.settings.plain ?? '') && fs.existsSync(folder) && fs.readdirSync(folder).length) return 'notEmpty';
    if (Object.keys(this.results).length || fs.existsSync(path.join(this.dir, 'folders'))) this.forgetStates();
    this.set({ plain: folder });
    return null;
  }

  forgetStates() {
    fs.rmSync(path.join(this.dir, 'folders'), { recursive: true, force: true });
    this.results = {};
  }

  startPairing() {
    if (!this.pairing) {
      this.pairing = newPairing(this.name);
      this.keep();
    }
    return { link: link(this.pairing), code: code(this.pairing) };
  }

  /** Reads what the phone says. */
  listen() {
    if (!this.pairing || !this.settings.murena) return;
    const file = path.join(this.settings.murena, 'LilyPad', 'bridges', `${this.pairing.id}.json`);
    if (!fs.existsSync(file)) return;
    let said;
    try {
      said = openMessage(this.pairing, fs.readFileSync(file));
    } catch (e) {
      this.log(`message not read: ${e.message}`); // not whole yet, or not from the phone
      return;
    }
    if (said.unpaired) {
      this.pairing = null;
      this.keys = null;
      this.keep();
      this.unpaired = true;
      return;
    }
    if (JSON.stringify(said) !== JSON.stringify(this.keys)) {
      this.keys = said;
      this.unpaired = false;
      this.keep();
    }
  }

  /** The keys go; the plain copy stays until the user removes it. */
  unpair() {
    this.pairing = null;
    this.keys = null;
    this.keep();
  }

  folderSync(folder) {
    const { murena, plain } = this.settings;
    return new FolderSync({
      murena, notes: this.keys.notes, folder, key: unb64u(this.keys.folders[folder].key), plain: path.join(plain, folder),
      state: path.join(this.dir, 'folders', encodeURIComponent(folder)), now: this.now, log: this.log, ...this.syncOptions,
    });
  }

  /** One round of everything. */
  round() {
    this.listen();
    if (!this.keys || !this.settings.murena || !this.settings.plain) return;
    if (!this.keys.notes.split('/').every((n) => !unusable(n))) return;
    const results = {};
    for (const folder of Object.keys(this.keys.folders)) {
      if (unusable(folder) || folder.startsWith('.')) continue;
      try {
        results[folder] = this.folderSync(folder).run({ allow: this.allowed.has(folder) });
        this.allowed.delete(folder);
      } catch (e) {
        this.log(`${e.message}`);
        results[folder] = { error: e.message };
      }
    }
    this.results = results;
    this.at = this.now();
  }

  /** Goes on with many deletions, once. */
  allow(folder) {
    this.allowed.add(folder);
  }

  /** Whether the plain copy has something that the locked folder has not: it would be lost with it. */
  unsent() {
    if (!this.settings.plain || !fs.existsSync(this.settings.plain)) return false;
    if (!this.keys) return true; // cannot be known
    this.round();
    return Object.values(this.results).some((r) => r.error || r.waiting || r.stopped || r.skipped?.length);
  }

  /** What "Remove the plain copy" removes: only the folders this program made. */
  plainFolders() {
    const states = path.join(this.dir, 'folders');
    if (!this.settings.plain || !fs.existsSync(states)) return [];
    return fs.readdirSync(states).map((n) => path.join(this.settings.plain, decodeURIComponent(n))).filter((d) => fs.existsSync(d));
  }

  /** [remove] is given each folder: the program moves it to the system's trash. */
  async removePlain(remove) {
    for (const d of this.plainFolders()) await remove(d);
    this.forgetStates();
    const { murena } = this.settings;
    this.settings = {};
    this.set({ murena });
  }

  state() {
    return {
      murena: this.settings.murena, plain: this.settings.plain, paired: !!this.keys, pairing: !!this.pairing, unpaired: !!this.unpaired,
      folders: this.keys ? Object.keys(this.keys.folders) : [], results: this.results, at: this.at, copies: this.plainFolders().length,
    };
  }
}
