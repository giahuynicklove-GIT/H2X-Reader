// MuPDF runs here, off the UI thread. The page talks to it through pdf.js (request/response by id).
import * as mupdf from "mupdf";

let doc = null;

// Reads a Blob on demand, so a big PDF is never copied into memory as a whole:
// MuPDF asks for byte ranges and only the parts it needs (xref, the pages being viewed) are loaded.
const CHUNK = 1 << 20; // 1 MB
const MAX_CHUNKS = 24; // up to ~24 MB of read-ahead cache
function blobStream(blob) {
  const reader = new FileReaderSync();
  const cache = new Map(); // chunk index -> Uint8Array, kept in least-recently-used order
  const chunk = (k) => {
    let c = cache.get(k);
    if (c) {
      cache.delete(k);
      cache.set(k, c);
      return c;
    }
    c = new Uint8Array(reader.readAsArrayBuffer(blob.slice(k * CHUNK, Math.min(blob.size, (k + 1) * CHUNK))));
    cache.set(k, c);
    if (cache.size > MAX_CHUNKS) cache.delete(cache.keys().next().value);
    return c;
  };
  return new mupdf.Stream({
    fileSize: () => blob.size,
    read(memory, offset, length, position) {
      if (position >= blob.size) return 0;
      length = Math.min(length, blob.size - position);
      if (length >= CHUNK) {
        // a large read (an image, say) goes straight through without filling the cache
        memory.set(new Uint8Array(reader.readAsArrayBuffer(blob.slice(position, position + length))), offset);
        return length;
      }
      let done = 0;
      while (done < length) {
        const pos = position + done;
        const c = chunk(Math.floor(pos / CHUNK));
        const inChunk = pos % CHUNK;
        const n = Math.min(length - done, c.length - inChunk);
        if (n <= 0) break;
        memory.set(c.subarray(inChunk, inChunk + n), offset + done);
        done += n;
      }
      return done;
    },
    close() {
      cache.clear();
    },
  });
}

