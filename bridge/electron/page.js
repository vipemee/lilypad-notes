'use strict';
/* global bridge, qrcode */
const $ = (id) => document.getElementById(id);
let t;

function line(text, className) {
  const p = document.createElement('p');
  p.textContent = text;
  if (className) p.className = className;
  return p;
}

function folderRow(name, r) {
  const row = document.createElement('div');
  row.className = 'folder';
  row.append(line(name, 'name'));
  if (!r) return row;
  const says = [];
  if (r.error) says.push(t.error);
  if (r.stopped) says.push(t.stopped.replace('{n}', r.stopped));
  if (r.waiting) says.push(t.waiting.replace('{n}', r.waiting));
  if (r.skipped?.length) says.push(t.skipped.replace('{n}', r.skipped.length));
  row.append(...(says.length ? says : [t.ok]).map((s) => line(s, 'muted')));
  if (r.stopped) {
    const b = document.createElement('button');
    b.textContent = t.allow;
    b.onclick = () => bridge.allow(name);
    row.append(b);
  }
  return row;
}

function render(s) {
  $('murena').textContent = s.murena ?? '';
  $('plain').textContent = s.plain ?? '';
  $('open').hidden = !s.plain;
  $('phone').textContent = s.paired ? t.paired : s.unpaired ? t.wasUnpaired : '';
  $('show').hidden = s.paired;
  if (s.paired) $('pairing').hidden = true;
  $('unpair').hidden = !s.pairing;
  $('remove').hidden = !s.copies;
  $('folders').replaceChildren(...(s.folders.length ? s.folders.map((f) => folderRow(f, s.results[f])) : [line(t.none, 'muted')]));
}

async function pick(what) {
  const wrong = await bridge[what]();
  $('message').textContent = wrong ? t[wrong] : '';
}

async function start() {
  t = await bridge.texts();
  for (const e of document.querySelectorAll('[data-t]')) e.textContent = t[e.dataset.t];
  $('pickMurena').onclick = () => pick('murena');
  $('pickPlain').onclick = () => pick('plain');
  $('open').onclick = () => bridge.open();
  $('unpair').onclick = () => bridge.unpair();
  $('remove').onclick = () => bridge.remove();
  $('show').onclick = async () => {
    const { link, code } = await bridge.pair();
    const qr = qrcode(0, 'M');
    qr.addData(link);
    qr.make();
    const img = document.createElement('img');
    img.src = qr.createDataURL(5, 20);
    img.alt = 'QR';
    $('qr').replaceChildren(img);
    $('code').textContent = `${code.slice(0, 3)} ${code.slice(3)}`;
    $('pairing').hidden = false;
  };
  bridge.onState(render);
  render(await bridge.state());
}

start();
