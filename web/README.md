# H2X Reader – web (Windows / iPhone / any browser)

Same reader as the Android app, running in the browser with MuPDF compiled to WebAssembly.

- Open PDF (button or drag & drop), recent/favourite library, list/grid, search, outline, page thumbnails
- Continuous scroll, zoom (buttons, Ctrl+wheel, pinch), text selection, find in document
- Presentation mode (Esc / Back leaves it, no toolbars or notifications)
- **Advanced** (GHM login, 30-day offline pass): highlight / underline / strike-through on selected text, saved into the PDF
- Installable PWA, works offline after the first visit (engine + app are cached)

## Run

```
cd web
npm install
npm run dev        # http://localhost:5173
npm run build      # -> dist/ (+ precache.json, build id stamped into sw.js)
```

## Login (GHM)

The browser cannot call GHM directly (GHM sends no CORS headers), so the app calls `/ghm/...` on its own
origin and the host forwards it to GHM:

- Vercel: `vercel.json` rewrite `/ghm/:path*` → `https://ghmplatform-production.up.railway.app/:path*`
- Local dev/preview: the proxy in `vite.config.js`

Any other static host needs the same forwarding rule.

## Licence note

MuPDF is AGPL-3.0 (Artifex). Fine for internal use; decide before any public release (same as the Android app).
Montserrat is OFL (public/fonts/OFL-Montserrat.txt).
