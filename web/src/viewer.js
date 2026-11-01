// PDF viewer — same layout as the Android app:
//   top bar    : Xong/Back · title · undo · redo · save · bookmark · more
//   bottom bar : Mục lục · Chú thích · Chỉnh sửa · Trang · Thêm  (+ page slider)
//   Chú thích  : pen, highlight, underline, strike-through, text note        (Advanced)
//   Chỉnh sửa  : image, rotate page, delete page                             (Advanced)
import { tr } from "./i18n.js";
import { h, icon, sheet, toast, flags } from "./ui.js";
import { onAccessChange, hasValidPass } from "./access.js";
import { getPref } from "./settings.js";

const MAX_PIXELS = 14e6;
const SWATCHES = [
  ["Đen", [0, 0, 0], "#111"],
  ["Đỏ", [0.9, 0.12, 0.12], "#e61f1f"],
  ["Cam", [1, 0.42, 0], "#ff6a00"],
  ["Vàng", [1, 0.85, 0.2], "#ffd633"],
  ["Xanh lá", [0.2, 0.75, 0.4], "#33bf66"],
  ["Xanh dương", [0.15, 0.45, 0.95], "#2673f2"],
  ["Hồng", [1, 0.45, 0.75], "#ff73bf"],
];
const TOOLS = {
  annot: [
    ["pen", "Bút", "draw"],
    ["highlight", "Tô sáng", "marker"],
    ["underline", "Gạch chân", "underline"],
    ["strike", "Gạch ngang", "strike"],
    ["note", "Ghi chú", "note"],
  ],
  edit: [
    ["image", "Ảnh", "image"],
    ["rotL", "Xoay trái", "rotateL"],
    ["rotR", "Xoay phải", "rotateR"],
    ["delPage", "Xóa trang", "trash"],
  ],
};

