// Thin promise wrapper around the MuPDF worker.
export class PdfEngine {
  constructor() {
    this.worker = new Worker(new URL("./worker.js", import.meta.url), { type: "module" });
    this.nextId = 1;
    this.pending = new Map();
    this.ready = new Promise((resolve) => {
      this._readyResolve = resolve;
    });
    this.worker.onmessage = (e) => {
      const m = e.data;
      if (m.ready) return this._readyResolve();
      const p = this.pending.get(m.id);
      if (!p) return;
      this.pending.delete(m.id);
      m.ok ? p.resolve(m.result) : p.reject(new Error(m.error));
    };
    this.worker.onerror = (e) => {
      for (const p of this.pending.values()) p.reject(new Error(e.message || "Worker error"));
      this.pending.clear();
      this.onCrash?.(e);
    };
  }

  async call(type, args, transfer) {
    await this.ready;
    const id = this.nextId++;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.worker.postMessage({ id, type, args }, transfer || []);
    });
  }

  // pass the Blob itself: the worker reads it in pieces instead of holding the whole file in memory
  open(blob) {
    return this.call("open", { blob });
  }
  password(password) {
    return this.call("password", { password });
  }
  render(page, scale) {
    return this.call("render", { page, scale });
  }
  text(page) {
    return this.call("text", { page });
  }
  search(needle, from, to) {
    return this.call("search", { needle, from, to });
  }
  markup(page, quads, kind, color, opacity) {
    return this.call("markup", { page, quads, kind, color, opacity });
  }
  ink(page, strokes, color, width, opacity) {
    return this.call("ink", { page, strokes, color, width, opacity });
  }
  freetext(page, rect, text, size, color, bg, fit) {
    return this.call("freetext", { page, rect, text, size, color, bg, fit });
  }
  stamp(page, rect, image) {
    return this.call("stamp", { page, rect, image }, [image]);
  }
  sticky(page, x, y, text, color) {
    return this.call("sticky", { page, x, y, text, color });
  }
  shape(page, kind, o) {
    return this.call("shape", { page, kind, ...o });
  }
  pageAnnots(page) {
    return this.call("pageAnnots", { page });
  }
  updateAnnot(page, idx, o) {
    return this.call("updateAnnot", { page, idx, ...o });
  }
  annots() {
    return this.call("annots", {});
  }
  saveProtected(password) {
    return this.call("saveProtected", { password });
  }
  link(page, rect, uri) {
    return this.call("link", { page, rect, uri });
  }
  rotate(page, delta) {
    return this.call("rotate", { page, delta });
  }
  deletePage(page) {
    return this.call("deletePage", { page });
  }
  undo() {
    return this.call("undo", {});
  }
  redo() {
    return this.call("redo", {});
  }
  save() {
    return this.call("save", {});
  }
  thumb(page, width) {
    return this.call("thumb", { page, width });
  }
  terminate() {
    this.worker.terminate();
  }
}
