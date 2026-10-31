// PDF viewer: continuous scroll, zoom, text layer, search, highlight annotations (Advanced), presentation.
import { h, icon, sheet, toast, flags } from "./ui.js";
import { onAccessChange, hasValidPass } from "./access.js";

const MAX_PIXELS = 14e6;
const COLORS = { yellow: [1, 0.85, 0.2], green: [0.45, 0.9, 0.55], pink: [1, 0.55, 0.75] };

export function createViewer({ engine, onBack, onChanged, requireAdvanced }) {
  let info = null; // { pages:[{w,h}], outline }
  let docMeta = null; // { id, name }
  let zoom = 1;
  let pageEls = [];
  let current = 0;
  let renderGen = 0;
  let pumping = false;
  let pumpTimer = 0;
  let hits = [];
  let hitCur = -1;
  let searchGen = 0;
  let selTimer = 0;
  let dirty = false;
  let saveTimer = 0;
  const near = new Set();
  const coarse = matchMedia("(pointer: coarse)").matches;

  /* ------------------------------------------------------------ chrome */
  const title = h("div", { class: "ttl" });
  const scroller = h("div", { class: "scroller" });
  const pagesBox = h("div", { class: "pages" });
  scroller.append(pagesBox);
  const counter = h("div", { class: "counter" });
  const selPop = h("div", { class: "sel hidden" });
  const findInput = h("input", { placeholder: "Tìm trong tài liệu…", type: "search" });
  const findCount = h("div", { class: "cnt" });
  const findBar = h("div", { class: "findbar hidden" }, [
    findInput,
    findCount,
    h("button", { class: "ib", html: icon.up, "aria-label": "Trước", onclick: () => stepHit(-1) }),
    h("button", { class: "ib", html: icon.down, "aria-label": "Sau", onclick: () => stepHit(1) }),
    h("button", { class: "ib", html: icon.close, "aria-label": "Đóng", onclick: () => toggleFind(false) }),
  ]);
  const zoomOut = h("button", { class: "ib zb", html: icon.minus, "aria-label": "Thu nhỏ", onclick: () => zoomBy(1 / 1.25) });
  const zoomIn = h("button", { class: "ib zb", html: icon.plus, "aria-label": "Phóng to", onclick: () => zoomBy(1.25) });
  const topbar = h("div", { class: "topbar" }, [
    h("button", { class: "ib", html: icon.back, "aria-label": "Quay lại", onclick: () => back() }),
    title,
    h("button", { class: "ib", html: icon.search, "aria-label": "Tìm", onclick: () => toggleFind() }),
    zoomOut,
    zoomIn,
    h("button", { class: "ib", html: icon.more, "aria-label": "Thêm", onclick: () => showMore() }),
  ]);
  const dockBtn = (ic, label, fn, locked) =>
    h("button", { onclick: fn }, [h("span", { html: ic }), label, locked ? h("span", { class: "lk", html: icon.lock }) : null]);
  const dock = h("div", { class: "dock" }, [
    dockBtn(icon.pen, "Chú thích", () => annotateHint(), true),
    dockBtn(icon.pages, "Trang", () => showPages()),
    dockBtn(icon.search, "Tìm", () => toggleFind(true)),
    dockBtn(icon.present, "Trình chiếu", () => present()),
  ]);
  const syncLock = () => dock.querySelector(".lk")?.classList.toggle("hidden", hasValidPass());
  onAccessChange(syncLock);
  setTimeout(syncLock, 0);
  const root = h("div", { class: "view viewer hidden" }, [scroller, topbar, findBar, counter, dock, selPop]);

  /* ------------------------------------------------------------ layout */
  function fitZoom() {
    const maxW = Math.max(...info.pages.map((p) => p.w));
    const avail = Math.min(scroller.clientWidth - 24, 1000);
    return Math.max(0.2, Math.min(6, avail / maxW));
  }

  function buildPages() {
    pagesBox.replaceChildren();
    pageEls = info.pages.map((pg, i) => {
      const el = h("div", { class: "page", "data-i": i });
      el.style.width = pg.w * zoom + "px";
      el.style.height = pg.h * zoom + "px";
      const canvas = h("canvas");
      const tl = h("div", { class: "tl" });
      const ov = h("div", { class: "ov" });
      for (const l of [tl, ov]) {
        l.style.width = pg.w + "px";
        l.style.height = pg.h + "px";
        l.style.transform = `scale(${zoom})`;
      }
      el.append(canvas, tl, ov);
      pagesBox.append(el);
      io.observe(el);
      return { el, canvas, tl, ov, rendered: null, textDone: false };
    });
  }

  function applyZoomLayout() {
    info.pages.forEach((pg, i) => {
      const p = pageEls[i];
      p.el.style.width = pg.w * zoom + "px";
      p.el.style.height = pg.h * zoom + "px";
      p.tl.style.transform = `scale(${zoom})`;
      p.ov.style.transform = `scale(${zoom})`;
    });
  }

  function setZoom(z, cx, cy) {
    z = Math.max(0.2, Math.min(8, z));
    if (Math.abs(z - zoom) < 0.001) return;
    cx = cx ?? scroller.clientWidth / 2;
    cy = cy ?? scroller.clientHeight / 2;
    const fx = (scroller.scrollLeft + cx) / scroller.scrollWidth;
    const fy = (scroller.scrollTop + cy) / scroller.scrollHeight;
    zoom = z;
    applyZoomLayout();
    scroller.scrollLeft = fx * scroller.scrollWidth - cx;
    scroller.scrollTop = fy * scroller.scrollHeight - cy;
    hideSel();
    pumpLater();
  }
  const zoomBy = (f, cx, cy) => setZoom(zoom * f, cx, cy);

  /* --------------------------------------------------------- rendering */
  const io = new IntersectionObserver(
    (entries) => {
      for (const e of entries) {
        const i = +e.target.dataset.i;
        if (e.isIntersecting) near.add(i);
        else {
          near.delete(i);
          release(i);
        }
      }
      pump();
    },
    { root: scroller, rootMargin: "100% 0px 100% 0px" }
  );

  function release(i) {
    const p = pageEls[i];
    if (!p || p.busy) return;
    p.canvas.width = p.canvas.height = 0;
    p.rendered = null;
    p.tl.replaceChildren();
    p.textDone = false;
  }

  function pumpLater() {
    clearTimeout(pumpTimer);
    pumpTimer = setTimeout(pump, 140);
  }

  async function pump() {
    if (pumping || !info) return;
    pumping = true;
    const gen = renderGen;
    try {
      for (;;) {
        if (gen !== renderGen) break;
        const todo = [...near].filter((i) => pageEls[i] && (pageEls[i].rendered !== zoom || !pageEls[i].textDone));
        if (!todo.length) break;
        todo.sort((a, b) => Math.abs(a - current) - Math.abs(b - current));
        await renderPage(todo[0], gen);
      }
    } finally {
      pumping = false;
    }
  }

  async function renderPage(i, gen) {
    const p = pageEls[i];
    const pg = info.pages[i];
    const z = zoom;
    p.busy = true;
    try {
      if (p.rendered !== z) {
        const dpr = Math.min(window.devicePixelRatio || 1, 3);
        let s = z * dpr;
        if (pg.w * s * pg.h * s > MAX_PIXELS) s = Math.sqrt(MAX_PIXELS / (pg.w * pg.h));
        const r = await engine.render(i, s);
        if (gen !== renderGen) return;
        p.canvas.width = r.width;
        p.canvas.height = r.height;
        p.canvas.getContext("2d").putImageData(new ImageData(new Uint8ClampedArray(r.data), r.width, r.height), 0, 0);
        p.rendered = z;
      }
      if (!p.textDone) {
        const lines = await engine.text(i);
        if (gen !== renderGen) return;
        buildText(p, lines);
        p.textDone = true;
      }
    } catch (e) {
      console.error("render failed", i, e);
      p.rendered = z;
      p.textDone = true;
    } finally {
      p.busy = false;
    }
  }

  function buildText(p, lines) {
    p.tl.replaceChildren();
    const spans = lines.map((l) => {
      const s = h("span", {}, l.text);
      const fs = Math.max(2, l.fs || l.h * 0.85);
      s.style.left = l.x + "px";
      s.style.top = l.y + (l.h - fs) / 2 + "px";
      s.style.fontSize = fs + "px";
      s.dataset.x = l.x;
      s.dataset.y = l.y;
      s.dataset.w = l.w;
      s.dataset.h = l.h;
      return s;
    });
    p.tl.append(...spans);
    const widths = spans.map((s) => s.offsetWidth); // reads first…
    spans.forEach((s, k) => {
      const want = +s.dataset.w;
      if (widths[k] > 0 && want > 0) s.style.transform = `scaleX(${want / widths[k]})`; // …then writes
    });
  }

  /* -------------------------------------------------------- navigation */
  function updateCurrent() {
    const sr = scroller.getBoundingClientRect();
    const mid = sr.top + sr.height * 0.4;
    let best = current;
    for (let i = 0; i < pageEls.length; i++) {
      const r = pageEls[i].el.getBoundingClientRect();
      if (r.bottom > mid) {
        best = i;
        break;
      }
    }
    current = best;
    counter.textContent = `${current + 1} / ${pageEls.length}`;
  }

  let counterTimer = 0;
  scroller.addEventListener(
    "scroll",
    () => {
      updateCurrent();
      counter.style.opacity = "1";
      clearTimeout(counterTimer);
      counterTimer = setTimeout(() => (counter.style.opacity = "0.0"), 1600);
      pump();
    },
    { passive: true }
  );

  function gotoPage(i) {
    i = Math.max(0, Math.min(pageEls.length - 1, i));
    const sr = scroller.getBoundingClientRect();
    const r = pageEls[i].el.getBoundingClientRect();
    scroller.scrollTop += r.top - sr.top - 64;
    current = i;
    updateCurrent();
  }

  /* ------------------------------------------------------------ input */
  scroller.addEventListener(
    "wheel",
    (e) => {
      if (!e.ctrlKey) return;
      e.preventDefault();
      const r = scroller.getBoundingClientRect();
      zoomBy(Math.exp(-e.deltaY * 0.01), e.clientX - r.left, e.clientY - r.top);
    },
    { passive: false }
  );

  // pinch
  let pinch = null;
  const dist = (t) => Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY);
  scroller.addEventListener(
    "touchstart",
    (e) => {
      if (e.touches.length === 2) pinch = { d: dist(e.touches), z: zoom };
    },
    { passive: true }
  );
  scroller.addEventListener(
    "touchmove",
    (e) => {
      if (pinch && e.touches.length === 2) {
        e.preventDefault();
        const r = scroller.getBoundingClientRect();
        const cx = (e.touches[0].clientX + e.touches[1].clientX) / 2 - r.left;
        const cy = (e.touches[0].clientY + e.touches[1].clientY) / 2 - r.top;
        setZoom(pinch.z * (dist(e.touches) / pinch.d), cx, cy);
      }
    },
    { passive: false }
  );
  scroller.addEventListener("touchend", (e) => {
    if (e.touches.length < 2) pinch = null;
  });

  // tap toggles chrome on touch screens
  scroller.addEventListener("click", () => {
    if (!coarse) return;
    const sel = getSelection();
    if (sel && !sel.isCollapsed) return;
    root.classList.toggle("chrome-off");
  });

  window.addEventListener("keydown", (e) => {
    if (root.classList.contains("hidden") || flags.presenting) return;
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "f") {
      e.preventDefault();
      toggleFind(true);
    } else if ((e.ctrlKey || e.metaKey) && (e.key === "+" || e.key === "=")) {
      e.preventDefault();
      zoomBy(1.25);
    } else if ((e.ctrlKey || e.metaKey) && e.key === "-") {
      e.preventDefault();
      zoomBy(1 / 1.25);
    } else if (e.key === "Escape") {
      if (!findBar.classList.contains("hidden")) toggleFind(false);
    } else if (e.key === "Enter" && document.activeElement === findInput) {
      stepHit(e.shiftKey ? -1 : 1);
    }
  });

  /* ------------------------------------------------------------ search */
  function toggleFind(force) {
    const show = force ?? findBar.classList.contains("hidden");
    findBar.classList.toggle("hidden", !show);
    if (show) {
      findInput.focus();
      findInput.select();
    } else {
      searchGen++;
      clearHits();
      findInput.value = "";
      findCount.textContent = "";
    }
  }

  let findTimer = 0;
  findInput.addEventListener("input", () => {
    clearTimeout(findTimer);
    findTimer = setTimeout(() => runSearch(findInput.value.trim()), 280);
  });

  function clearHits() {
    hits = [];
    hitCur = -1;
    for (const p of pageEls) p.ov.replaceChildren();
  }

  async function runSearch(q) {
    const gen = ++searchGen;
    clearHits();
    findCount.textContent = "";
    if (!q) return;
    const n = pageEls.length;
    for (let from = 0; from < n; from += 8) {
      const r = await engine.search(q, from, from + 8);
      if (gen !== searchGen) return;
      for (const hit of r) {
        hit.els = hit.quads.map((qd) => {
          const x = Math.min(qd[0], qd[4]);
          const y = Math.min(qd[1], qd[3]);
          const w = Math.max(qd[2], qd[6]) - x;
          const hh = Math.max(qd[5], qd[7]) - y;
          const i = h("i");
          i.style.cssText = `left:${x}px;top:${y}px;width:${w}px;height:${hh}px`;
          pageEls[hit.page].ov.append(i);
          return i;
        });
        hits.push(hit);
      }
      findCount.textContent = hits.length ? `${Math.max(hitCur + 1, 0)}/${hits.length}` : from + 8 >= n ? "0" : "…";
      if (hitCur < 0 && hits.length) goHit(0);
    }
    if (!hits.length) findCount.textContent = "Không thấy";
  }

  function goHit(k) {
    if (!hits.length) return;
    hitCur = (k + hits.length) % hits.length;
    for (const hh of hits) for (const el of hh.els) el.classList.remove("cur");
    const hit = hits[hitCur];
    for (const el of hit.els) el.classList.add("cur");
    findCount.textContent = `${hitCur + 1}/${hits.length}`;
    const sr = scroller.getBoundingClientRect();
    const r = hit.els[0].getBoundingClientRect();
    scroller.scrollTop += r.top - sr.top - sr.height / 3;
  }
  const stepHit = (d) => goHit(hitCur + d);

  /* --------------------------------------------------- selection / notes */
  function hideSel() {
    selPop.classList.add("hidden");
  }

  document.addEventListener("selectionchange", () => {
    if (root.classList.contains("hidden")) return;
    clearTimeout(selTimer);
    selTimer = setTimeout(updateSelPopup, 260);
  });

  function selectedSpans() {
    const sel = getSelection();
    if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
    const range = sel.getRangeAt(0);
    if (!scroller.contains(range.commonAncestorContainer)) return null;
    const spans = [...scroller.querySelectorAll(".tl span")].filter((s) => range.intersectsNode(s));
    return spans.length ? { range, spans } : null;
  }

  function updateSelPopup() {
    const s = selectedSpans();
    if (!s) return hideSel();
    const rects = s.range.getClientRects();
    if (!rects.length) return hideSel();
    const r = coarse ? rects[rects.length - 1] : rects[0];
    selPop.replaceChildren(
      ...[
        ["highlight", "yellow", "Tô sáng"],
        ["underline", "yellow", "Gạch chân"],
        ["strike", "yellow", "Gạch ngang"],
      ].map(([kind, color, label]) =>
        h(
          "button",
          { onpointerdown: (e) => e.preventDefault(), onclick: () => applyAnnot(kind, color) },
          [h("span", { class: "sw", style: `background:rgb(${COLORS[color].map((c) => Math.round(c * 255)).join(",")})` }), label]
        )
      )
    );
    selPop.classList.remove("hidden");
    const w = selPop.offsetWidth;
    const hgt = selPop.offsetHeight;
    let top = coarse ? r.bottom + 14 : r.top - hgt - 10;
    if (top < 70) top = r.bottom + 14;
    if (top > innerHeight - hgt - 10) top = innerHeight - hgt - 10;
    const left = Math.max(8, Math.min(innerWidth - w - 8, r.left + r.width / 2 - w / 2));
    selPop.style.top = top + "px";
    selPop.style.left = left + "px";
  }

  function quadsFromSelection(s) {
    const byPage = new Map();
    for (const span of s.spans) {
      const t = span.firstChild;
      if (!t) continue;
      const sub = document.createRange();
      sub.setStart(t, s.range.startContainer === t ? s.range.startOffset : 0);
      sub.setEnd(t, s.range.endContainer === t ? s.range.endOffset : t.length);
      const rects = [...sub.getClientRects()];
      if (!rects.length) continue;
      const pageEl = span.closest(".page");
      const pr = pageEl.getBoundingClientRect();
      const x0 = (Math.min(...rects.map((r) => r.left)) - pr.left) / zoom;
      const x1 = (Math.max(...rects.map((r) => r.right)) - pr.left) / zoom;
      if (x1 - x0 < 0.5) continue;
      const y0 = +span.dataset.y;
      const y1 = y0 + +span.dataset.h;
      const i = +pageEl.dataset.i;
      if (!byPage.has(i)) byPage.set(i, []);
      byPage.get(i).push([x0, y0, x1, y0, x0, y1, x1, y1]);
    }
    return byPage;
  }

  async function applyAnnot(kind, colorName) {
    const s = selectedSpans();
    if (!s) return;
    if (!requireAdvanced("Chú thích")) {
      hideSel();
      return;
    }
    const byPage = quadsFromSelection(s);
    getSelection().removeAllRanges();
    hideSel();
    if (!byPage.size) return;
    try {
      for (const [i, quads] of byPage) {
        await engine.highlight(i, quads, kind, COLORS[colorName]);
        const p = pageEls[i];
        p.rendered = null; // re-render with the new annotation baked in
        near.add(i);
      }
      dirty = true;
      pump();
      persistSoon();
      toast("Đã thêm chú thích");
    } catch (e) {
      console.error(e);
      toast("Không thêm được chú thích: " + e.message);
    }
  }

  function annotateHint() {
    if (!requireAdvanced("Chú thích")) return;
    toast("Bôi chọn chữ trong tài liệu rồi chọn Tô sáng / Gạch chân / Gạch ngang");
  }

  function persistSoon() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(async () => {
      try {
        const buf = await engine.save();
        await onChanged?.(docMeta, new Blob([buf], { type: "application/pdf" }));
        dirty = false;
      } catch (e) {
        console.error("save failed", e);
      }
    }, 1200);
  }

  async function download() {
    try {
      const buf = await engine.save();
      const blob = new Blob([buf], { type: "application/pdf" });
      const a = h("a", { href: URL.createObjectURL(blob), download: (docMeta.name || "document").replace(/\.pdf$/i, "") + "-H2X.pdf" });
      document.body.append(a);
      a.click();
      setTimeout(() => {
        URL.revokeObjectURL(a.href);
        a.remove();
      }, 4000);
    } catch (e) {
      toast("Không lưu được: " + e.message);
    }
  }

  /* ------------------------------------------------------------ panels */
  function showMore() {
    sheet((close) => [
      h("h2", {}, "Tài liệu"),
      h("div", { class: "menu" }, [
        h("button", { onclick: () => { close(); present(); } }, [h("span", { html: icon.present }), "Trình chiếu"]),
        h("button", { onclick: () => { close(); download(); } }, [h("span", { html: icon.save }), "Lưu bản PDF về máy"]),
        h("button", { onclick: () => { close(); setZoom(fitZoom()); } }, [h("span", { html: icon.pages }), "Vừa chiều ngang"]),
      ]),
    ]);
  }

  function showPages() {
    let mode = "pages";
    const body = h("div");
    const tabs = h("div", { class: "tabs" });
    const thumbUrls = [];
    const draw = () => {
      body.replaceChildren();
      for (const b of tabs.children) b.classList.toggle("on", b.dataset.m === mode);
      if (mode === "pages") {
        const grid = h("div", { class: "thumbs" });
        const tio = new IntersectionObserver(
          (es) => {
            for (const e of es) if (e.isIntersecting) { tio.unobserve(e.target); queue.push(e.target); }
            runQueue();
          },
          { root: null }
        );
        const queue = [];
        let busy = false;
        const runQueue = async () => {
          if (busy) return;
          busy = true;
          while (queue.length) {
            const el = queue.shift();
            if (!el.isConnected) continue;
            try {
              const jpg = await engine.thumb(+el.dataset.i, 180);
              const url = URL.createObjectURL(new Blob([jpg], { type: "image/jpeg" }));
              thumbUrls.push(url);
              el.querySelector(".im").append(h("img", { src: url, alt: "" }));
            } catch (e) {}
          }
          busy = false;
        };
        for (let i = 0; i < pageEls.length; i++) {
          const t = h("div", { class: "t" + (i === current ? " cur" : ""), "data-i": i, onclick: () => { closeSheet(); gotoPage(i); } }, [h("div", { class: "im" }), String(i + 1)]);
          grid.append(t);
          tio.observe(t);
        }
        body.append(grid);
      } else {
        const ol = h("div", { class: "outline" });
        if (!info.outline.length) ol.append(h("p", {}, "Tài liệu này không có mục lục."));
        for (const o of info.outline) {
          ol.append(h("button", { style: `padding-left:${6 + o.depth * 16}px`, onclick: () => { closeSheet(); if (o.page >= 0) gotoPage(o.page); } }, [o.title || "(không tên)", o.page >= 0 ? h("span", {}, String(o.page + 1)) : null]));
        }
        body.append(ol);
      }
    };
    let closeSheet = () => {};
    closeSheet = sheet(
      () => {
        for (const [m, label] of [["pages", "Trang"], ["outline", "Mục lục"]]) tabs.append(h("button", { class: "chip", "data-m": m, onclick: () => { mode = m; draw(); } }, label));
        const goto = h("input", { class: "field", type: "number", min: 1, max: pageEls.length, placeholder: `Đi tới trang (1–${pageEls.length})`, onkeydown: (e) => { if (e.key === "Enter" && goto.value) { closeSheet(); gotoPage(+goto.value - 1); } } });
        draw();
        return [h("h2", {}, "Trang"), goto, tabs, body];
      },
      { onClose: () => thumbUrls.forEach((u) => URL.revokeObjectURL(u)) }
    );
  }

  /* ------------------------------------------------------ presentation */
  async function present() {
    if (!info || flags.presenting) return;
    flags.presenting = true;
    hideSel();
    let i = current;
    const cv = h("canvas");
    const ov = h("div", { class: "present" }, cv);
    document.body.append(ov);
    try {
      await ov.requestFullscreen?.();
    } catch (e) {}
    history.pushState({ present: 1 }, "");
    let token = 0;
    const show = async () => {
      const my = ++token;
      const pg = info.pages[i];
      const fit = Math.min(innerWidth / pg.w, innerHeight / pg.h);
      let s = fit * Math.min(window.devicePixelRatio || 1, 2);
      if (pg.w * s * pg.h * s > MAX_PIXELS) s = Math.sqrt(MAX_PIXELS / (pg.w * pg.h));
      const r = await engine.render(i, s);
      if (my !== token) return;
      cv.width = r.width;
      cv.height = r.height;
      cv.getContext("2d").putImageData(new ImageData(new Uint8ClampedArray(r.data), r.width, r.height), 0, 0);
      cv.style.width = Math.round(pg.w * fit) + "px";
      cv.style.height = Math.round(pg.h * fit) + "px";
    };
    const go = (d) => {
      const n = Math.max(0, Math.min(info.pages.length - 1, i + d));
      if (n !== i) {
        i = n;
        show();
      }
    };
    let ended = false;
    const exit = (fromPop) => {
      if (ended) return;
      ended = true;
      removeEventListener("keydown", onKey);
      removeEventListener("popstate", onPop);
      document.removeEventListener("fullscreenchange", onFs);
      ov.remove();
      flags.presenting = false;
      if (document.fullscreenElement) document.exitFullscreen?.().catch(() => {});
      if (!fromPop && history.state && history.state.present) {
        flags.ignorePop = true; // our own history.back() must not close the viewer
        history.back();
      }
      gotoPage(i);
    };
    const onKey = (e) => {
      if (["ArrowRight", "ArrowDown", "PageDown", " ", "Enter"].includes(e.key)) { e.preventDefault(); go(1); }
      else if (["ArrowLeft", "ArrowUp", "PageUp", "Backspace"].includes(e.key)) { e.preventDefault(); go(-1); }
      else if (e.key === "Escape") exit(false);
    };
    const onPop = () => exit(true); // the browser/phone Back button
    const onFs = () => { if (!document.fullscreenElement) exit(false); };
    addEventListener("keydown", onKey);
    addEventListener("popstate", onPop);
    document.addEventListener("fullscreenchange", onFs);
    let sx = null;
    ov.addEventListener("pointerdown", (e) => { sx = e.clientX; });
    ov.addEventListener("pointerup", (e) => {
      if (sx == null) return;
      const dx = e.clientX - sx;
      sx = null;
      if (Math.abs(dx) > 50) go(dx < 0 ? 1 : -1);
      else go(e.clientX > innerWidth / 3 ? 1 : -1);
    });
    show();
  }

  /* -------------------------------------------------------------- api */
  function back() {
    if (dirty) clearTimeout(saveTimer), persistNow();
    onBack();
  }
  async function persistNow() {
    try {
      const buf = await engine.save();
      await onChanged?.(docMeta, new Blob([buf], { type: "application/pdf" }));
      dirty = false;
    } catch (e) {}
  }

  function show(meta, pdfInfo) {
    docMeta = meta;
    info = pdfInfo;
    renderGen++;
    near.clear();
    hits = [];
    hitCur = -1;
    dirty = false;
    title.textContent = meta.name.replace(/\.pdf$/i, "");
    root.classList.remove("hidden", "chrome-off");
    findBar.classList.add("hidden");
    buildPages();
    zoom = fitZoom();
    applyZoomLayout();
    scroller.scrollTop = 0;
    scroller.scrollLeft = 0;
    current = 0;
    updateCurrent();
    counter.style.opacity = "1";
    pump();
  }

  function hide() {
    root.classList.add("hidden");
    renderGen++;
    for (const p of pageEls) io.unobserve(p.el);
    pageEls = [];
    pagesBox.replaceChildren();
    near.clear();
    info = null;
  }

  return { el: root, show, hide, isOpen: () => !root.classList.contains("hidden") };
}
