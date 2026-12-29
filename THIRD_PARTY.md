# Bundled web libraries (read view)

In `app/src/main/assets/reader/vendor/`, copied unchanged from the packages published on the npm registry by each project, after checking the registry's SHA-512 integrity. Licence texts are in `vendor/licenses/` and shown in the app (Settings).

| Library | Version | Licence | Package | Files |
|---|---|---|---|---|
| [markdown-it](https://github.com/markdown-it/markdown-it) | 14.3.4 | MIT | `markdown-it` | `markdown-it.min.js` |
| [KaTeX](https://github.com/KaTeX/KaTeX) | 0.19.1 | MIT (fonts: SIL OFL 1.1) | `katex` | `katex/katex.min.js`, `katex.min.css`, `fonts/*.woff2` |
| [Mermaid](https://github.com/mermaid-js/mermaid) | 12.4.1 | MIT | `mermaid` | `mermaid.min.js` |
| [highlight.js](https://github.com/highlightjs/highlight.js) | 11.13.0 | BSD-3-Clause | `@highlightjs/cdn-assets` | `highlight.min.js`, `github.min.css`, `github-dark.min.css` |

`npm audit` of these versions reported no known vulnerability on 2026-12-27. `mermaid.min.js` includes its own dependencies; their notices are in the file.

In `bridge/electron/vendor/`: [qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) 1.4.4, MIT, `qrcode.min.js`. LilyPad Bridge runs on [Electron](https://www.electronjs.org/) (MIT).

Other dependencies (Gradle): pond-kit (AGPL-3.0) and its libraries, AndroidX, Material Components, OkHttp (Apache-2.0).
