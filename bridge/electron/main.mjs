// LilyPad Bridge: the window and the tray icon around src/bridge.mjs. It makes no network request at all: it only
// reads and writes files, in the folder the Murena desktop client syncs and in the plain copy.
import { app, BrowserWindow, Menu, Tray, dialog, ipcMain, nativeImage, safeStorage, shell } from 'electron';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { Bridge } from '../src/bridge.mjs';
import { writeSafely } from '../src/sync.mjs';
import { texts } from './texts.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const EVERY_MS = 5000;
const page = path.join(here, 'index.html');

if (!app.requestSingleInstanceLock()) app.exit();
let window = null;
let tray = null;
let bridge = null;
let t = null;
let busy = false;

/** On Linux without a keyring, Electron would use a password anyone knows: that protects nothing. */
function keychain() {
  if (!safeStorage.isEncryptionAvailable()) return false;
  return process.platform !== 'linux' || !['basic_text', 'unknown'].includes(safeStorage.getSelectedStorageBackend());
}

function secrets(dir) {
  const file = path.join(dir, 'pairing.sealed');
  return {
    read: () => (fs.existsSync(file) ? JSON.parse(safeStorage.decryptString(fs.readFileSync(file))) : null),
    write: (o) => (o ? writeSafely(file, safeStorage.encryptString(JSON.stringify(o))) : fs.rmSync(file, { force: true })),
  };
}

function tell() {
  window?.webContents.send('state', bridge.state());
}

function round() {
  if (busy) return;
  busy = true;
  try {
    bridge.round();
  } catch (e) {
    console.error(e.message);
  } finally {
    busy = false;
  }
  tell();
}

function open() {
  if (window) return window.show();
  window = new BrowserWindow({
    width: 620, height: 760, title: 'LilyPad Bridge', autoHideMenuBar: true, icon: path.join(here, 'icon.png'),
    webPreferences: { preload: path.join(here, 'preload.cjs'), contextIsolation: true, sandbox: true, nodeIntegration: false },
  });
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', (e) => e.preventDefault());
  window.webContents.session.setPermissionRequestHandler((_, __, answer) => answer(false));
  window.on('closed', () => { window = null; });
  window.loadFile(page);
}

/** Only this program's own page may ask. */
function handle(name, work) {
  ipcMain.handle(name, (event, ...args) => {
    if (!window || event.senderFrame !== window.webContents.mainFrame) throw new Error('refused');
    return work(...args);
  });
}

async function pick(title, start) {
  const r = await dialog.showOpenDialog(window, { title, defaultPath: start, properties: ['openDirectory', 'createDirectory'] });
  return r.canceled ? null : r.filePaths[0];
}

async function sure(message, action) {
  const r = await dialog.showMessageBox(window, { type: 'warning', message, buttons: [action, t.cancel], defaultId: 1, cancelId: 1, noLink: true });
  return r.response === 0;
}

app.on('second-instance', open);
app.on('window-all-closed', () => {}); // goes on in the tray

app.whenReady().then(() => {
  t = texts(app.getLocale());
  if (!keychain()) {
    dialog.showErrorBox('LilyPad Bridge', t.noKeychain);
    return app.quit();
  }
  const dir = path.join(app.getPath('userData'), 'bridge');
  fs.mkdirSync(dir, { recursive: true });
  try {
    bridge = new Bridge({ dir, secrets: secrets(dir), name: os.hostname(), log: (m) => console.log(m) });
  } catch (e) {
    // Never started anew by itself: the pairing or the settings may only be locked for now.
    dialog.showErrorBox('LilyPad Bridge', `${t.notRead}\n\n${e.message}`);
    return app.quit();
  }

  handle('texts', () => t);
  handle('state', () => bridge.state());
  handle('murena', async () => {
    const folder = await pick(t.pickMurena, bridge.settings.murena ?? os.homedir());
    const wrong = folder && bridge.setMurena(folder);
    round();
    return wrong;
  });
  handle('plain', async () => {
    const folder = await pick(t.pickPlain, bridge.settings.plain ?? app.getPath('documents'));
    const wrong = folder && bridge.setPlain(folder);
    round();
    return wrong;
  });
  handle('pair', () => bridge.startPairing());
  handle('allow', async (folder) => {
    if (!(await sure(t.allowSure, t.allow))) return;
    bridge.allow(folder);
    round();
  });
  handle('open', () => shell.openPath(bridge.settings.plain));
  handle('unpair', async () => {
    if (await sure(t.unpairSure, t.unpair)) bridge.unpair();
    tell();
  });
  handle('remove', async () => {
    const message = bridge.unsent() ? `${t.removeUnsent}\n\n${t.removeSure}` : t.removeSure;
    if (await sure(message, t.remove)) await bridge.removePlain((d) => shell.trashItem(d));
    tell();
  });

  tray = new Tray(nativeImage.createFromPath(path.join(here, 'icon.png')).resize({ width: 16, height: 16 }));
  tray.setToolTip('LilyPad Bridge');
  tray.setContextMenu(Menu.buildFromTemplate([{ label: t.show, click: open }, { label: t.quit, click: () => app.quit() }]));
  tray.on('click', open);
  open();
  round();
  setInterval(round, EVERY_MS);
});