export function createViewer({ engine, onBack, onChanged, onMeta, requireAdvanced }) {
  let info = null; // { pages:[{w,h}], outline }
  let docMeta = null; // { id, name, bookmarks }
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
  let saveTimer = 0;
  let mode = null; // null | "annot" | "edit"
  let tool = null;
  let pendingImage = null;
  let stroke = null;
  const opt = { color: { pen: 1, highlight: 3, underline: 1, strike: 1, note: 0 }, penWidth: 3, opacity: 1, noteSize: 14 };
  const near = new Set();
  const coarse = matchMedia("(pointer: coarse)").matches;
  const dpr = () => Math.min(window.devicePixelRatio || 1, 3);

  /* ------------------------------------------------------------ chrome */
  const title = h("div", { class: "ttl" });
  const scroller = h("div", { class: "scroller" });
  const pagesBox = h("div", { class: "pages" });
  scroller.append(pagesBox);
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

  const backBtn = h("button", { class: "ib", html: icon.back, "aria-label": "Quay lại", onclick: () => (mode ? setMode(null) : back()) });
  const doneBtn = h("button", { class: "done hidden", onclick: () => setMode(null) }, "Xong");
  const undoBtn = h("button", { class: "ib", html: icon.undo, "aria-label": "Hoàn tác", disabled: true, onclick: () => stepHistory("undo") });
  const redoBtn = h("button", { class: "ib", html: icon.redo, "aria-label": "Làm lại", disabled: true, onclick: () => stepHistory("redo") });
  const saveBtn = h("button", { class: "ib", html: icon.save, "aria-label": "Lưu PDF", onclick: () => download() });
  const bmBtn = h("button", { class: "ib", html: icon.bookmark, "aria-label": "Dấu trang", onclick: () => toggleBookmark() });
  const zoomOut = h("button", { class: "ib zb", html: icon.minus, "aria-label": "Thu nhỏ", onclick: () => zoomBy(1 / 1.25) });
  const zoomIn = h("button", { class: "ib zb", html: icon.plus, "aria-label": "Phóng to", onclick: () => zoomBy(1.25) });
  const topbar = h("div", { class: "topbar" }, [
    backBtn,
    doneBtn,
    title,
    zoomOut,
    zoomIn,
    undoBtn,
    redoBtn,
    saveBtn,
    bmBtn,
    h("button", { class: "ib", html: icon.more, "aria-label": "Thêm", onclick: () => showMore() }),
  ]);

  // bottom bar
  const tray = h("div", { class: "tray hidden" });
  const optsRow = h("div", { class: "opts hidden" });
  const bb = (key, ic, label, locked, fn) => {
    const b = h("button", { class: "bb", "data-k": key, onclick: fn }, [h("span", { html: ic }), label, locked ? h("span", { class: "lk", html: icon.lock }) : null]);
    return b;
  };
  const bAnnot = bb("annot", icon.pen, "Chú thích", true, () => toggleMode("annot", "Chú thích"));
  const bEdit = bb("edit", icon.image, "Chỉnh sửa", true, () => toggleMode("edit", "Chỉnh sửa"));
  const slider = h("input", { type: "range", min: 1, max: 1, value: 1, class: "pslider", "aria-label": "Trang" });
  const pill = h("div", { class: "ppill" }, "1 / 1");
  slider.addEventListener("input", () => gotoPage(+slider.value - 1, true));
  const bbar = h("div", { class: "bbar" }, [
    tray,
    optsRow,
    h("div", { class: "brow" }, [bb("toc", icon.toc, "Mục lục", false, () => showNav("outline")), bAnnot, bEdit, bb("pages", icon.pages, "Trang", false, () => showNav("pages")), bb("more", icon.more, "Thêm", false, () => showMore())]),
    h("div", { class: "srow" }, [slider, pill]),
  ]);
  const syncLock = () => {
    for (const k of ["annot", "edit"]) root.querySelector(`.bb[data-k="${k}"] .lk`)?.classList.toggle("hidden", hasValidPass());
  };
  onAccessChange(syncLock);

  /* --------------------------------------- desktop layout (Foxit-style) */
  // Wide screens get: document tabs, a ribbon with big labelled buttons, a docked side panel
  // and a status bar. Phones/narrow windows keep the top/bottom bars above.
  let rtab = "home";
  let sideTab = null;
  let sideNav = null;
  let lastBm = false;
  const deskMq = matchMedia("(min-width: 1000px)");

  const docTabTitle = h("span", { class: "dt-name" });
  const deskTabs = h("div", { class: "dtabs" }, [
    h("button", { class: "dtab", onclick: () => back() }, [h("span", { html: icon.folder }), "Thư viện"]),
    h("div", { class: "dtab on" }, [docTabTitle, h("button", { class: "dt-x", "aria-label": "Đóng", html: icon.close, onclick: () => back() })]),
  ]);
  const ribbonTabs = h("div", { class: "rtabs" });
  const ribbonPanel = h("div", { class: "rpanel" });
  const desktop = h("div", { class: "desktop" }, [deskTabs, ribbonTabs, ribbonPanel]);

  const rb = (ic, label, fn, o = {}) =>
    h("button", { class: "rbtn" + (o.on ? " on" : ""), disabled: o.disabled, title: tr(label), onclick: fn }, [h("span", { html: ic }), h("span", { class: "rl" }, label)]);
  const rgroup = (kids, cls = "") => h("div", { class: "rgroup " + cls }, kids.flat().filter(Boolean));

  function deskTab(k) {
    if (k === "annot" || k === "edit") {
      if (mode === k) return;
      const label = k === "annot" ? "Chú thích" : "Chỉnh sửa";
      if (!requireAdvanced(label, () => setMode(k))) return;
      setMode(k);
    } else {
      rtab = k;
      setMode(null);
    }
  }

  function renderRibbon() {
    const tabs = [["home", "Trang chủ"], ["annot", "Chú thích"], ["edit", "Chỉnh sửa"], ["view", "Xem"]];
    ribbonTabs.replaceChildren(
      ...tabs.map(([k, label]) =>
        h("button", { class: "rtab" + (rtab === k ? " on" : ""), onclick: () => deskTab(k) }, [label, (k === "annot" || k === "edit") && !hasValidPass() ? h("span", { class: "lk", html: icon.lock }) : null])
      )
    );
    const g = [];
    if (rtab === "home") {
      const bm = isBookmarked(current);
      g.push(
        rgroup([rb(icon.undo, "Hoàn tác", () => stepHistory("undo"), { disabled: undoBtn.disabled }), rb(icon.redo, "Làm lại", () => stepHistory("redo"), { disabled: redoBtn.disabled }), rb(icon.save, "Lưu PDF", () => download())]),
        rgroup([rb(icon.find, "Tìm", () => toggleFind(true)), rb(bm ? icon.bookmarkOn : icon.bookmark, "Dấu trang", () => toggleBookmark(), { on: bm })]),
        rgroup([rb(icon.present, "Trình chiếu", () => present())])
      );
    } else if (rtab === "view") {
      g.push(
        rgroup([rb(icon.plus, "Phóng to", () => zoomBy(1.25)), rb(icon.minus, "Thu nhỏ", () => zoomBy(1 / 1.25))]),
        rgroup([rb(icon.fitw, "Vừa ngang", () => setZoom(fitZoom())), rb(icon.fitp, "Vừa trang", () => setZoom(fitPageZoom()))]),
        rgroup([rb(icon.present, "Trình chiếu", () => present())])
      );
    } else if (mode === rtab) {
      g.push(rgroup(TOOLS[mode].map(([key, label, ic]) => rb(icon[ic], label, () => setTool(key), { on: tool === key }))));
      const nodes = optionNodes();
      if (nodes.length) g.push(rgroup(nodes, "ropts"));
    } else {
      g.push(h("div", { class: "rhint" }, "Đăng nhập tài khoản GHM để dùng chức năng này."));
    }
    ribbonPanel.replaceChildren(...g);
  }

  const sideStrip = h("div", { class: "sidestrip" });
  const sidePanel = h("div", { class: "sidepanel hidden" });
  function renderSide() {
    sideStrip.replaceChildren(
      ...[["pages", icon.pages, "Trang"], ["outline", icon.toc, "Mục lục"], ["bookmarks", icon.bookmark, "Dấu trang"], ["find", icon.find, "Tìm"]].map(([k, ic, label]) =>
        h("button", { class: "sbtn" + (sideTab === k ? " on" : ""), title: label, "aria-label": label, html: ic, onclick: () => toggleSide(k) })
      )
    );
  }
  function toggleSide(k) {
    if (k === "find") return toggleFind(true);
    sideTab = sideTab === k ? null : k;
    refreshSide();
  }
  function refreshSide() {
    sideNav?.dispose();
    sideNav = null;
    sidePanel.replaceChildren();
    sidePanel.classList.toggle("hidden", !sideTab);
    renderSide();
    if (!sideTab || !info) return;
    const label = { pages: "Trang", outline: "Mục lục", bookmarks: "Dấu trang" }[sideTab];
    sideNav = makeNav(sideTab, (i) => gotoPage(i));
    sideNav.mark(current);
    sidePanel.append(h("div", { class: "sp-head" }, [label, h("button", { class: "ib", "aria-label": "Đóng", html: icon.close, onclick: () => toggleSide(sideTab) })]), sideNav.body);
  }

  // status bar: page navigation (left) · fit buttons and zoom (right)
  const pgInput = h("input", { class: "pgin", type: "number", min: 1, value: 1, "aria-label": "Trang" });
  const pgTotal = h("span", { class: "pgtot" }, "/ 1");
  const goInput = () => pgInput.value && gotoPage(+pgInput.value - 1);
  pgInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      goInput();
      pgInput.blur();
    }
  });
  pgInput.addEventListener("change", goInput);
  const zRange = h("input", { class: "zrange", type: "range", min: 25, max: 400, value: 100, "aria-label": "Phóng to" });
  zRange.addEventListener("input", () => setZoom(+zRange.value / 75));
  const zPct = h("span", { class: "zpct" }, "100%");
  const sb = (ic, label, fn) => h("button", { class: "sb", title: label, "aria-label": label, html: ic, onclick: fn });
  const deskStatus = h("div", { class: "deskstatus" }, [
    sb(icon.first, "Trang đầu", () => gotoPage(0)),
    sb(icon.back, "Trang trước", () => gotoPage(current - 1)),
    pgInput,
    pgTotal,
    sb(icon.next, "Trang sau", () => gotoPage(current + 1)),
    sb(icon.last, "Trang cuối", () => gotoPage(pageEls.length - 1)),
    h("div", { class: "grow" }),
    sb(icon.fitw, "Vừa ngang", () => setZoom(fitZoom())),
    sb(icon.fitp, "Vừa trang", () => setZoom(fitPageZoom())),
    sb(icon.minus, "Thu nhỏ", () => zoomBy(1 / 1.25)),
    zRange,
    sb(icon.plus, "Phóng to", () => zoomBy(1.25)),
    zPct,
  ]);
  function updateZoomUi() {
    zRange.value = String(Math.round(zoom * 75));
    zPct.textContent = Math.round(zoom * 75) + "%";
  }
  function fitPageZoom() {
    const maxW = Math.max(...info.pages.map((p) => p.w));
    const maxH = Math.max(...info.pages.map((p) => p.h));
    return Math.max(0.2, Math.min(6, (scroller.clientWidth - 24) / maxW, (scroller.clientHeight - 24) / maxH));
  }
  const root = h("div", { class: "view viewer hidden" }, [desktop, h("div", { class: "deskbody" }, [sideStrip, sidePanel, scroller, findBar]), deskStatus, topbar, bbar, selPop]);
  const applyDesk = () => {
    const was = root.classList.contains("desk");
    root.classList.toggle("desk", deskMq.matches);
    if (was !== deskMq.matches && info) {
      setTimeout(() => {
        zoom = fitZoom();
        applyZoomLayout();
        pumpLater();
      }, 0);
    }
  };
  applyDesk();
  deskMq.addEventListener("change", applyDesk);
  onAccessChange(() => renderRibbon());
  setTimeout(syncLock, 0);

  /* ------------------------------------------------------------ layout */
  function fitZoom() {
    const maxW = Math.max(...info.pages.map((p) => p.w));
    const avail = Math.min(scroller.clientWidth - 24, 1000);
    return Math.max(0.2, Math.min(6, avail / maxW));
  }

  function buildPages() {
    for (const p of pageEls) io.unobserve(p.el);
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
    slider.max = String(Math.max(1, pageEls.length));
  }

  function applyZoomLayout() {
    info.pages.forEach((pg, i) => {
      const p = pageEls[i];
      p.el.style.width = pg.w * zoom + "px";
      p.el.style.height = pg.h * zoom + "px";
      p.tl.style.transform = `scale(${zoom})`;
      p.ov.style.transform = `scale(${zoom})`;
    });
    updateZoomUi();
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

  function invalidate(i, withText) {
    const p = pageEls[i];
    if (!p) return;
    p.rendered = null;
    if (withText) p.textDone = false;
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
        let s = z * dpr();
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
    const widths = spans.map((s) => s.offsetWidth);
    spans.forEach((s, k) => {
      const want = +s.dataset.w;
      if (widths[k] > 0 && want > 0) s.style.transform = `scaleX(${want / widths[k]})`;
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
    pill.textContent = `${current + 1} / ${pageEls.length}`;
    slider.value = String(current + 1);
    bmBtn.innerHTML = isBookmarked(current) ? icon.bookmarkOn : icon.bookmark;
    bmBtn.classList.toggle("hot", isBookmarked(current));
    if (document.activeElement !== pgInput) pgInput.value = String(current + 1);
    pgInput.max = String(pageEls.length);
    pgTotal.textContent = "/ " + pageEls.length;
    sideNav?.mark(current);
    const bm = isBookmarked(current);
    if (bm !== lastBm) {
      lastBm = bm;
      renderRibbon();
    }
  }

  scroller.addEventListener(
    "scroll",
    () => {
      updateCurrent();
      pump();
    },
    { passive: true }
  );

  function gotoPage(i, fromSlider) {
    i = Math.max(0, Math.min(pageEls.length - 1, i));
    const sr = scroller.getBoundingClientRect();
    const r = pageEls[i].el.getBoundingClientRect();
    scroller.scrollTop += r.top - sr.top - (root.classList.contains("desk") ? 12 : 64);
    current = i;
    if (!fromSlider) updateCurrent();
    else {
      pill.textContent = `${i + 1} / ${pageEls.length}`;
    }
  }

  /* ----------------------------------------------------------- bookmarks */
  const isBookmarked = (i) => !!(docMeta && docMeta.bookmarks && docMeta.bookmarks.includes(i));
  function toggleBookmark() {
    if (!docMeta) return;
    const b = (docMeta.bookmarks = docMeta.bookmarks || []);
    const k = b.indexOf(current);
    if (k >= 0) b.splice(k, 1);
    else b.push(current), b.sort((x, y) => x - y);
    onMeta?.(docMeta);
    updateCurrent();
    if (sideTab === "bookmarks") refreshSide();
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

  // tap toggles the bars on touch screens (not while a tool is open)
  scroller.addEventListener("click", () => {
    if (!coarse || mode) return;
    const sel = getSelection();
    if (sel && !sel.isCollapsed) return;
    root.classList.toggle("chrome-off");
  });

  window.addEventListener("keydown", (e) => {
    if (root.classList.contains("hidden") || flags.presenting) return;
    const k = e.key.toLowerCase();
    if ((e.ctrlKey || e.metaKey) && k === "f") {
      e.preventDefault();
      toggleFind(true);
    } else if ((e.ctrlKey || e.metaKey) && (e.key === "+" || e.key === "=")) {
      e.preventDefault();
      zoomBy(1.25);
    } else if ((e.ctrlKey || e.metaKey) && e.key === "-") {
      e.preventDefault();
      zoomBy(1 / 1.25);
    } else if ((e.ctrlKey || e.metaKey) && k === "z" && !undoBtn.disabled && document.activeElement?.tagName !== "INPUT") {
      e.preventDefault();
      stepHistory(e.shiftKey ? "redo" : "undo");
    } else if ((e.ctrlKey || e.metaKey) && k === "y" && !redoBtn.disabled) {
      e.preventDefault();
      stepHistory("redo");
    } else if (e.key === "Escape") {
      if (!findBar.classList.contains("hidden")) toggleFind(false);
      else if (mode) setMode(null);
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
    if (!hits.length) findCount.textContent = tr("Không thấy");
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

  /* ------------------------------------------------- tools: mode / tray */
  function toggleMode(m, label) {
    if (mode === m) return setMode(null);
    if (!requireAdvanced(label, () => setMode(m))) return;
    setMode(m);
  }

  function setMode(m) {
    mode = m;
    if (m) rtab = m;
    else if (rtab === "annot" || rtab === "edit") rtab = "home";
    tool = null;
    pendingImage = null;
    stroke = null;
    hideSel();
    root.classList.remove("chrome-off");
    renderTray();
  }

  function setTool(t) {
    tool = tool === t ? null : t;
    pendingImage = null;
    if (tool === "rotL" || tool === "rotR" || tool === "delPage") {
      const a = tool;
      tool = null;
      renderTray();
      return pageAction(a);
    }
    if (tool === "image") pickImage();
    renderTray();
  }

  function optionNodes() {
    if (!tool) return [];
    if (tool === "image") return [h("span", { class: "hint" }, pendingImage ? "Chạm vào trang để đặt ảnh" : "Chọn một ảnh…"), h("button", { class: "chip", onclick: pickImage }, "Chọn ảnh khác")];
    if (!["pen", "highlight", "underline", "strike", "note"].includes(tool)) return [];
    const sw = h("div", { class: "swatches" });
    SWATCHES.forEach(([name, , css], k) => {
      sw.append(h("button", { class: "sw2" + (opt.color[tool] === k ? " on" : ""), title: name, style: `background:${css}`, onclick: () => { opt.color[tool] = k; renderTray(); } }));
    });
    const out = [sw];
    if (tool === "pen") out.push(rangeCtl("Độ dày", 1, 14, opt.penWidth, (v) => (opt.penWidth = v)));
    if (tool === "highlight") out.push(rangeCtl("Độ đậm", 20, 100, Math.round(opt.opacity * 100), (v) => (opt.opacity = v / 100)));
    if (tool === "note") out.push(rangeCtl("Cỡ chữ", 9, 40, opt.noteSize, (v) => (opt.noteSize = v)));
    return out;
  }

  function renderTray() {
    renderRibbon();
    root.dataset.tool = tool || "";
    root.dataset.mode = mode || "";
    root.classList.toggle("tool-pen", tool === "pen");
    root.classList.toggle("tool-place", tool === "note" || tool === "image");
    root.classList.toggle("tool-markup", tool === "highlight" || tool === "underline" || tool === "strike");
    doneBtn.classList.toggle("hidden", !mode);
    backBtn.classList.toggle("hidden", !!mode);
    bAnnot.classList.toggle("on", mode === "annot");
    bEdit.classList.toggle("on", mode === "edit");
    tray.replaceChildren();
    optsRow.replaceChildren();
    tray.classList.toggle("hidden", !mode);
    if (!mode) {
      optsRow.classList.add("hidden");
      return;
    }
    for (const [key, label, ic] of TOOLS[mode]) {
      tray.append(h("button", { class: "tb" + (tool === key ? " on" : ""), onclick: () => setTool(key) }, [h("span", { html: icon[ic] }), label]));
    }
    const nodes = optionNodes();
    optsRow.classList.toggle("hidden", !nodes.length);
    optsRow.append(...nodes);
  }

  function rangeCtl(label, min, max, val, set) {
    const out = h("span", { class: "rv" }, String(val));
    const r = h("input", { type: "range", min, max, value: val });
    r.addEventListener("input", () => {
      set(+r.value);
      out.textContent = r.value;
    });
    return h("label", { class: "rc" }, [label, r, out]);
  }

  const colorOf = (t) => SWATCHES[opt.color[t] ?? 0][1];

  /* ------------------------------------------------- tools: edit actions */
  function setUndo(r) {
    if (r && "canUndo" in r) {
      undoBtn.disabled = !r.canUndo;
      redoBtn.disabled = !r.canRedo;
      renderRibbon();
    }
  }

  function applyInfo(r) {
    // page set changed (rotate / delete / undo of those): rebuild the page list
    const same = r.pages.length === info.pages.length && r.pages.every((p, i) => p.w === info.pages[i].w && p.h === info.pages[i].h);
    info = { ...info, pages: r.pages, outline: r.outline && r.outline.length ? r.outline : info.outline };
    renderGen++;
    if (same) {
      pageEls.forEach((_, i) => invalidate(i, true));
    } else {
      const keep = Math.min(current, r.pages.length - 1);
      near.clear();
      buildPages();
      zoom = Math.min(zoom, 8);
      applyZoomLayout();
      requestAnimationFrame(() => {
        gotoPage(keep);
        pump();
      });
    }
    pump();
    if (sideTab === "pages" || sideTab === "outline" || sideTab === "bookmarks") refreshSide();
  }

  async function edit(fn, pages) {
    try {
      const r = await fn();
      setUndo(r);
      persistSoon();
      if (r && r.pages) applyInfo(r);
      else for (const i of pages || []) invalidate(i, false);
      pump();
      return true;
    } catch (e) {
      console.error(e);
      toast("Không thực hiện được: " + (e.message || e));
      return false;
    }
  }

  async function stepHistory(which) {
    if (!requireAdvanced("Chỉnh sửa", () => {})) return;
    await edit(() => engine[which](), []);
  }

  function pageAction(a) {
    if (a === "rotL") return edit(() => engine.rotate(current, -90));
    if (a === "rotR") return edit(() => engine.rotate(current, 90));
    if (a === "delPage") {
      if (pageEls.length <= 1) return toast("Không thể xóa trang duy nhất");
      sheet((close) => [
        h("h2", {}, "Xóa trang"),
        h("p", {}, `Xóa trang ${current + 1} khỏi tài liệu? Bạn có thể hoàn tác bằng nút ↶.`),
        h("button", { class: "pill danger-fill", onclick: () => { close(); edit(() => engine.deletePage(current)); } }, "Xóa trang " + (current + 1)),
        h("button", { class: "pill ghost", onclick: close }, "Hủy"),
      ]);
    }
  }

  function pickImage() {
    const input = h("input", { type: "file", accept: "image/png,image/jpeg", class: "hidden" });
    document.body.append(input);
    input.addEventListener("change", async () => {
      const f = input.files[0];
      input.remove();
      if (!f) return;
      try {
        const buf = await f.arrayBuffer();
        const bmp = await createImageBitmap(new Blob([buf]));
        pendingImage = { buf, w: bmp.width, h: bmp.height };
        bmp.close?.();
        renderTray();
        toast("Chạm vào trang để đặt ảnh");
      } catch (e) {
        toast("Chỉ dùng được ảnh PNG hoặc JPG");
      }
    });
    input.addEventListener("cancel", () => input.remove());
    input.click();
  }

  /* ----------------------------------- tools: pen / note / image on pages */
  const ptOf = (e, pe) => {
    const r = pe.getBoundingClientRect();
    return [(e.clientX - r.left) / zoom, (e.clientY - r.top) / zoom];
  };

  function drawCanvas(pe) {
    let c = pe.querySelector("canvas.draw");
    if (!c) {
      c = h("canvas", { class: "draw" });
      const w = pe.clientWidth;
      const hh = pe.clientHeight;
      c.width = Math.round(w * dpr());
      c.height = Math.round(hh * dpr());
      pe.append(c);
    }
    return c;
  }

  pagesBox.addEventListener("pointerdown", (e) => {
    if (!mode || !tool) return;
    const pe = e.target.closest(".page");
    if (!pe) return;
    const i = +pe.dataset.i;
    if (tool === "pen") {
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      stroke = { i, pe, pts: [ptOf(e, pe)], canvas: drawCanvas(pe), id: e.pointerId };
      paintStroke();
    } else if (tool === "note" || tool === "image") {
      stroke = { i, pe, place: true, x: e.clientX, y: e.clientY, id: e.pointerId };
    }
  });

  pagesBox.addEventListener("pointermove", (e) => {
    if (!stroke || stroke.id !== e.pointerId || stroke.place) return;
    const p = ptOf(e, stroke.pe);
    const last = stroke.pts[stroke.pts.length - 1];
    if (Math.hypot(p[0] - last[0], p[1] - last[1]) < 0.4) return;
    stroke.pts.push(p);
    paintStroke();
  });

  function paintStroke() {
    const { canvas, pts } = stroke;
    const ctx = canvas.getContext("2d");
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.setTransform(dpr(), 0, 0, dpr(), 0, 0);
    const c = colorOf("pen").map((v) => Math.round(v * 255));
    ctx.strokeStyle = `rgb(${c})`;
    ctx.lineWidth = opt.penWidth * zoom;
    ctx.lineCap = ctx.lineJoin = "round";
    ctx.beginPath();
    pts.forEach(([x, y], k) => (k ? ctx.lineTo(x * zoom, y * zoom) : ctx.moveTo(x * zoom, y * zoom)));
    if (pts.length === 1) ctx.lineTo(pts[0][0] * zoom + 0.1, pts[0][1] * zoom);
    ctx.stroke();
  }

  const endStroke = async (e) => {
    if (!stroke || stroke.id !== e.pointerId) return;
    const s = stroke;
    stroke = null;
    if (s.place) {
      if (Math.hypot(e.clientX - s.x, e.clientY - s.y) > 8) return; // it was a scroll, not a tap
      const [x, y] = ptOf(e, s.pe);
      return tool === "note" ? placeNote(s.i, x, y) : placeImage(s.i, x, y);
    }
    const pts = s.pts.length === 1 ? [s.pts[0], [s.pts[0][0] + 0.1, s.pts[0][1]]] : s.pts;
    const ok = await edit(() => engine.ink(s.i, [pts], colorOf("pen"), opt.penWidth, 1), [s.i]);
    if (ok) {
      // keep the stroke on screen until the page has been re-rendered with it
      const wait = () => (pageEls[s.i] && pageEls[s.i].rendered !== zoom ? setTimeout(wait, 60) : s.canvas.remove());
      wait();
    } else s.canvas.remove();
  };
  pagesBox.addEventListener("pointerup", endStroke);
  pagesBox.addEventListener("pointercancel", (e) => {
    if (stroke && stroke.canvas) stroke.canvas.remove();
    stroke = null;
  });

  function placeNote(i, x, y) {
    const ta = h("textarea", { class: "field ta", rows: 4, placeholder: "Nội dung ghi chú…" });
    sheet((close) => [
      h("h2", {}, "Ghi chú"),
      ta,
      h("button", { class: "pill", onclick: async () => {
        const text = ta.value.trim();
        if (!text) return close();
        close();
        const size = opt.noteSize;
        const lines = text.split("\n");
        const w = Math.min(260, Math.max(70, Math.max(...lines.map((l) => l.length)) * size * 0.55 + 14));
        const cpl = Math.max(4, Math.floor((w - 10) / (size * 0.55)));
        const nl = lines.reduce((a, l) => a + Math.max(1, Math.ceil(l.length / cpl)), 0);
        const hh = nl * size * 1.25 + 10;
        const pg = info.pages[i];
        const x0 = Math.max(2, Math.min(pg.w - w - 2, x));
        const y0 = Math.max(2, Math.min(pg.h - hh - 2, y));
        await edit(() => engine.freetext(i, [x0, y0, x0 + w, y0 + hh], text, size, colorOf("note"), null), [i]);
      } }, "Thêm ghi chú"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => ta.focus(), 80);
  }

  async function placeImage(i, x, y) {
    if (!pendingImage) return pickImage();
    const { buf, w, h: ih } = pendingImage;
    const pg = info.pages[i];
    const W = Math.min(180, pg.w * 0.6);
    const H = (W * ih) / w;
    const x0 = Math.max(2, Math.min(pg.w - W - 2, x - W / 2));
    const y0 = Math.max(2, Math.min(pg.h - H - 2, y - H / 2));
    const copy = buf.slice(0);
    await edit(() => engine.stamp(i, [x0, y0, x0 + W, y0 + H], copy), [i]);
  }

  /* --------------------------------------------- selection → markup tools */
  function hideSel() {
    selPop.classList.add("hidden");
  }

  document.addEventListener("selectionchange", () => {
    if (root.classList.contains("hidden")) return;
    clearTimeout(selTimer);
    selTimer = setTimeout(onSelectionSettled, coarse ? 650 : 260);
  });

  function selectedSpans() {
    const sel = getSelection();
    if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
    const range = sel.getRangeAt(0);
    if (!scroller.contains(range.commonAncestorContainer)) return null;
    const spans = [...scroller.querySelectorAll(".tl span")].filter((s) => range.intersectsNode(s));
    return spans.length ? { range, spans } : null;
  }

  function onSelectionSettled() {
    const s = selectedSpans();
    if (!s) return hideSel();
    if (mode === "annot" && (tool === "highlight" || tool === "underline" || tool === "strike")) {
      hideSel();
      return applyMarkup(tool, s); // a markup tool is open: apply straight away
    }
    showSelPopup(s);
  }

  function showSelPopup(s) {
    const rects = s.range.getClientRects();
    if (!rects.length) return hideSel();
    const r = coarse ? rects[rects.length - 1] : rects[0];
    selPop.replaceChildren(
      ...[
        ["highlight", "Tô sáng"],
        ["underline", "Gạch chân"],
        ["strike", "Gạch ngang"],
      ].map(([kind, label]) =>
        h("button", { onpointerdown: (e) => e.preventDefault(), onclick: () => quickMarkup(kind) }, [
          h("span", { class: "sw", style: `background:${SWATCHES[kind === "highlight" ? 3 : 1][2]}` }),
          label,
        ])
      )
    );
    selPop.classList.remove("hidden");
    const w = selPop.offsetWidth;
    const hgt = selPop.offsetHeight;
    let top = coarse ? r.bottom + 14 : r.top - hgt - 10;
    if (top < 70) top = r.bottom + 14;
    if (top > innerHeight - hgt - 10) top = innerHeight - hgt - 10;
    selPop.style.top = top + "px";
    selPop.style.left = Math.max(8, Math.min(innerWidth - w - 8, r.left + r.width / 2 - w / 2)) + "px";
  }

  function quickMarkup(kind) {
    const s = selectedSpans();
    if (!s) return;
    if (!requireAdvanced("Chú thích", () => {})) return hideSel();
    applyMarkup(kind, s, true);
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

  async function applyMarkup(kind, s, quick) {
    const byPage = quadsFromSelection(s);
    getSelection().removeAllRanges();
    hideSel();
    if (!byPage.size) return;
    const color = quick ? SWATCHES[kind === "highlight" ? 3 : 1][1] : colorOf(kind);
    const opacity = !quick && kind === "highlight" ? opt.opacity : 1;
    for (const [i, quads] of byPage) {
      await edit(() => engine.markup(i, quads, kind, color, opacity), [i]);
    }
  }

  /* ------------------------------------------------------------ saving */
  function persistSoon() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(persistNow, 1200);
  }

  async function persistNow() {
    clearTimeout(saveTimer);
    try {
      const buf = await engine.save();
      await onChanged?.(docMeta, new Blob([buf], { type: "application/pdf" }));
    } catch (e) {
      console.error("save failed", e);
    }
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
      toast("Đã lưu bản PDF về máy");
    } catch (e) {
      toast("Không lưu được: " + e.message);
    }
  }

  /* ------------------------------------------------------------ panels */
  function showMore() {
    sheet((close) => [
      h("h2", {}, "Thêm"),
      h("div", { class: "menu" }, [
        h("button", { onclick: () => { close(); toggleFind(true); } }, [h("span", { html: icon.find }), "Tìm trong tài liệu"]),
        h("button", { onclick: () => { close(); present(); } }, [h("span", { html: icon.present }), "Trình chiếu"]),
        h("button", { onclick: () => { close(); download(); } }, [h("span", { html: icon.save }), "Lưu bản PDF về máy"]),
        h("button", { onclick: () => { close(); setZoom(fitZoom()); } }, [h("span", { html: icon.pages }), "Vừa chiều ngang"]),
        h("button", { onclick: () => { close(); zoomBy(1.25); } }, [h("span", { html: icon.plus }), "Phóng to"]),
        h("button", { onclick: () => { close(); zoomBy(1 / 1.25); } }, [h("span", { html: icon.minus }), "Thu nhỏ"]),
      ]),
    ]);
  }

  // Contents / page thumbnails / bookmarks. Used by the bottom sheet (phone) and the docked
  // side panel (desktop); pick(i) is what happens when a page is chosen.
  function makeNav(start, pick) {
    let tab = start;
    const body = h("div", { class: "navbody" });
    const urls = [];
    let tio = null;
    const dispose = () => {
      tio?.disconnect();
      tio = null;
      urls.forEach((u) => URL.revokeObjectURL(u));
      urls.length = 0;
    };
    const mark = (cur) => {
      for (const t of body.querySelectorAll(".thumbs .t")) t.classList.toggle("cur", +t.dataset.i === cur);
    };
    const draw = (t) => {
      tab = t || tab;
      dispose();
      body.replaceChildren();
      if (tab === "pages") {
        const grid = h("div", { class: "thumbs" });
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
              urls.push(url);
              el.querySelector(".im").append(h("img", { src: url, alt: "" }));
            } catch (e) {}
          }
          busy = false;
        };
        tio = new IntersectionObserver((es) => {
          for (const e of es)
            if (e.isIntersecting) {
              tio.unobserve(e.target);
              queue.push(e.target);
            }
          runQueue();
        });
        for (let i = 0; i < pageEls.length; i++) {
          const el = h("div", { class: "t" + (i === current ? " cur" : ""), "data-i": i, onclick: () => pick(i) }, [h("div", { class: "im" }), String(i + 1)]);
          grid.append(el);
          tio.observe(el);
        }
        body.append(grid);
      } else if (tab === "outline") {
        const ol = h("div", { class: "outline" });
        if (!info.outline.length) ol.append(h("p", {}, "Tài liệu này không có mục lục."));
        for (const o of info.outline) {
          ol.append(h("button", { style: `padding-left:${6 + o.depth * 16}px`, onclick: () => { if (o.page >= 0) pick(o.page); } }, [o.title || "(không tên)", o.page >= 0 ? h("span", {}, String(o.page + 1)) : null]));
        }
        body.append(ol);
      } else {
        const ol = h("div", { class: "outline" });
        const bms = (docMeta.bookmarks || []).filter((i) => i < pageEls.length);
        if (!bms.length) ol.append(h("p", {}, "Chưa có dấu trang. Bấm biểu tượng dấu trang ở thanh trên để đánh dấu trang đang xem."));
        for (const i of bms) ol.append(h("button", { onclick: () => pick(i) }, ["Trang " + (i + 1), h("span", {}, "›")]));
        body.append(ol);
      }
    };
    draw();
    return { body, draw, mark, dispose, get tab() { return tab; } };
  }

  function showNav(start) {
    let nav = null;
    let closeSheet = () => {};
    closeSheet = sheet(
      () => {
        nav = makeNav(start, (i) => {
          closeSheet();
          gotoPage(i);
        });
        const tabs = h("div", { class: "tabs" });
        for (const [m, label] of [["outline", "Mục lục"], ["pages", "Trang"], ["bookmarks", "Dấu trang"]]) {
          tabs.append(
            h("button", { class: "chip" + (m === start ? " on" : ""), "data-m": m, onclick: () => {
              nav.draw(m);
              for (const b of tabs.children) b.classList.toggle("on", b.dataset.m === m);
            } }, label)
          );
        }
        const goto = h("input", { class: "field", type: "number", min: 1, max: pageEls.length, placeholder: `Đi tới trang (1–${pageEls.length})`, onkeydown: (e) => { if (e.key === "Enter" && goto.value) { closeSheet(); gotoPage(+goto.value - 1); } } });
        return [h("h2", {}, start === "pages" ? "Trang" : "Mục lục"), goto, tabs, nav.body];
      },
      { onClose: () => nav && nav.dispose() }
    );
  }

  /* ------------------------------------------------------ presentation */
  // Three slides live side by side (previous · current · next). Swiping drags them with
  // the finger and, on release, they slide to the neighbour page (or snap back).
  async function present() {
    if (!info || flags.presenting) return;
    flags.presenting = true;
    hideSel();
    let i = current;
    const animate = getPref("anim", "slide") !== "none";
    const mk = () => h("div", { class: "ps" }, h("canvas"));
    let slots = { "-1": mk(), 0: mk(), 1: mk() };
    const ov = h("div", { class: "present" }, [slots[-1], slots[0], slots[1]]);
    document.body.append(ov);
    try {
      await ov.requestFullscreen?.();
    } catch (e) {}
    history.pushState({ present: 1 }, "");

    const W = () => ov.clientWidth || innerWidth;
    const layout = (dx, withTransition) => {
      for (const k of [-1, 0, 1]) {
        const el = slots[k];
        el.style.transition = withTransition ? "transform .28s cubic-bezier(.22,.8,.3,1)" : "none";
        el.style.transform = `translate3d(${k * W() + dx}px,0,0)`;
      }
    };
    const tokens = { "-1": 0, 0: 0, 1: 0 };
    const paint = async (k, idx) => {
      const el = slots[k];
      const cv = el.firstChild;
      const my = ++tokens[k];
      if (idx < 0 || idx >= info.pages.length) {
        cv.width = cv.height = 0;
        return;
      }
      const pg = info.pages[idx];
      const fit = Math.min(innerWidth / pg.w, innerHeight / pg.h);
      let s = fit * Math.min(window.devicePixelRatio || 1, 2);
      if (pg.w * s * pg.h * s > MAX_PIXELS) s = Math.sqrt(MAX_PIXELS / (pg.w * pg.h));
      const r = await engine.render(idx, s);
      if (my !== tokens[k]) return;
      cv.width = r.width;
      cv.height = r.height;
      cv.getContext("2d").putImageData(new ImageData(new Uint8ClampedArray(r.data), r.width, r.height), 0, 0);
      cv.style.width = Math.round(pg.w * fit) + "px";
      cv.style.height = Math.round(pg.h * fit) + "px";
    };
    // current page first, then the neighbours so a swipe never shows a blank slide
    const paintAll = async () => {
      await paint(0, i);
      paint(1, i + 1);
      paint(-1, i - 1);
    };

    let busy = false;
    const go = (d) => {
      const n = i + d;
      if (busy) return;
      if (n < 0 || n >= info.pages.length) {
        if (animate) {
          busy = true;
          layout(-d * W() * 0.08, true);
          setTimeout(() => { layout(0, true); busy = false; }, 140);
        }
        return;
      }
      const finish = () => {
        // rotate the three slots so the one we moved to becomes "current"
        const old = slots;
        slots = d > 0 ? { "-1": old[0], 0: old[1], 1: old[-1] } : { "-1": old[1], 0: old[-1], 1: old[0] };
        const tk = { ...tokens };
        if (d > 0) { tokens[-1] = tk[0]; tokens[0] = tk[1]; tokens[1] = tk[-1]; }
        else { tokens[-1] = tk[1]; tokens[0] = tk[-1]; tokens[1] = tk[0]; }
        i = n;
        layout(0, false);
        paint(d > 0 ? 1 : -1, d > 0 ? i + 1 : i - 1);
        busy = false;
      };
      if (!animate) return finish();
      busy = true;
      layout(-d * W(), true);
      setTimeout(finish, 290);
    };

    let ended = false;
    const exit = (fromPop) => {
      if (ended) return;
      ended = true;
      removeEventListener("keydown", onKey);
      removeEventListener("popstate", onPop);
      removeEventListener("resize", onResize);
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
    const onResize = () => { layout(0, false); paintAll(); };
    addEventListener("keydown", onKey);
    addEventListener("popstate", onPop);
    addEventListener("resize", onResize);
    document.addEventListener("fullscreenchange", onFs);

    // touch / mouse: drag follows the finger
    let drag = null;
    ov.addEventListener("pointerdown", (e) => {
      if (busy) return;
      drag = { x: e.clientX, t: performance.now(), dx: 0, moved: false };
      ov.setPointerCapture?.(e.pointerId);
    });
    ov.addEventListener("pointermove", (e) => {
      if (!drag) return;
      let dx = e.clientX - drag.x;
      if (Math.abs(dx) > 8) drag.moved = true;
      if (!drag.moved || !animate) return;
      // rubber-band at the first / last page
      if ((dx > 0 && i === 0) || (dx < 0 && i === info.pages.length - 1)) dx *= 0.3;
      drag.dx = dx;
      layout(dx, false);
    });
    const release = (e) => {
      if (!drag) return;
      const d = drag;
      drag = null;
      const dx = e.clientX - d.x;
      const speed = Math.abs(dx) / Math.max(1, performance.now() - d.t); // px per ms
      if (!d.moved) return go(e.clientX > innerWidth / 3 ? 1 : -1); // a tap
      if (Math.abs(dx) > W() * 0.2 || (speed > 0.5 && Math.abs(dx) > 30)) {
        const dir = dx < 0 ? 1 : -1;
        if (animate && !(i + dir < 0 || i + dir >= info.pages.length)) {
          // continue from where the finger left off
          busy = false;
          go(dir);
        } else {
          layout(0, animate);
        }
      } else layout(0, animate); // not far enough: snap back
    };
    ov.addEventListener("pointerup", release);
    ov.addEventListener("pointercancel", () => { drag = null; layout(0, animate); });

    layout(0, false);
    paintAll();
  }

  /* -------------------------------------------------------------- api */
  function back() {
    persistNow();
    onBack();
  }

  function show(meta, pdfInfo) {
    docMeta = meta;
    info = pdfInfo;
    renderGen++;
    near.clear();
    hits = [];
    hitCur = -1;
    mode = null;
    tool = null;
    title.textContent = meta.name.replace(/\.pdf$/i, "");
    docTabTitle.textContent = meta.name.replace(/\.pdf$/i, "");
    rtab = "home";
    root.classList.remove("hidden", "chrome-off");
    findBar.classList.add("hidden");
    setUndo(pdfInfo);
    renderTray();
    buildPages();
    zoom = fitZoom();
    applyZoomLayout();
    scroller.scrollTop = 0;
    scroller.scrollLeft = 0;
    current = 0;
    updateCurrent();
    refreshSide();
    pump();
  }

  function hide() {
    sideNav?.dispose();
    sideNav = null;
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
