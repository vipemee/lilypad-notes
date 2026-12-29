// The format of locked folders, as written down in docs/LOCKED.md. The phone's side is core/.../Locked.kt; both
// read test/vectors.json.
import crypto from 'node:crypto';

export const EXTENSION = '.lilypad';
export const MARKER = 'lilypad-locked.json';
export const MAX_NAME = 169;
const MAGIC = Buffer.from('LPL1');

export const hmac = (key, ...parts) => {
  const h = crypto.createHmac('sha256', key);
  for (const p of parts) h.update(p);
  return h.digest();
};
export const b64u = (data) => Buffer.from(data).toString('base64url');
/** Null when the text is not exactly what b64u writes. */
export function unb64u(text) {
  const data = Buffer.from(String(text), 'base64url');
  return b64u(data) === text ? data : null;
}

export class NameTooLong extends Error {}

function gcmSeal(key, plain, aad) {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv).setAAD(aad);
  return Buffer.concat([iv, c.update(plain), c.final(), c.getAuthTag()]);
}

function gcmOpen(key, sealed, aad) {
  if (sealed.length < 28) throw new Error('damaged: too short');
  const d = crypto.createDecipheriv('aes-256-gcm', key, sealed.subarray(0, 12), { authTagLength: 16 }).setAAD(aad);
  d.setAuthTag(sealed.subarray(sealed.length - 16));
  return Buffer.concat([d.update(sealed.subarray(12, sealed.length - 16)), d.final()]);
}

export const folderKey = (master, salt) => hmac(master, 'lilypad folder', salt);

/** The key of one locked folder. */
export class FolderKey {
  constructor(key) {
    this.key = key;
    this.content = hmac(key, 'lilypad content');
    this.names = hmac(key, 'lilypad names');
    this.nameTags = hmac(key, 'lilypad name tags');
    this.id = hmac(key, 'lilypad id').subarray(0, 8).toString('hex');
    this.unlocked = b64u(hmac(key, 'lilypad unlocked'));
  }

  sealName(name) {
    const plain = Buffer.from(name, 'utf8');
    if (plain.length > MAX_NAME) throw new NameTooLong(name);
    const iv = hmac(this.nameTags, plain).subarray(0, 16);
    const c = crypto.createCipheriv('aes-256-ctr', this.names, iv);
    return b64u(Buffer.concat([iv, c.update(plain), c.final()])) + EXTENSION;
  }

  /** Null when it was not made with this key. */
  openName(sealed) {
    if (!sealed.endsWith(EXTENSION)) return null;
    const data = unb64u(sealed.slice(0, -EXTENSION.length));
    if (!data || data.length <= 16) return null;
    const iv = data.subarray(0, 16);
    const d = crypto.createDecipheriv('aes-256-ctr', this.names, iv);
    const plain = Buffer.concat([d.update(data.subarray(16)), d.final()]);
    return crypto.timingSafeEqual(iv, hmac(this.nameTags, plain).subarray(0, 16)) ? plain.toString('utf8') : null;
  }

  seal(data) {
    return Buffer.concat([MAGIC, gcmSeal(this.content, data, MAGIC)]);
  }

  /** Throws when it is not whole, or not of this key. */
  open(sealed) {
    if (!sealed.subarray(0, 4).equals(MAGIC)) throw new Error('damaged: not a locked file');
    return gcmOpen(this.content, sealed.subarray(4), MAGIC);
  }
}

const LETTERS = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';

/** As the phone shows it; only the tests need it here. */
export function recoveryKey(master) {
  const check = crypto.createHash('sha256').update('lilypad recovery').update(master).digest().subarray(0, 3);
  let n = BigInt('0x' + Buffer.concat([master, check]).toString('hex'));
  let out = '';
  for (let i = 0; i < 56; i++, n >>= 5n) out = LETTERS[Number(n & 31n)] + out;
  return out.match(/.{4}/g).join(' ');
}

// ── pairing ──────────────────────────────────────────────────────────────

/** What this computer keeps to read what the phone writes for it. */
export function newPairing(name) {
  const ecdh = crypto.createECDH('prime256v1');
  ecdh.generateKeys();
  return { id: crypto.randomBytes(16).toString('hex'), name, priv: b64u(pad32(ecdh.getPrivateKey())), secret: b64u(crypto.randomBytes(16)) };
}

const pad32 = (b) => Buffer.concat([Buffer.alloc(32 - b.length), b]);

function ecdhOf(pairing) {
  const ecdh = crypto.createECDH('prime256v1');
  ecdh.setPrivateKey(unb64u(pairing.priv));
  return ecdh;
}

/** For the QR code. */
export const link = (p) => `lilypad://computer?v=1&id=${p.id}&k=${b64u(ecdhOf(p).getPublicKey())}&s=${p.secret}&n=${encodeURIComponent(p.name).slice(0, 200).replace(/%.?$/, '')}`;

/** Six digits, the same on the phone. */
export const code = (p) =>
  String(hmac(unb64u(p.secret), 'lilypad code', p.id, ecdhOf(p).getPublicKey()).readUInt32BE(0) % 1_000_000).padStart(6, '0');

/** What the phone says in `LilyPad/bridges/<id>.json`; throws when it is not from the paired phone. */
export function openMessage(pairing, data) {
  const o = JSON.parse(data.toString('utf8'));
  if (o.v !== 1) throw new Error('unknown version');
  const epk = unb64u(o.epk);
  const ecdh = ecdhOf(pairing);
  const prk = hmac(unb64u(pairing.secret), ecdh.computeSecret(epk));
  const key = hmac(prk, 'lilypad bridge keys', epk, ecdh.getPublicKey(), Buffer.from([1]));
  return JSON.parse(gcmOpen(key, unb64u(o.ct), Buffer.from(`lilypad bridge ${pairing.id}`)).toString('utf8'));
}
