// MuPDF runs here, off the UI thread. The page talks to it through pdf.js (request/response by id).
import * as mupdf from "mupdf";

let doc = null;

function info() {
  const n = doc.countPages();
  const pages = [];
  for (let i = 0; i < n; i++) {
    const b = doc.loadPage(i).getBounds();
    pages.push({ w: b[2] - b[0], h: b[3] - b[1] });
  }
  let outline = [];
  try {
    const walk = (items, depth) => {
      for (const it of items || []) {
        let page = -1;
        try {
          page = doc.resolveLink(it.uri || it);
        } catch (e) {}
        outline.push({ title: it.title || "", page, depth });
        if (it.down) walk(it.down, depth + 1);
      }
    };
    walk(doc.loadOutline(), 0);
  } catch (e) {
    outline = [];
  }
  return { pages, outline, title: safeMeta("info:Title") };
}

function safeMeta(key) {
  try {
    return doc.getMetaData(key) || "";
  } catch (e) {
    return "";
  }
}

const handlers = {
  open({ buffer }) {
    if (doc) doc.destroy?.();
    doc = mupdf.Document.openDocument(buffer, "application/pdf");
    if (doc.needsPassword()) return { needsPassword: true };
    return info();
  },

  password({ password }) {
    const ok = doc.authenticatePassword(password);
    if (!ok) return { needsPassword: true, wrong: true };
    return info();
  },

  render({ page, scale }) {
    const p = doc.loadPage(page);
    const matrix = mupdf.Matrix.scale(scale, scale);
    const bbox = mupdf.Rect.transform(p.getBounds(), matrix);
    const x0 = Math.floor(bbox[0]);
    const y0 = Math.floor(bbox[1]);
    const x1 = Math.ceil(bbox[2]);
    const y1 = Math.ceil(bbox[3]);
    const pix = new mupdf.Pixmap(mupdf.ColorSpace.DeviceRGB, [x0, y0, x1, y1], true);
    pix.clear(255);
    const dev = new mupdf.DrawDevice(matrix, pix);
    p.run(dev, mupdf.Matrix.identity);
    dev.close();
    const data = new Uint8ClampedArray(pix.getPixels()); // copy out of WASM memory
    const out = { width: pix.getWidth(), height: pix.getHeight(), data: data.buffer };
    pix.destroy?.();
    return { result: out, transfer: [out.data] };
  },

  text({ page }) {
    const p = doc.loadPage(page);
    const st = p.toStructuredText("preserve-whitespace");
    const json = JSON.parse(st.asJSON(1));
    const lines = [];
    for (const block of json.blocks || []) {
      if (block.type !== "text") continue;
      for (const line of block.lines || []) {
        const text = line.text;
        if (!text || !text.trim()) continue;
        lines.push({ x: line.bbox.x, y: line.bbox.y, w: line.bbox.w, h: line.bbox.h, text, fs: line.font?.size || line.bbox.h * 0.85 });
      }
    }
    st.destroy?.();
    return lines;
  },

  search({ needle, from, to }) {
    const hits = [];
    for (let i = from; i < Math.min(to, doc.countPages()); i++) {
      const p = doc.loadPage(i);
      const found = p.search(needle);
      for (const quads of found) hits.push({ page: i, quads });
    }
    return hits;
  },

  highlight({ page, quads, kind, color }) {
    const pdf = doc.asPDF();
    const p = pdf.loadPage(page);
    const type = kind === "underline" ? "Underline" : kind === "strike" ? "StrikeOut" : "Highlight";
    const a = p.createAnnotation(type);
    a.setColor(color || [1, 0.85, 0.2]);
    a.setQuadPoints(quads);
    try {
      a.setAuthor("H2X Reader");
    } catch (e) {}
    a.update();
    return true;
  },

  save() {
    const pdf = doc.asPDF();
    const buf = pdf.saveToBuffer("compress");
    const bytes = new Uint8Array(buf.asUint8Array ? buf.asUint8Array() : buf);
    const copy = bytes.slice();
    return { result: copy.buffer, transfer: [copy.buffer] };
  },

  thumb({ page, width }) {
    const p = doc.loadPage(page);
    const b = p.getBounds();
    const s = width / (b[2] - b[0]);
    const pix = p.toPixmap(mupdf.Matrix.scale(s, s), mupdf.ColorSpace.DeviceRGB, false, false);
    const png = pix.asJPEG(70, false);
    const copy = new Uint8Array(png).slice();
    return { result: copy.buffer, transfer: [copy.buffer] };
  },
};

self.onmessage = async (e) => {
  const { id, type, args } = e.data;
  try {
    const r = handlers[type](args || {});
    if (r && r.transfer) self.postMessage({ id, ok: true, result: r.result }, r.transfer);
    else self.postMessage({ id, ok: true, result: r });
  } catch (err) {
    self.postMessage({ id, ok: false, error: String((err && err.message) || err) });
  }
};

self.postMessage({ id: 0, ready: true });
