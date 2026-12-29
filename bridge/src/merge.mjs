// The three-way line merge of the phone (core/.../Text.kt, Lines), so that both decide alike.

export function split(text) {
  return text.match(/[^\n]*\n|[^\n]+$/g) || [];
}

const MAX_CELLS = 4_000_000;

/** Changes { start, end, lines }: lines start until end of the old text are replaced. */
export function diff(old, now) {
  let head = 0;
  while (head < old.length && head < now.length && old[head] === now[head]) head++;
  let tail = 0;
  while (tail < old.length - head && tail < now.length - head && old[old.length - 1 - tail] === now[now.length - 1 - tail]) tail++;
  const a = old.slice(head, old.length - tail);
  const b = now.slice(head, now.length - tail);
  if (!a.length && !b.length) return [];
  if (!a.length || !b.length || a.length * b.length > MAX_CELLS) return [{ start: head, end: head + a.length, lines: b }];

  const common = Array.from({ length: a.length + 1 }, () => new Int32Array(b.length + 1));
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) common[i][j] = a[i] === b[j] ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
  }
  const out = [];
  let i = 0;
  let j = 0;
  let from = 0;
  let added = 0;
  const close = () => {
    if (i > from || j > added) out.push({ start: head + from, end: head + i, lines: b.slice(added, j) });
  };
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      close();
      i++;
      j++;
      from = i;
      added = j;
    } else if (common[i + 1][j] >= common[i][j + 1]) i++;
    else j++;
  }
  i = a.length;
  j = b.length;
  close();
  return out;
}

function clash(x, y) {
  if (x.start === x.end) return x.start >= y.start && x.start <= y.end;
  if (y.start === y.end) return y.start >= x.start && y.start <= x.end;
  return x.start < y.end && y.start < x.end;
}

/** Both changes of base in one text; null when they touch the same lines. */
export function merge(base, ours, theirs) {
  if (ours === theirs || theirs === base) return ours;
  if (ours === base) return theirs;
  const old = split(base);
  const mine = diff(old, split(ours));
  const all = [...mine];
  for (const y of diff(old, split(theirs))) {
    if (mine.some((m) => m.start === y.start && m.end === y.end && m.lines.join('') === y.lines.join('') && m.lines.length === y.lines.length)) continue;
    if (mine.some((m) => clash(m, y))) return null;
    all.push(y);
  }
  all.sort((x, y) => x.start - y.start || x.end - y.end);
  let out = '';
  let at = 0;
  for (const c of all) {
    out += old.slice(at, c.start).join('') + c.lines.join('');
    at = c.end;
  }
  return out + old.slice(at).join('');
}