function info() {
  const n = doc.countPages();
  const pages = [];
  for (let i = 0; i < n; i++) {
    const pg = doc.loadPage(i);
    const b = pg.getBounds();
    pg.destroy?.(); // free it now instead of waiting for the garbage collector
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

function opened() {
  try {
    doc.asPDF()?.enableJournal();
  } catch (e) {}
  return { ...info(), ...undoState() };
}

function undoState() {
  const pdf = doc && doc.asPDF();
  if (!pdf) return { canUndo: false, canRedo: false };
  return { canUndo: !!pdf.canUndo(), canRedo: !!pdf.canRedo() };
}

// Runs one editing step as a single undoable operation.
function edit(name, fn) {
  const pdf = doc.asPDF();
  pdf.beginOperation(name);
  try {
    const r = fn(pdf);
    pdf.endOperation();
    return r;
  } catch (e) {
    try {
      pdf.abandonOperation();
    } catch (e2) {}
    throw e;
  }
}

/* ---- framed notes (FreeText with a border and a filled background).
   MuPDF's own FreeText appearance uses Helvetica, which drops Vietnamese letters, so the appearance is drawn here
   with Montserrat instead. The note keeps its text in /Contents, text size + colour in /DA and the fill in /C. */
let ftFont = null;
let ftFontTried = false;
async function loadFtFont() {
  if (ftFont || ftFontTried) return;
  ftFontTried = true;
  try {
    const r = await fetch("/fonts/Montserrat-Regular.ttf");
    if (r.ok) ftFont = new mupdf.Font("Montserrat", new Uint8Array(await r.arrayBuffer()));
  } catch (e) {}
}
const FT_PAD = 5;
const FT_LEAD = 1.25;
const rgb3 = (c) => (!c || !c.length ? [0, 0, 0] : c.length === 1 ? [c[0], c[0], c[0]] : c.length >= 3 ? [c[0], c[1], c[2]] : [0, 0, 0]);
const darker = (c) => c.map((v) => v * 0.55);

function wrapText(text, size, w) {
  const maxW = Math.max(10, w - 2 * FT_PAD);
  const width = (str) => {
    let t = 0;
    for (const ch of str) t += ftFont.advanceGlyph(ftFont.encodeCharacter(ch)) * size;
    return t;
  };
  const lines = [];
  for (const para of String(text).split("\n")) {
    let line = "";
    const push = () => {
      lines.push(line.replace(/\s+$/, ""));
      line = "";
    };
    for (const tok of para.split(/(\s+)/)) {
      if (!tok) continue;
      if (width(line + tok) <= maxW) {
        line += tok;
        continue;
      }
      if (/^\s+$/.test(tok)) {
        if (line.trim()) push();
        continue;
      }
      if (line.trim()) push();
      line = "";
      if (width(tok) <= maxW) {
        line = tok;
        continue;
      }
      for (const ch of tok) {
        if (width(line + ch) > maxW && line) push();
        line += ch;
      }
    }
    push();
  }
  return lines;
}

const ftHeight = (text, size, w) => wrapText(text, size, w).length * size * FT_LEAD + 2 * FT_PAD;

// draws the framed note into the annotation's appearance stream
function ftDraw(a, rect, text, size, tcol, fill) {
  const w = rect[2] - rect[0];
  const h = rect[3] - rect[1];
  const list = new mupdf.DisplayList([0, 0, w, h]);
  const dev = new mupdf.DisplayListDevice(list);
  const cs = mupdf.ColorSpace.DeviceRGB;
  const box = new mupdf.Path();
  box.rect(0, 0, w, h);
  dev.fillPath(box, false, mupdf.Matrix.identity, cs, fill, 1);
  const frame = new mupdf.Path();
  frame.rect(0.5, 0.5, w - 0.5, h - 0.5);
  dev.strokePath(frame, new mupdf.StrokeState({ lineCap: "Butt", lineJoin: "Miter", lineWidth: 1, miterLimit: 10, dashPhase: 0, dashes: [] }), mupdf.Matrix.identity, cs, darker(fill), 1);
  const t = new mupdf.Text();
  wrapText(text, size, w).forEach((ln, k) => {
    if (ln) t.showString(ftFont, [size, 0, 0, -size, FT_PAD, FT_PAD + size * (1 + FT_LEAD * k)], ln);
  });
  dev.fillText(t, mupdf.Matrix.identity, cs, tcol, 1);
  dev.close();
  a.setAppearanceFromDisplayList("N", null, mupdf.Matrix.identity, list);
}

// keeps a rectangle inside the page
function inPage(pg, r) {
  const b = pg.getBounds();
  const w = r[2] - r[0];
  const h = r[3] - r[1];
  const x0 = Math.max(b[0], Math.min(b[2] - w, r[0]));
  const y0 = Math.max(b[1], Math.min(b[3] - h, r[1]));
  return [x0, y0, x0 + w, y0 + h];
}

const handlers = {
  open({ blob, buffer }) {
    if (doc) doc.destroy?.();
    doc = null;
    if (blob && typeof FileReaderSync !== "undefined") {
      try {
        doc = mupdf.Document.openDocument(blobStream(blob), "application/pdf");
      } catch (e) {
        doc = null; // fall back to loading the whole file below
      }
    }
    if (!doc) {
      if (!buffer) buffer = new FileReaderSync().readAsArrayBuffer(blob);
      doc = mupdf.Document.openDocument(buffer, "application/pdf");
    }
    if (doc.needsPassword()) return { needsPassword: true };
    return opened();
  },

  password({ password }) {
    const ok = doc.authenticatePassword(password);
    if (!ok) return { needsPassword: true, wrong: true };
    return opened();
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
    try {
      p.run(dev, mupdf.Matrix.identity);
      dev.close();
    } finally {
      dev.destroy?.();
    }
    const data = new Uint8ClampedArray(pix.getPixels()); // copy out of WASM memory
    const out = { width: pix.getWidth(), height: pix.getHeight(), data: data.buffer };
    pix.destroy?.();
    p.destroy?.();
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
    p.destroy?.();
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

  markup({ page, quads, kind, color, opacity }) {
    const type = kind === "underline" ? "Underline" : kind === "strike" ? "StrikeOut" : kind === "squiggly" ? "Squiggly" : "Highlight";
    edit("Markup", (pdf) => {
      const a = pdf.loadPage(page).createAnnotation(type);
      a.setColor(color || [1, 0.85, 0.2]);
      a.setQuadPoints(quads);
      if (opacity != null && opacity < 1) a.setOpacity(opacity);
      try {
        a.setAuthor("H2X Reader");
      } catch (e) {}
      a.update();
    });
    return undoState();
  },

  ink({ page, strokes, color, width, opacity }) {
    edit("Ink", (pdf) => {
      const a = pdf.loadPage(page).createAnnotation("Ink");
      a.setColor(color || [0, 0, 0]);
      a.setBorderWidth(width || 2);
      if (opacity != null && opacity < 1) a.setOpacity(opacity);
      a.setInkList(strokes);
      a.update();
    });
    return undoState();
  },

  // color = text colour, bg = fill; fit = work the height out from the text
  async freetext({ page, rect, text, size, color, bg, fit }) {
    await loadFtFont();
    edit("Text", (pdf) => {
      const pg = pdf.loadPage(page);
      const a = pg.createAnnotation("FreeText");
      size = size || 12;
      const tcol = color || [0, 0, 0];
      a.setDefaultAppearance("Helv", size, tcol);
      a.setContents(text);
      if (ftFont) {
        const fill = bg || [1, 0.95, 0.6];
        let r = rect.slice();
        if (fit) r[3] = r[1] + ftHeight(text, size, r[2] - r[0]);
        r = inPage(pg, r);
        a.setColor(fill);
        a.setRect(r);
        ftDraw(a, r, text, size, tcol, fill);
      } else {
        a.setRect(rect);
        if (bg) a.setColor(bg);
      }
      a.update();
    });
    return undoState();
  },

  stamp({ page, rect, image }) {
    edit("Image", (pdf) => {
      const a = pdf.loadPage(page).createAnnotation("Stamp");
      a.setStampImage(new mupdf.Image(new Uint8Array(image)));
      a.setRect(rect);
      a.update();
    });
    return undoState();
  },

  sticky({ page, x, y, text, color }) {
    edit("Note", (pdf) => {
      const a = pdf.loadPage(page).createAnnotation("Text");
      a.setRect([x, y, x + 20, y + 20]);
      a.setContents(text);
      a.setColor(color || [1, 0.8, 0.2]);
      try {
        a.setAuthor("H2X Reader");
      } catch (e) {}
      a.update();
    });
    return undoState();
  },

  shape({ page, kind, rect, p1, p2, color, width, ends }) {
    edit("Shape", (pdf) => {
      const pg = pdf.loadPage(page);
      let a;
      if (kind === "line" || kind === "arrow") {
        a = pg.createAnnotation("Line");
        a.setLine(p1, p2);
        const e = ends || (kind === "arrow" ? ["None", "OpenArrow"] : null);
        if (e) {
          try {
            a.setLineEndingStyles(e[0], e[1]);
          } catch (err) {}
        }
      } else {
        a = pg.createAnnotation(kind === "ellipse" ? "Circle" : "Square");
        a.setRect(rect);
      }
      a.setColor(color || [0.9, 0.12, 0.12]);
      a.setBorderWidth(width || 2);
      a.update();
    });
    return undoState();
  },

  annots() {
    const out = [];
    const n = doc.countPages();
    for (let i = 0; i < n; i++) {
      for (const a of doc.loadPage(i).getAnnotations()) {
        const t = a.getType();
        if (t === "Link" || t === "Popup" || t === "Widget") continue;
        let text = "";
        try {
          text = a.getContents() || "";
        } catch (e) {}
        out.push({ page: i, type: t, text, y: a.getBounds()[1] });
      }
    }
    return out;
  },

  // editable annotations of one page, for select / move / resize in the viewer
  pageAnnots({ page }) {
    const out = [];
    const list = doc.loadPage(page).getAnnotations();
    list.forEach((a, idx) => {
      const type = a.getType();
      if (type === "Link" || type === "Popup" || type === "Widget") return;
      const o = { idx, type, rect: a.getBounds() };
      const shape = type === "Square" || type === "Circle";
      const line = type === "Line";
      const box = shape || line || type === "Stamp" || type === "FreeText" || type === "Text";
      o.box = box;
      try {
        if (shape || type === "Stamp" || type === "FreeText" || type === "Text") o.rect = a.getRect();
      } catch (e) {}
      if (line) {
        try {
          o.line = a.getLine();
          o.ends = a.getLineEndingStyles();
        } catch (e) {}
      }
      if (shape || line) {
        try {
          o.color = a.getColor();
          o.width = a.getBorderWidth();
        } catch (e) {}
      }
      if (type === "FreeText") {
        try {
          const da = a.getDefaultAppearance();
          o.text = a.getContents() || "";
          o.size = da.size;
          o.tcolor = rgb3(da.color);
          o.color = rgb3(a.getColor()); // fill
        } catch (e) {}
      }
      out.push(o);
    });
    return out;
  },

  // for a FreeText note: color = fill, tcolor = text colour
  async updateAnnot({ page, idx, rect, line, color, width, ends, del, text, size, tcolor }) {
    if (!del) await loadFtFont();
    edit(del ? "Delete annotation" : "Edit annotation", (pdf) => {
      const pg = pdf.loadPage(page);
      const a = pg.getAnnotations()[idx];
      if (!a) return;
      if (del) {
        pg.deleteAnnotation(a);
        return;
      }
      if (a.getType() === "FreeText") {
        const da = a.getDefaultAppearance();
        const n = {
          text: text != null ? text : a.getContents() || "",
          size: size || da.size || 12,
          tcol: tcolor || rgb3(da.color),
          fill: color || rgb3(a.getColor()),
          rect: rect || a.getRect(),
        };
        a.setDefaultAppearance("Helv", n.size, n.tcol);
        a.setContents(n.text);
        a.setColor(n.fill);
        let r = n.rect;
        if (ftFont) {
          if (!rect && (text != null || size)) r = [r[0], r[1], r[2], Math.max(r[3], r[1] + ftHeight(n.text, n.size, r[2] - r[0]))];
          r = inPage(pg, r);
        }
        a.setRect(r);
        if (ftFont) ftDraw(a, r, n.text, n.size, n.tcol, n.fill);
        a.update();
        return;
      }
      if (line) a.setLine(line[0], line[1]);
      else if (rect) a.setRect(rect);
      if (ends) a.setLineEndingStyles(ends[0], ends[1]);
      if (color) a.setColor(color);
      if (width) a.setBorderWidth(width);
      a.update();
    });
    return undoState();
  },

  saveProtected({ password }) {
    const pdf = doc.asPDF();
    const buf = pdf.saveToBuffer("compress,encrypt=aes-256,user-password=" + password + ",owner-password=" + password);
    const bytes = new Uint8Array(buf.asUint8Array ? buf.asUint8Array() : buf);
    const copy = bytes.slice();
    return { result: copy.buffer, transfer: [copy.buffer] };
  },

  link({ page, rect, uri }) {
    edit("Link", (pdf) => {
      pdf.loadPage(page).createLink(rect, uri);
    });
    return undoState();
  },

  rotate({ page, delta }) {
    edit("Rotate", (pdf) => {
      const obj = pdf.loadPage(page).getObject();
      let cur = 0;
      try {
        const r = obj.getInheritable("Rotate");
        if (r && r.isNumber()) cur = r.asNumber();
      } catch (e) {}
      obj.put("Rotate", (((cur + delta) % 360) + 360) % 360);
    });
    return { ...info(), ...undoState() };
  },

  deletePage({ page }) {
    if (doc.countPages() <= 1) throw new Error("Không thể xóa trang duy nhất");
    edit("DeletePage", (pdf) => pdf.deletePage(page));
    return { ...info(), ...undoState() };
  },

  undo() {
    const pdf = doc.asPDF();
    if (pdf.canUndo()) pdf.undo();
    return { ...info(), ...undoState() };
  },

  redo() {
    const pdf = doc.asPDF();
    if (pdf.canRedo()) pdf.redo();
    return { ...info(), ...undoState() };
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
    pix.destroy?.();
    p.destroy?.();
    return { result: copy.buffer, transfer: [copy.buffer] };
  },
};

self.onmessage = async (e) => {
  const { id, type, args } = e.data;
  try {
    const r = await handlers[type](args || {});
    if (r && r.transfer) self.postMessage({ id, ok: true, result: r.result }, r.transfer);
    else self.postMessage({ id, ok: true, result: r });
  } catch (err) {
    self.postMessage({ id, ok: false, error: String((err && err.message) || err) });
  }
};

self.postMessage({ id: 0, ready: true });
