# Hostile

<script>document.title='pwned'</script>
<img src=x onerror="document.title='pwned'">
<iframe src="https://example.org/frame"></iframe>

[js](javascript:alert(1)) <javascript:alert(2)> [data](data:text/html,<script>alert(3)</script>)
![remote](http://example.org/track.gif) ![proto](//example.org/track2.gif)
![out](../../../secret.png)

$\href{javascript:alert(4)}{x}$ $\includegraphics{https://example.org/k.png}$

```mermaid
%%{init: {"securityLevel": "loose", "themeCSS": "svg { background: url(https://example.org/css.png) }"}}%%
graph LR
  A["<img src=https://example.org/label.png onerror=document.title='pwned'>"] --> B[b]
  click A "javascript:alert(5)"
  click B call alert()
```
