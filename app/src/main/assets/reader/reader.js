/*
 * The read view. A note is not trusted (a group member may have written it): raw HTML is off, nothing of
 * the note is run, and the page asks nothing from the network (its policy forbids it, and the app answers
 * every request itself). Files and links are only named here; the app resolves them.
 */
'use strict';
var LilyPad = (function () {
  var note = document.getElementById('note');
  var marks = [];
  var current = -1;
  var labels = { broken: 'Missing file', web: 'Show web image' };
  /* What the app gave to say a box was ticked; empty when the note cannot be changed. */
  var ticking = '';
  /* Drawn for a PDF: links go where they say, not through the app. */
  var printing = false;

  function escape(text) {
    return md.utils.escapeHtml(text);
  }

  var md = window.markdownit({
    html: false,
    linkify: true,
    breaks: true,
    highlight: function (code, language) {
      if (language && hljs.getLanguage(language)) {
        return hljs.highlight(code, { language: language, ignoreIllegals: true }).value;
      }
      return '';
    }
  });
  md.linkify.set({ fuzzyLink: false, fuzzyEmail: false });

  /* "![](my photo.jpg)": other note apps write spaces as they are. */
  var parseDestination = md.helpers.parseLinkDestination;
  md.helpers.parseLinkDestination = function (str, start, max) {
    var found = parseDestination(str, start, max);
    if (str.charAt(start) === '<') return found;
    var p;
    if (found.ok) {
      p = found.pos;
      while (p < max && str.charAt(p) === ' ') p++;
      if (p >= max || ')"\''.indexOf(str.charAt(p)) >= 0) return found;
    }
    var depth = 0;
    for (p = start; p < max; p++) {
      var c = str.charAt(p);
      if (c === '\n') return found;
      if (c === '(') depth++;
      else if (c === ')') { if (depth === 0) break; depth--; }
      else if (c === '"' && str.charAt(p - 1) === ' ') break;
    }
    if (p >= max) return found;
    while (p > start && str.charAt(p - 1) === ' ') p--;
    var text = str.slice(start, p);
    if (!/\s/.test(text) || !/[./]/.test(text)) return found;
    return { ok: true, pos: p, str: md.utils.unescapeAll(text) };
  };

  /* Math: $inline$, $$display$$. A "$" followed by a space, or closed before a digit, is money. */
  function math(source, display) {
    return katex.renderToString(source, { displayMode: display, throwOnError: false, trust: false, maxSize: 30, maxExpand: 1000 });
  }

  md.inline.ruler.before('escape', 'math', function (state, silent) {
    var src = state.src, start = state.pos;
    if (src.charAt(start) !== '$') return false;
    var size = src.charAt(start + 1) === '$' ? 2 : 1;
    var from = start + size;
    if (from >= state.posMax || (size === 1 && /\s/.test(src.charAt(from)))) return false;
    for (var p = from; p < state.posMax; p++) {
      if (src.charAt(p) === '\\') { p++; continue; }
      if (src.charAt(p) !== '$') continue;
      if (size === 2 && src.charAt(p + 1) !== '$') continue;
      if (size === 1 && (/\s/.test(src.charAt(p - 1)) || /\d/.test(src.charAt(p + 1)))) return false;
      if (p === from) return false;
      if (!silent) {
        var token = state.push('math', '', 0);
        token.content = src.slice(from, p);
        token.meta = { display: size === 2 };
      }
      state.pos = p + size;
      return true;
    }
    return false;
  });

  md.block.ruler.before('fence', 'math_block', function (state, startLine, endLine, silent) {
    var begin = state.bMarks[startLine] + state.tShift[startLine];
    var first = state.src.slice(begin, state.eMarks[startLine]).trim();
    if (state.sCount[startLine] - state.blkIndent >= 4 || first.slice(0, 2) !== '$$') return false;
    var lines = [], line = startLine, rest = first.slice(2);
    if (rest.length >= 2 && rest.slice(-2) === '$$') {
      lines.push(rest.slice(0, -2));
    } else {
      if (rest.indexOf('$$') >= 0) return false; // "$$x$$ and text": the inline rule's
      if (rest) lines.push(rest);
      var closed = false;
      while (++line < endLine) {
        var text = state.src.slice(state.bMarks[line] + state.tShift[line], state.eMarks[line]).trim();
        if (text.slice(-2) === '$$') { lines.push(text.slice(0, -2)); closed = true; break; }
        lines.push(text);
      }
      if (!closed) return false;
    }
    if (silent) return true;
    var token = state.push('math', '', 0);
    token.block = true;
    token.content = lines.join('\n');
    token.meta = { display: true };
    token.map = [startLine, line + 1];
    state.line = line + 1;
    return true;
  }, { alt: ['paragraph', 'blockquote', 'list'] });

  md.renderer.rules.math = function (tokens, i) {
    return math(tokens[i].content, tokens[i].meta.display);
  };

  /* [[note]], [[note|shown]], ![[picture]] */
  md.inline.ruler.before('link', 'wiki', function (state, silent) {
    var found = /^(!?)\[\[([^\[\]\n]+)\]\]/.exec(state.src.slice(state.pos, state.posMax));
    if (!found) return false;
    if (!silent) {
      var parts = found[2].split('|');
      var token = state.push('wiki', '', 0);
      token.meta = { embed: found[1] === '!', target: parts[0].trim(), shown: (parts[1] || parts[0]).trim() };
    }
    state.pos += found[0].length;
    return true;
  });

  function isPicture(name) {
    return /\.(png|jpe?g|gif|webp|bmp|svg|heic|avif)$/i.test(name);
  }

  function picture(src, alt) {
    return '<img src="' + escape(src) + '" alt="' + escape(alt) + '" loading="eager">';
  }

  md.renderer.rules.wiki = function (tokens, i) {
    var m = tokens[i].meta;
    if (m.embed && isPicture(m.target)) return picture('/file?w=' + encodeURIComponent(m.target), m.target);
    if (printing) return '<span>' + escape(m.shown) + '</span>';
    return '<a href="/link?w=' + encodeURIComponent(m.target) + '">' + escape(m.shown) + '</a>';
  };

  var SCHEME = /^[a-z][a-z0-9+.-]+:/i;

  md.renderer.rules.image = function (tokens, i, options, env, self) {
    var token = tokens[i];
    var src = token.attrGet('src') || '';
    var alt = self.renderInlineAsText(token.children || [], options, env);
    if (/^data:/i.test(src)) return picture(src, alt);
    if (/^(https?:)?\/\//i.test(src)) {
      var address = printing ? src.replace(/^\/\//, 'https://') : '/webimage?u=' + encodeURIComponent(src);
      return '<a class="web" data-src="' + escape(src) + '" href="' + escape(address) + '">' + (printing ? '' : escape(labels.web) + ' \u2013 ') + escape(alt || src) + '</a>';
    }
    if (SCHEME.test(src)) return '<span class="broken">' + escape(labels.broken + ': ' + src) + '</span>';
    return picture('/file?p=' + encodeURIComponent(src), alt);
  };

  md.renderer.rules.link_open = function (tokens, i, options, env, self) {
    var href = tokens[i].attrGet('href') || '';
    if (printing) {
      // The other notes and files are not in the PDF.
      if (!/^(https?|mailto):/i.test(href)) tokens[i].attrs = null;
    } else if (href.charAt(0) !== '#') tokens[i].attrSet('href', '/link?h=' + encodeURIComponent(href));
    return self.renderToken(tokens, i, options);
  };

  var fence = md.renderer.rules.fence;
  md.renderer.rules.fence = function (tokens, i, options, env, self) {
    var language = tokens[i].info.trim().split(/\s+/)[0].toLowerCase();
    if (language === 'mermaid') return '<div class="mermaid">' + escape(tokens[i].content) + '</div>';
    if (language === 'math') return math(tokens[i].content, true);
    return fence(tokens, i, options, env, self);
  };

  md.renderer.rules.table_open = function () { return '<div class="scroll"><table>'; };
  md.renderer.rules.table_close = function () { return '</table></div>'; };

  /* "- [ ]" and "- [x]". Each box knows its line, so that the app can set it in the file. */
  md.core.ruler.after('inline', 'tasks', function (state) {
    var tokens = state.tokens;
    for (var i = 2; i < tokens.length; i++) {
      var inline = tokens[i];
      if (inline.type !== 'inline' || tokens[i - 1].type !== 'paragraph_open' || tokens[i - 2].type !== 'list_item_open') continue;
      var first = inline.children[0];
      var found = first && first.type === 'text' && /^\[([ xX])\](\s+|$)/.exec(first.content);
      if (!found) continue;
      first.content = first.content.slice(found[0].length);
      var box = new state.Token('html_inline', '', 0);
      var line = tokens[i - 1].map ? tokens[i - 1].map[0] : -1;
      box.content = '<input type="checkbox" data-line="' + line + '"' + (ticking && line >= 0 ? '' : ' disabled') +
        (found[1] === ' ' ? '' : ' checked') + '> ';
      inline.children.unshift(box);
      tokens[i - 2].attrJoin('class', 'task');
    }
  });

  /* Each heading folds what follows it, up to the next heading of its level or above. */
  function fold() {
    var open = [];
    Array.prototype.slice.call(note.children).forEach(function (node) {
      var level = /^H([1-6])$/.test(node.tagName) ? +node.tagName.charAt(1) : 0;
      if (level) {
        while (open.length && open[open.length - 1].level >= level) open.pop();
      }
      if (open.length) open[open.length - 1].body.appendChild(node);
      if (level) {
        var body = document.createElement('div');
        body.className = 'section';
        node.parentNode.insertBefore(body, node.nextSibling);
        node.classList.add('foldable');
        node.addEventListener('click', function (event) {
          if (event.target.closest('a')) return;
          setFolded(node, !node.classList.contains('folded'));
        });
        open.push({ level: level, body: body });
      }
    });
  }

  function setFolded(heading, folded) {
    heading.classList.toggle('folded', folded);
    heading.nextElementSibling.classList.toggle('folded', folded);
  }

  function reveal(node) {
    for (var n = node; n && n !== note; n = n.parentNode) {
      if (n.classList && n.classList.contains('section') && n.classList.contains('folded')) setFolded(n.previousElementSibling, false);
    }
  }

  function headings() {
    return note.querySelectorAll('h1,h2,h3,h4,h5,h6');
  }

  function slug(text) {
    return text.trim().toLowerCase().replace(/[^\p{L}\p{N}\s_-]/gu, '').replace(/\s+/g, '-');
  }

  function goHeading(i) {
    var h = headings()[i];
    if (!h) return;
    reveal(h);
    h.scrollIntoView();
  }

  note.addEventListener('change', function (event) {
    var box = event.target;
    if (!ticking || box.tagName !== 'INPUT' || box.type !== 'checkbox') return;
    // The app answers this address itself and the page stays.
    location.href = '/tick?k=' + encodeURIComponent(ticking) + '&l=' + box.getAttribute('data-line') + '&c=' + (box.checked ? 1 : 0);
  });

  note.addEventListener('click', function (event) {
    var link = event.target.closest('a');
    if (!link || (link.getAttribute('href') || '').charAt(0) !== '#') return;
    event.preventDefault();
    var wanted = link.getAttribute('href').slice(1);
    try { wanted = decodeURIComponent(wanted); } catch (e) { /* as written */ }
    var all = headings();
    for (var i = 0; i < all.length; i++) {
      if (all[i].textContent.trim() === wanted || slug(all[i].textContent) === wanted.toLowerCase()) return goHeading(i);
    }
  });

  function broken(img) {
    var span = document.createElement('span');
    span.className = 'broken';
    var path = img.alt;
    var found = /[?&][pw]=([^&]*)/.exec(img.getAttribute('src') || '');
    if (found) {
      path = decodeURIComponent(found[1]);
      try { path = decodeURIComponent(path); } catch (e) { /* a name with a "%" */ }
    }
    span.textContent = labels.broken + ': ' + path;
    img.replaceWith(span);
  }

  function diagrams(dark) {
    var nodes = note.querySelectorAll('.mermaid');
    if (!nodes.length) return Promise.resolve();
    mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: dark ? 'dark' : 'default', suppressErrorRendering: true });
    var chain = Promise.resolve();
    Array.prototype.forEach.call(nodes, function (node, i) {
      var source = node.textContent;
      chain = chain.then(function () {
        return mermaid.render('diagram-' + i, source).then(function (result) {
          node.innerHTML = result.svg;
        }).catch(function () {
          var pre = document.createElement('pre');
          pre.textContent = source;
          node.textContent = '';
          node.appendChild(pre);
        });
      });
    });
    return chain;
  }

  /* Lower case without accents, one character for one, as the app's search does. */
  function folded(text) {
    var out = '';
    for (var i = 0; i < text.length; i++) {
      var c = text.charAt(i), code = text.charCodeAt(i);
      if (code >= 128 && (code < 0xD800 || code > 0xDFFF)) c = c.normalize('NFD').charAt(0);
      var low = c.toLowerCase();
      out += low.length === 1 ? low : c;
    }
    return out;
  }

  function clearMarks() {
    marks.forEach(function (m) {
      var parent = m.parentNode;
      if (!parent) return;
      parent.replaceChild(document.createTextNode(m.textContent), m);
      parent.normalize();
    });
    marks = [];
    current = -1;
  }

  /* Marks every place of the words; atStart: only where a word starts with one. Returns how many. */
  function find(words, atStart) {
    clearMarks();
    var wanted = words.map(folded).filter(function (w) { return w.length > 0; });
    if (!wanted.length) return 0;
    var walker = document.createTreeWalker(note, NodeFilter.SHOW_TEXT, {
      acceptNode: function (node) {
        return node.parentElement.closest('.katex, svg') ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT;
      }
    });
    var texts = [];
    while (walker.nextNode()) texts.push(walker.currentNode);
    texts.forEach(function (node) {
      var text = node.data, low = folded(text), places = [];
      wanted.forEach(function (w) {
        for (var at = low.indexOf(w); at >= 0; at = low.indexOf(w, at + 1)) {
          if (!atStart || at === 0 || !/[\p{L}\p{N}]/u.test(low.charAt(at - 1))) places.push([at, at + w.length]);
        }
      });
      if (!places.length) return;
      places.sort(function (a, b) { return a[0] - b[0]; });
      var pieces = document.createDocumentFragment(), done = 0;
      places.forEach(function (p) {
        if (p[0] < done) return;
        pieces.appendChild(document.createTextNode(text.slice(done, p[0])));
        var mark = document.createElement('mark');
        mark.textContent = text.slice(p[0], p[1]);
        pieces.appendChild(mark);
        marks.push(mark);
        done = p[1];
      });
      pieces.appendChild(document.createTextNode(text.slice(done)));
      node.parentNode.replaceChild(pieces, node);
    });
    return marks.length;
  }

  /* Goes to the next (1) or previous (-1) match; "3/7", or "0/0". */
  function step(direction) {
    if (!marks.length) return (document.title = '0/0');
    if (current >= 0) marks[current].classList.remove('current');
    current = current < 0 ? (direction > 0 ? 0 : marks.length - 1) : (current + direction + marks.length) % marks.length;
    var mark = marks[current];
    mark.classList.add('current');
    reveal(mark);
    mark.scrollIntoView({ block: 'center' });
    // The app reads the position from the title: the page has no way to call it.
    return (document.title = (current + 1) + '/' + marks.length);
  }

  return {
    render: function (data) {
      labels = data.labels || labels;
      ticking = data.tick || '';
      printing = !!data.print;
      document.documentElement.classList.toggle('dark', !!data.dark);
      document.getElementById('code-style').setAttribute('href', data.dark ? 'vendor/github-dark.min.css' : 'vendor/github.min.css');
      marks = [];
      current = -1;
      note.innerHTML = md.render(data.body);
      Array.prototype.forEach.call(note.querySelectorAll('img'), function (img) {
        img.addEventListener('error', function () { broken(img); });
      });
      // Diagrams are drawn while everything is shown: a hidden one has no size.
      return diagrams(data.dark).then(function () {
        if (!printing) fold();
        if (data.words && data.words.length) { find(data.words, true); step(1); }
        document.body.setAttribute('data-ready', 'true');
      });
    },
    /* Everything is drawn, pictures included (a missing one has been replaced by its name). */
    isReady: function () {
      return document.body.hasAttribute('data-ready') && Array.prototype.every.call(note.querySelectorAll('img'), function (img) {
        return img.complete;
      });
    },
    outline: function () {
      return Array.prototype.map.call(headings(), function (h) {
        return { level: +h.tagName.charAt(1), text: h.textContent.trim() };
      });
    },
    goHeading: goHeading,
    foldAll: function (value) {
      Array.prototype.forEach.call(headings(), function (h) {
        if (h.classList.contains('foldable')) setFolded(h, value);
      });
    },
    find: find,
    step: step,
    clearFind: clearMarks,
    /* The app fetched a web image the user asked for. */
    webImage: function (url, key) {
      Array.prototype.forEach.call(note.querySelectorAll('a.web'), function (a) {
        if (a.getAttribute('data-src') !== url) return;
        var img = document.createElement('img');
        img.src = '/web/' + key;
        a.replaceWith(img);
      });
    }
  };
})();
