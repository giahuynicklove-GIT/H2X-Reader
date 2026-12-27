// PDF viewer — same layout as the Android app:
//   top bar    : Xong/Back · title · undo · redo · save · bookmark · more
//   bottom bar : Mục lục · Chú thích · Chỉnh sửa · Trang · Thêm  (+ page slider)
//   Chú thích  : pen, highlight, underline, strike-through, text note        (Advanced)
//   Chỉnh sửa  : image, rotate page, delete page                             (Advanced)
import { tr, getLang } from "./i18n.js";
import { h, icon, ic, sheet, toast, flags } from "./ui.js";
import { onAccessChange, hasValidPass } from "./access.js";
import { getPref, showSettings } from "./settings.js";
import { showAccount } from "./account.js";

// phones have far less memory for the canvas bitmaps than a PC
const MAX_PIXELS =
  typeof matchMedia === "function" && matchMedia("(pointer: coarse)").matches ? 6e6 : 14e6;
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
    ["squiggly", "Gạch sóng", "ic:squiggly"],
    ["note", "Ghi chú", "note"],
    ["shape", "Hình / Mũi tên", "ic:shapes"],
    ["sticky", "Ghi chú dán", "ic:note"],
    ["stamp", "Con dấu", "ic:stamp"],
    ["link", "Liên kết", "ic:link"],
  ],
  edit: [
    ["image", "Ảnh", "image"],
    ["rotL", "Xoay trái", "rotateL"],
    ["rotR", "Xoay phải", "rotateR"],
    ["delPage", "Xóa trang", "trash"],
  ],
};

export function createViewer({ engine, onBack, onChanged, onMeta, onSaveCopy, requireAdvanced }) {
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
  let snapOn = false;
  let night = false;
  let stroke = null;
  let mkDrag = null; // a finger dragged across text while a markup tool is open
  const opt = { color: { pen: 1, highlight: 3, underline: 1, strike: 1, squiggly: 1, note: 3, shape: 1, sticky: 3 }, penWidth: 3, opacity: 1, noteSize: 14, shape: "rect", shapeWidth: 2, stamp: 0, head: "none" };
  const STAMPS = [["ĐÃ DUYỆT", "#1f9d55"], ["TỪ CHỐI", "#d62828"], ["NHÁP", "#2673f2"], ["BẢO MẬT", "#d62828"], ["ĐÃ GỬI", "#ff6a00"]];
  const SHAPES = [["rect", "Chữ nhật"], ["ellipse", "Elip"], ["line", "Đường thẳng"], ["arrow", "Mũi tên"]];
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
  // Wide screens get: a menu-tab row, a compact ribbon, a docked left sidebar and a bottom bar.
  // Phones/narrow windows keep the top/bottom bars above.
  let rtab = "home";
  let sideTab = null;
  let sideSub = "outline";
  let lastSide = "pages";
  let sideNav = null;
  let lastBm = false;
  let ptr = "select"; // "select" | "hand"
  let viewMode = "cont"; // "cont" | "facing" (two pages side by side, continuous)
  const deskMq = matchMedia("(min-width: 1000px)");
  const dev = () => toast("Đang phát triển chức năng này");
  // runs fn once the Advanced gate lets it through
  const gated = (label, fn) => () => {
    if (requireAdvanced(label, fn)) fn();
  };
  const useTool = (m, t, label) =>
    gated(label, () => {
      if (mode !== m) setMode(m);
      setTool(t);
    });

  // every command, by id: icon (string or fn), label, action, state helpers
  const K = {};
  const def = (id, i, l, run, o = {}) => (K[id] = { id, i, l, run, ...o });
  const devc = (id, i, l) => def(id, i, l, dev, { dev: true });
  const tdef = (id, m, t, i, l) => def(id, i, l, useTool(m, t, m === "annot" ? "Chú thích" : "Chỉnh sửa"), { on: () => mode === m && tool === t });
  def("library", ic.folder, "Thư viện", () => back());
  def("save", ic.save, "Lưu PDF", () => download());
  def("saveas", ic.save, "Lưu thành bản sao…", () => saveCopyDialog());
  def("close", ic.close, "Đóng tài liệu", () => back());
  def("print", ic.print, "In", () => printDoc());
  def("settings", ic.settings, "Cài đặt", () => showSettings({ onAccount: () => showAccount() }));
  def("account", ic.account, "Tài khoản GHM", () => showAccount());
  def("undo", ic.undo, "Hoàn tác", () => stepHistory("undo"), { off: () => undoBtn.disabled });
  def("redo", ic.redo, "Làm lại", () => stepHistory("redo"), { off: () => redoBtn.disabled });
  def("hand", ic.hand, "Bàn tay", () => setPtr("hand"), { on: () => ptr === "hand" && !tool });
  def("select", ic.select, "Chọn văn bản", () => setPtr("select"), { on: () => ptr === "select" && !tool });
  def("snapshot", ic.snapshot, "Chụp vùng", () => toggleSnap(), { on: () => snapOn });
  def("clipboard", ic.clipboard, "Sao chép", () => copySelection());
  def("zoomin", ic.zoom_plus, "Phóng to", () => zoomBy(1.25));
  def("zoomout", ic.zoom_minus, "Thu nhỏ", () => zoomBy(1 / 1.25));
  def("fitw", ic.fit_width, "Vừa ngang", () => setZoom(fitZoom()));
  def("fitp", ic.pagefit, "Vừa trang", () => setZoom(fitPageZoom()));
  devc("reflow", ic.reflow, "Xếp lại văn bản");
  devc("rotview", ic.rotateview, "Xoay màn hình");
  def("find", ic.find, "Tìm", () => toggleFind(true));
  def("present", ic.present, "Trình chiếu", () => present());
  def("bookmark", () => (isBookmarked(current) ? ic.bookmarkOn : ic.bookmark), "Dấu trang", () => toggleBookmark(), { on: () => isBookmarked(current) });
  def("fullscreen", ic.fullscreen, "Toàn màn hình", () => toggleFullscreen(), { on: () => !!document.fullscreenElement });
  tdef("highlight", "annot", "highlight", ic.highlight, "Tô sáng");
  tdef("underline", "annot", "underline", ic.underline, "Gạch chân");
  tdef("strike", "annot", "strike", ic.strikeout, "Gạch ngang");
  tdef("squiggly", "annot", "squiggly", ic.squiggly, "Gạch lượn sóng");
  tdef("typewriter", "annot", "note", ic.typewriter, "Chèn chữ");
  tdef("stickynote", "annot", "sticky", ic.note, "Ghi chú dán");
  devc("callout", ic.callout, "Chú thích có đường chỉ");
  devc("textbox", ic.textbox, "Khung văn bản");
  tdef("pen", "annot", "pen", ic.pen, "Bút vẽ");
  tdef("shapes", "annot", "shape", ic.shapes, "Hình khối");
  tdef("stamp", "annot", "stamp", ic.stamp, "Con dấu");
  devc("measure", ic.measure, "Đo đạc");
  tdef("link", "annot", "link", ic.link, "Liên kết");
  devc("attach", ic.attachment, "Đính kèm tệp");
  devc("avmedia", ic.audiovideo, "Âm thanh & video");
  def("fillsign", ic.fillsign, "Điền & ký", gated("Chú thích", () => openSignPad(false)));
  tdef("image", "edit", "image", ic.imageannot, "Ảnh");
  tdef("rotL", "edit", "rotL", ic.rotateL, "Xoay trái");
  tdef("rotR", "edit", "rotR", ic.rotateR, "Xoay phải");
  tdef("delPage", "edit", "delPage", ic.trash, "Xóa trang");
  devc("crop", ic.crop, "Cắt trang");
  devc("ocr", ic.ocr, "Nhận dạng chữ (OCR)");
  def("vsingle", ic.view_single, "Một trang", () => setViewMode("single"), { on: () => viewMode === "single" });
  def("vcont", ic.view_continuous, "Cuộn liên tục", () => setViewMode("cont"), { on: () => viewMode === "cont" });
  def("vfacing", ic.view_facing, "Hai trang", () => setViewMode("pair"), { on: () => viewMode === "pair" });
  def("vface", ic.view_facing_continuous, "Hai trang liên tục", () => setViewMode("facing"), { on: () => viewMode === "facing" });
  def("night", ic.moon, "Chế độ ban đêm", () => toggleNight(), { on: () => night });
  devc("formfill", ic.form, "Điền biểu mẫu");
  devc("formtext", ic.textfield, "Ô văn bản");
  def("password", ic.sb_security, "Đặt mật khẩu", gated("Bảo vệ", () => askPassword()));
  def("digsign", ic.sb_signature, "Dấu ký", gated("Dấu ký", () => openSignPad(true)));
  def("share", ic.share, "Chia sẻ tệp", () => shareFile());
  def("keys", ic.keyboard, "Phím tắt", () => showShortcuts());
  def("about", ic.info, "Giới thiệu", () => showAbout());

  const MENU = [
    ["file", "Tệp"],
    ["home", "Trang chủ"],
    ["annot", "Chú thích"],
    ["edit", "Chỉnh sửa"],
    ["view", "Xem"],
    ["form", "Biểu mẫu"],
    ["protect", "Bảo vệ"],
    ["share", "Chia sẻ"],
    ["help", "Trợ giúp"],
  ];
  const RIB = {
    file: [["library", "save", "saveas", "close"], ["print"], ["settings", "account"]],
    home: [["hand", "select", "snapshot"], ["clipboard"], ["zoomin", "zoomout", "fitp", "reflow", "rotview"], ["typewriter", "highlight", "link", "bookmark"], ["image", "attach", "avmedia", "fillsign", "digsign"], ["find", "present"]],
    annot: [["highlight", "underline", "strike", "squiggly"], ["typewriter", "stickynote", "callout", "textbox"], ["pen", "shapes", "stamp", "measure"], ["link", "attach"]],
    edit: [["image", "rotL", "rotR", "delPage"], ["crop", "ocr"]],
    view: [["hand", "select"], ["zoomin", "zoomout", "fitw", "fitp"], ["vsingle", "vcont", "vfacing", "vface"], ["rotview", "reflow", "night"], ["present", "fullscreen"]],
    form: [["formfill", "formtext"]],
    protect: [["password", "digsign"]],
    share: [["save", "saveas", "share", "print"]],
    help: [["keys", "about"]],
  };

  const docTabTitle = h("span", { class: "dt-name" });
  const ribbonTabs = h("div", { class: "rtabs" });
  const quick = h("div", { class: "quick" });
  const ribbonPanel = h("div", { class: "rpanel" });

  // "Tell me what you want to do": searches the command list above
  const norm = (s) => String(s).normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/đ/g, "d").toLowerCase();
  const tellIn = h("input", { class: "tell", type: "text", placeholder: "Bạn muốn làm gì?", autocomplete: "off", "aria-label": "Bạn muốn làm gì?" });
  const tellList = h("div", { class: "tellist hidden" });
  const tellWrap = h("div", { class: "tellwrap" }, [h("span", { class: "ti", html: ic.tellme }), tellIn, tellList]);
  let tellHit = [];
  const tellRun = (c) => {
    tellIn.value = "";
    tellList.classList.add("hidden");
    tellIn.blur();
    c.run();
  };
  const tellDraw = () => {
    const q = norm(tellIn.value.trim());
    tellHit = q ? Object.values(K).filter((c) => norm(c.l).includes(q) || norm(tr(c.l)).includes(q)).slice(0, 8) : [];
    tellList.classList.toggle("hidden", !tellHit.length);
    tellList.replaceChildren(...tellHit.map((c, k) => h("button", { class: k ? "" : "cur", onclick: () => tellRun(c) }, [h("span", { html: typeof c.i === "function" ? c.i() : c.i }), c.l, c.dev ? h("span", { class: "tag" }, "Đang phát triển") : null])));
  };
  tellIn.addEventListener("input", tellDraw);
  tellIn.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && tellHit.length) tellRun(tellHit[0]);
    else if (e.key === "Escape") {
      tellIn.value = "";
      tellDraw();
      tellIn.blur();
    }
  });
  tellIn.addEventListener("blur", () => setTimeout(() => tellList.classList.add("hidden"), 150));
  tellList.addEventListener("mousedown", (e) => e.preventDefault());

  const libBtn = h("button", { class: "dlib", title: "Thư viện", onclick: () => back() }, [h("span", { html: ic.folder }), "Thư viện"]);
  const optBar = h("div", { class: "optbar hidden" });
  const desktop = h("div", { class: "desktop" }, [h("div", { class: "dtop" }, [libBtn, h("div", { class: "dchip", title: "" }, docTabTitle), ribbonTabs, h("div", { class: "grow" }), quick, tellWrap]), ribbonPanel, optBar]);

  const rbtn = (c) =>
    h("button", { class: "rbtn" + (c.on?.() ? " on" : "") + (c.dev ? " dev" : ""), disabled: c.off?.(), title: c.l, onpointerdown: (e) => e.preventDefault(), onclick: c.run }, [h("span", { html: typeof c.i === "function" ? c.i() : c.i }), h("span", { class: "rl" }, c.l)]);
  const qbtn = (c) => h("button", { class: "qb", disabled: c.off?.(), title: c.l, "aria-label": c.l, html: c.i, onclick: c.run });

  function deskTab(k) {
    root.classList.remove("rib-min");
    if (k === "annot" || k === "edit") {
      if (mode === k) return renderRibbon();
      const label = k === "annot" ? "Chú thích" : "Chỉnh sửa";
      if (!requireAdvanced(label, () => setMode(k))) return;
      setMode(k);
    } else {
      rtab = k;
      setMode(null);
    }
  }

  function renderRibbon() {
    ribbonTabs.replaceChildren(
      ...MENU.map(([k, label]) =>
        h("button", { class: "rtab" + (rtab === k ? " on" : ""), ondblclick: () => root.classList.toggle("rib-min"), onclick: () => deskTab(k) }, [label, (k === "annot" || k === "edit") && !hasValidPass() ? h("span", { class: "lk", html: icon.lock }) : null])
      )
    );
    quick.replaceChildren(qbtn(K.undo), qbtn(K.redo), qbtn(K.save));
    const g = [];
    if ((rtab === "annot" || rtab === "edit") && mode !== rtab) {
      g.push(h("div", { class: "rhint" }, "Đăng nhập tài khoản GHM để dùng chức năng này."));
    } else {
      for (const grp of RIB[rtab] || []) g.push(h("div", { class: "rgroup" }, grp.map((id) => rbtn(K[id]))));
    }
    ribbonPanel.replaceChildren(...g);
    const og = deskOpts();
    optBar.classList.toggle("hidden", !og.length);
    optBar.replaceChildren(...og);
    renderStatus();
  }

  const SIDE = [
    ["bookmark", ic.sb_bookmark, "Mục lục & dấu trang", true],
    ["pages", ic.sb_pages, "Trang", true],
    ["comments", ic.sb_comments, "Bình luận", true],
    ["layers", ic.sb_layers, "Lớp"],
    ["attachments", ic.sb_attachments, "Tệp đính kèm"],
    ["security", ic.sb_security, "Bảo mật"],
    ["signature", ic.sb_signature, "Chữ ký"],
  ];
  const sideStrip = h("div", { class: "sidestrip" });
  const sidePanel = h("div", { class: "sidepanel hidden" });
  function toggleSide(k) {
    sideTab = sideTab === k ? null : k;
    if (sideTab) lastSide = sideTab;
    refreshSide();
  }
  function collapseSide() {
    sideTab = sideTab ? null : lastSide;
    if (sideTab) lastSide = sideTab;
    refreshSide();
  }
  function refreshSide() {
    sideNav?.dispose();
    sideNav = null;
    sidePanel.replaceChildren();
    sidePanel.classList.toggle("hidden", !sideTab);
    sideStrip.classList.toggle("collapsed", !sideTab);
    sideStrip.replaceChildren(
      ...SIDE.map(([k, ico, label]) => h("button", { class: "sbtn" + (sideTab === k ? " on" : ""), title: label, "aria-label": label, html: ico, onclick: () => toggleSide(k) })),
      h("button", { class: "sbtn col", title: "Thu gọn / mở thanh bên", "aria-label": "Thu gọn / mở thanh bên", html: ic.sb_collapse, onclick: collapseSide })
    );
    if (!sideTab || !info) return;
    const [, ico, label, real] = SIDE.find((s) => s[0] === sideTab);
    sidePanel.append(h("div", { class: "sp-head" }, [label, h("button", { class: "ib", "aria-label": "Đóng", html: ic.close, onclick: () => toggleSide(sideTab) })]));
    if (!real) {
      sidePanel.append(h("div", { class: "spdev" }, [h("span", { html: ico }), "Đang phát triển chức năng này"]));
      return;
    }
    if (sideTab === "comments") return drawComments();
    sideNav = makeNav(sideTab === "pages" ? "pages" : sideSub, (i) => gotoPage(i));
    if (sideTab === "bookmark") {
      const tabs = h("div", { class: "sptabs" });
      for (const [m, lab] of [["outline", "Mục lục"], ["bookmarks", "Dấu trang"]]) {
        tabs.append(
          h("button", { class: "chip" + (m === sideSub ? " on" : ""), "data-m": m, onclick: () => {
            sideSub = m;
            sideNav.draw(m);
            for (const b of tabs.children) b.classList.toggle("on", b.dataset.m === m);
          } }, lab)
        );
      }
      sidePanel.append(tabs);
    }
    sideNav.mark(current);
    sidePanel.append(sideNav.body);
  }

  // bottom bar: page navigation (left) · view modes · fit + zoom + fullscreen (right)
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
  const zRange = h("input", { class: "zrange", type: "range", min: 15, max: 400, value: 100, "aria-label": "Phóng to" });
  zRange.addEventListener("input", () => setZoom(+zRange.value / 75));
  const zPct = h("input", { class: "zpct", type: "text", value: "100%", inputmode: "numeric", "aria-label": "Phóng to" });
  const applyPct = () => {
    const v = parseFloat(zPct.value.replace(/[^0-9.]/g, ""));
    if (v > 0) setZoom(Math.max(15, Math.min(600, v)) / 75);
    updateZoomUi();
  };
  zPct.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      applyPct();
      zPct.blur();
    }
  });
  zPct.addEventListener("change", applyPct);
  zPct.addEventListener("focus", () => zPct.select());
  const sb = (ico, label, fn, o = {}) => h("button", { class: "sb" + (o.on ? " on" : "") + (o.dev ? " dev" : ""), title: label, "aria-label": label, html: ico, onclick: fn });
  const sbc = (id) => sb(K[id].i, K[id].l, K[id].run, { on: K[id].on?.(), dev: K[id].dev });
  const statusRight = h("div", { class: "sright" });
  const deskStatus = h("div", { class: "deskstatus" }, [
    sb(ic.first, "Trang đầu", () => gotoPage(0)),
    sb(ic.prev, "Trang trước", () => stepPage(-1)),
    pgInput,
    pgTotal,
    sb(ic.next, "Trang sau", () => stepPage(1)),
    sb(ic.last, "Trang cuối", () => gotoPage(pageEls.length - 1)),
    h("div", { class: "grow" }),
    statusRight,
  ]);
  function renderStatus() {
    statusRight.replaceChildren(
      sbc("vsingle"),
      sbc("vcont"),
      sbc("vfacing"),
      sbc("vface"),
      h("span", { class: "sbsep" }),
      sbc("fitw"),
      sbc("fitp"),
      sb(ic.zoom_minus, "Thu nhỏ", () => zoomBy(1 / 1.25)),
      zRange,
      sb(ic.zoom_plus, "Phóng to", () => zoomBy(1.25)),
      zPct,
      h("span", { class: "sbsep" }),
      sbc("fullscreen")
    );
  }
  function updateZoomUi() {
    const pct = Math.round(zoom * 75);
    zRange.value = String(pct);
    if (document.activeElement !== zPct) zPct.value = pct + "%";
  }
  const cols = () => (viewMode === "facing" || viewMode === "pair" ? 2 : 1);
  const contMode = () => viewMode === "cont" || viewMode === "facing";
  // single / pair view show only the current page (or spread); the rest stay hidden
  function applyVisibility() {
    const a = viewMode === "pair" ? current - (current % 2) : current;
    pageEls.forEach((p, i) => {
      p.el.style.display = contMode() || i === a || (viewMode === "pair" && i === a + 1) ? "" : "none";
    });
  }
  function stepPage(d) {
    gotoPage(viewMode === "pair" ? current - (current % 2) + 2 * d : current + d);
  }
  let flipLock = 0;
  function edgeFlip(e) {
    const now = Date.now();
    if (now < flipLock) return;
    const atEnd = scroller.scrollTop + scroller.clientHeight >= scroller.scrollHeight - 2;
    const atTop = scroller.scrollTop <= 0;
    if (e.deltaY > 0 && atEnd && current + (viewMode === "pair" ? 2 : 1) < pageEls.length) {
      flipLock = now + 400;
      stepPage(1);
    } else if (e.deltaY < 0 && atTop && current > 0) {
      flipLock = now + 400;
      stepPage(-1);
      scroller.scrollTop = scroller.scrollHeight;
    }
  }
  function fitPageZoom() {
    const maxW = Math.max(...info.pages.map((p) => p.w));
    const maxH = Math.max(...info.pages.map((p) => p.h));
    return Math.max(0.2, Math.min(6, (scroller.clientWidth - 12 * (cols() + 1)) / cols() / maxW, (scroller.clientHeight - 24) / maxH));
  }

  function setPtr(p) {
    ptr = p;
    snapOn = false;
    if (tool) {
      tool = null;
      renderTray();
    } else {
      root.classList.toggle("hand", ptr === "hand");
      renderRibbon();
    }
  }

  function setViewMode(m) {
    if (m === viewMode) return;
    viewMode = m;
    pagesBox.classList.toggle("two", m === "facing" || m === "pair");
    if (info) {
      const keep = current;
      applyVisibility();
      zoom = fitZoom();
      applyZoomLayout();
      requestAnimationFrame(() => {
        gotoPage(keep);
        pumpLater();
      });
    }
    renderRibbon();
  }

  function toggleFullscreen() {
    if (document.fullscreenElement) document.exitFullscreen?.();
    else document.documentElement.requestFullscreen?.().catch(() => toast("Trình duyệt không cho bật toàn màn hình"));
  }
  document.addEventListener("fullscreenchange", () => {
    renderRibbon();
    if (info && root.classList.contains("desk")) setTimeout(() => pumpLater(), 120);
  });

  function showShortcuts() {
    const rows = [
      ["Ctrl + F", "Tìm trong tài liệu"],
      ["Enter / Shift + Enter", "Kết quả tìm kế tiếp / trước"],
      ["Ctrl + + / Ctrl + −", "Phóng to / thu nhỏ"],
      ["Ctrl + lăn chuột", "Phóng to / thu nhỏ tại con trỏ"],
      ["Ctrl + Z / Ctrl + Y", "Hoàn tác / Làm lại"],
      ["Esc", "Đóng thanh tìm hoặc thoát công cụ"],
    ];
    sheet((close) => [
      h("h2", {}, "Phím tắt"),
      h("div", { class: "keys" }, rows.map(([k, v]) => h("div", { class: "kr" }, [h("kbd", {}, k), h("span", {}, v)]))),
      h("button", { class: "pill ghost", onclick: close }, "Đóng"),
    ]);
  }

  function showAbout() {
    sheet((close) => [h("h2", {}, "H2X Reader"), h("p", {}, "Trình đọc PDF của H2X Studio · bản web · MuPDF engine."), h("button", { class: "pill ghost", onclick: close }, "Đóng")]);
  }

  // hand tool: drag the page to scroll
  let pan = null;
  scroller.addEventListener("pointerdown", (e) => {
    if (ptr !== "hand" || tool || e.button !== 0 || e.pointerType === "touch" || !root.classList.contains("desk")) return;
    pan = { x: e.clientX, y: e.clientY, l: scroller.scrollLeft, t: scroller.scrollTop, id: e.pointerId };
    scroller.setPointerCapture(e.pointerId);
    root.classList.add("panning");
    e.preventDefault();
  });
  scroller.addEventListener("pointermove", (e) => {
    if (!pan || pan.id !== e.pointerId) return;
    scroller.scrollLeft = pan.l - (e.clientX - pan.x);
    scroller.scrollTop = pan.t - (e.clientY - pan.y);
  });
  const endPan = (e) => {
    if (!pan || pan.id !== e.pointerId) return;
    pan = null;
    root.classList.remove("panning");
  };
  scroller.addEventListener("pointerup", endPan);
  scroller.addEventListener("pointercancel", endPan);

  const root = h("div", { class: "view viewer hidden" }, [desktop, h("div", { class: "deskbody" }, [sideStrip, sidePanel, scroller, findBar]), deskStatus, topbar, bbar, selPop]);
  const applyDesk = () => {
    const was = root.classList.contains("desk");
    root.classList.toggle("desk", deskMq.matches);
    if (!deskMq.matches && viewMode !== "cont") {
      viewMode = "cont";
      pagesBox.classList.remove("two");
      applyVisibility();
    }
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
    const avail = Math.min((scroller.clientWidth - 12 * (cols() + 1)) / cols(), 1000);
    return Math.max(0.2, Math.min(6, avail / maxW));
  }

  function buildPages() {
    discardDraft();
    sel = null;
    selEls = [];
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
    applyVisibility();
  }

  function applyZoomLayout() {
    info.pages.forEach((pg, i) => {
      const p = pageEls[i];
      p.el.style.width = pg.w * zoom + "px";
      p.el.style.height = pg.h * zoom + "px";
      p.tl.style.transform = `scale(${zoom})`;
      p.ov.style.transform = `scale(${zoom})`;
    });
    if (sel) drawSel();
    if (draft) drawDraft();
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
        let r;
        try {
          r = await engine.render(i, s);
        } catch (err) {
          // out of memory on a big page: try once more at half the size
          r = await engine.render(i, s / 2);
        }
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
    for (let i = 0; i < pageEls.length && contMode(); i++) {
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
    if (!contMode()) {
      current = i;
      applyVisibility();
      scroller.scrollTop = 0;
      updateCurrent();
      return;
    }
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
    if (sideTab === "bookmark") refreshSide();
  }

  /* ------------------------------------------------------------ input */
  scroller.addEventListener(
    "wheel",
    (e) => {
      if (!e.ctrlKey) {
        if (!contMode() && root.classList.contains("desk")) edgeFlip(e);
        return;
      }
      e.preventDefault();
      const r = scroller.getBoundingClientRect();
      zoomBy(Math.exp(-e.deltaY * 0.01), e.clientX - r.left, e.clientY - r.top);
    },
    { passive: false }
  );

  let pinch = null;
  const dist = (t) => Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY);
  const mid = (t) => [(t[0].clientX + t[1].clientX) / 2, (t[0].clientY + t[1].clientY) / 2];
  scroller.addEventListener(
    "touchstart",
    (e) => {
      if (e.touches.length === 2) {
        // a second finger means "move the page", so a stroke / tap that the first finger started is dropped
        if (stroke) {
          stroke.canvas?.remove();
          stroke.box?.remove();
          stroke = null;
        }
        if (mkDrag) {
          mkDrag = null;
          getSelection()?.removeAllRanges();
        }
        const [mx, my] = mid(e.touches);
        pinch = { d: dist(e.touches), z: zoom, mx, my };
      }
    },
    { passive: true }
  );
  scroller.addEventListener(
    "touchmove",
    (e) => {
      if (pinch && e.touches.length === 2) {
        e.preventDefault();
        const r = scroller.getBoundingClientRect();
        const [mx, my] = mid(e.touches);
        // two fingers also drag the page (needed while a tool blocks the normal one-finger scroll)
        scroller.scrollLeft += pinch.mx - mx;
        scroller.scrollTop += pinch.my - my;
        pinch.mx = mx;
        pinch.my = my;
        setZoom(pinch.z * (dist(e.touches) / pinch.d), mx - r.left, my - r.top);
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
      else if (draft) cancelDraft();
      else if (sel) clearSel();
      else if (mode) setMode(null);
    } else if ((e.key === "Delete" || e.key === "Backspace") && sel && !/^(INPUT|TEXTAREA)$/.test(document.activeElement?.tagName || "")) {
      e.preventDefault();
      deleteSel();
    } else if (e.key === "Enter" && draft && !/^(INPUT|TEXTAREA|BUTTON)$/.test(document.activeElement?.tagName || "")) {
      e.preventDefault();
      commitDraft();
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
    snapOn = false;
    if (m) rtab = m;
    else if (rtab === "annot" || rtab === "edit") rtab = "home";
    tool = null;
    pendingImage = null;
    stroke = null;
    discardDraft();
    clearSel();
    hideSel();
    root.classList.remove("chrome-off");
    renderTray();
  }

  function setTool(t) {
    tool = tool === t ? null : t;
    pendingImage = null;
    discardDraft();
    clearSel();
    if (tool === "rotL" || tool === "rotR" || tool === "delPage") {
      const a = tool;
      tool = null;
      renderTray();
      return pageAction(a);
    }
    if (tool === "image") pickImage();
    renderTray();
  }

  /* options bar under the ribbon (desktop): labelled groups for the tool or the selected annotation */
  const og = (label, ...nodes) => h("div", { class: "og" }, [h("div", { class: "ol" }, label), h("div", { class: "oc" }, nodes)]);
  function swRow(cur, pick) {
    const sw = h("div", { class: "swatches" });
    SWATCHES.forEach(([name, c, css]) => sw.append(h("button", { class: "sw2" + (sameColor(cur, c) ? " on" : ""), title: name, "aria-label": name, style: `background:${css}`, onclick: () => pick(c) })));
    return sw;
  }
  function rangeOpt(min, max, val, onInput, onChange) {
    const out = h("span", { class: "rv" }, String(val));
    const r = h("input", { type: "range", min, max, value: val });
    r.addEventListener("input", () => {
      out.textContent = r.value;
      onInput?.(+r.value);
    });
    r.addEventListener("change", () => onChange?.(+r.value));
    return h("label", { class: "rc" }, [r, out]);
  }
  const chipRow = (items, cur, pick) => h("div", { class: "swatches" }, items.map(([k, label, glyph]) => h("button", { class: "chip" + (cur === k ? " on" : ""), onclick: () => pick(k) }, [glyph ? h("span", { class: "gl" }, glyph) : null, label])));
  const headChips = (cur, pick) => chipRow(HEADS.map(([k, g, label]) => [k, label, g]), cur, pick);
  const delBtn = () => h("button", { class: "chip danger", onclick: () => deleteSel() }, [h("span", { html: ic.trash }), "Xóa mục này"]);

  function deskOpts() {
    if (!isDesk() || !info) return [];
    if (draft) {
      return [
        og("Đang đặt", h("span", { class: "hint" }, "Kéo ảnh để di chuyển · kéo góc để đổi cỡ · bấm trang để đổi chỗ")),
        og("Xác nhận", h("button", { class: "chip on", onclick: () => commitDraft() }, "✓ Đặt"), h("button", { class: "chip", onclick: () => cancelDraft() }, "✕ Hủy")),
      ];
    }
    if (sel) {
      const out = [og("Đang chọn", h("span", { class: "hint strong" }, SEL_NAMES[sel.type] || sel.type))];
      if (sel.type === "FreeText") {
        out.push(og("Chữ", h("button", { class: "chip on", onclick: editNoteText }, "Sửa chữ")));
        out.push(og("Màu nền", noteFillRow(sel)));
        out.push(og("Cỡ chữ", rangeOpt(8, 40, Math.round(sel.size || 12), null, (v) => applySel({ size: v }))));
        out.push(og("Kích thước", h("span", { class: "hint" }, "Kéo khung để dời, kéo góc để đổi cỡ")));
        out.push(og("Thao tác", delBtn()));
        return out;
      }
      if (sel.color) {
        out.push(og("Màu", swRow(sel.color, (c) => applySel({ color: c }))));
        out.push(og("Độ dày", rangeOpt(1, 14, Math.round(sel.width || 2), null, (v) => applySel({ width: v }))));
      }
      if (sel.type === "Line") out.push(og("Kiểu đầu mũi tên", headChips(sel.headKey, (k) => applySel({ ends: headEnds(k) }))));
      if (sel.type === "Stamp") out.push(og("Kích thước", h("span", { class: "hint" }, "Kéo góc để đổi cỡ, kéo ảnh để di chuyển")));
      out.push(og("Thao tác", delBtn()));
      return out;
    }
    if (!mode) return [];
    if (!tool) return [og("Công cụ", h("span", { class: "hint" }, "Chọn một công cụ ở trên · bấm vào hình hoặc ảnh đã đặt để chỉnh sửa"))];
    if (tool === "shape") {
      const out = [
        og("Loại hình", chipRow(SHAPES.map(([k, l]) => [k, l]), opt.shape, (k) => { opt.shape = k; if (k === "arrow" && opt.head === "none") opt.head = "open"; renderTray(); })),
        og("Màu", swRow(colorOf("shape"), (c) => { opt.color.shape = SWATCHES.findIndex((x) => x[1] === c); renderTray(); })),
        og("Độ dày", rangeOpt(1, 12, opt.shapeWidth, (v) => (opt.shapeWidth = v))),
      ];
      if (opt.shape === "line" || opt.shape === "arrow") out.push(og("Kiểu đầu mũi tên", headChips(opt.head, (k) => { opt.head = k; renderTray(); })));
      out.push(og("Cách vẽ", h("span", { class: "hint" }, "Kéo trên trang để vẽ · vẽ xong có thể chỉnh tiếp")));
      return out;
    }
    const colorGroup = (t) => og("Màu", swRow(colorOf(t), (c) => { opt.color[t] = SWATCHES.findIndex((x) => x[1] === c); renderTray(); }));
    if (tool === "pen") return [colorGroup("pen"), og("Độ dày", rangeOpt(1, 14, opt.penWidth, (v) => (opt.penWidth = v)))];
    if (tool === "highlight") return [colorGroup("highlight"), og("Độ đậm", rangeOpt(20, 100, Math.round(opt.opacity * 100), (v) => (opt.opacity = v / 100)))];
    if (tool === "underline" || tool === "strike" || tool === "squiggly") return [colorGroup(tool)];
    if (tool === "note") return [colorGroup("note"), og("Cỡ chữ", rangeOpt(9, 40, opt.noteSize, (v) => (opt.noteSize = v)))];
    if (tool === "sticky") return [colorGroup("sticky"), og("Cách đặt", h("span", { class: "hint" }, "Bấm vào trang để đặt ghi chú"))];
    if (tool === "stamp") return [og("Con dấu", chipRow(STAMPS.map(([l], k) => [k, l]), opt.stamp, (k) => { opt.stamp = k; renderTray(); })), og("Cách đặt", h("span", { class: "hint" }, "Bấm vào trang, rồi kéo góc để đổi cỡ"))];
    if (tool === "image") return [og("Ảnh", h("button", { class: "chip", onclick: pickImage }, "Chọn ảnh khác"), h("span", { class: "hint" }, pendingImage ? "Bấm vào trang để đặt ảnh" : "Chọn một ảnh…"))];
    if (tool === "link") return [og("Liên kết", h("span", { class: "hint" }, "Kéo chọn vùng trên trang để gắn liên kết"))];
    return [];
  }

  function optionNodes() {
    if (sel) return selNodes();
    if (!tool) return [];
    if (tool === "image") return [h("span", { class: "hint" }, pendingImage ? "Chạm vào trang để đặt ảnh" : "Chọn một ảnh…"), h("button", { class: "chip", onclick: pickImage }, "Chọn ảnh khác")];
    if (tool === "link") return [h("span", { class: "hint" }, "Kéo chọn vùng trên trang để gắn liên kết")];
    if (tool === "stamp") {
      return [
        h("div", { class: "swatches" }, STAMPS.map(([label, css], k) => h("button", { class: "chip" + (opt.stamp === k ? " on" : ""), style: `border-color:${css}`, onclick: () => { opt.stamp = k; renderTray(); } }, label))),
        h("span", { class: "hint" }, "Chạm vào trang để đóng dấu"),
      ];
    }
    if (tool === "sticky") return [swatchRow("sticky"), h("span", { class: "hint" }, "Chạm vào trang để đặt ghi chú")];
    if (tool === "shape") {
      return [
        h("div", { class: "swatches" }, SHAPES.map(([k, label]) => h("button", { class: "chip" + (opt.shape === k ? " on" : ""), onclick: () => { opt.shape = k; renderTray(); } }, label))),
        swatchRow("shape"),
        rangeCtl("Độ dày", 1, 12, opt.shapeWidth, (v) => (opt.shapeWidth = v)),
        ...(opt.shape === "line" || opt.shape === "arrow" ? [headChips(opt.head, (k) => { opt.head = k; renderTray(); })] : []),
        h("span", { class: "hint" }, "Kéo trên trang để vẽ"),
      ];
    }
    if (!["pen", "highlight", "underline", "strike", "squiggly", "note"].includes(tool)) return [];
    const out = [swatchRow(tool)];
    if (isMarkupTool(tool) && coarse) out.push(h("span", { class: "hint" }, "Kéo ngón tay qua chữ để đánh dấu · 2 ngón để cuộn"));
    if (tool === "pen") out.push(rangeCtl("Độ dày", 1, 14, opt.penWidth, (v) => (opt.penWidth = v)));
    if (tool === "highlight") out.push(rangeCtl("Độ đậm", 20, 100, Math.round(opt.opacity * 100), (v) => (opt.opacity = v / 100)));
    if (tool === "note") out.push(rangeCtl("Cỡ chữ", 9, 40, opt.noteSize, (v) => (opt.noteSize = v)));
    return out;
  }

  function swatchRow(t) {
    const sw = h("div", { class: "swatches" });
    SWATCHES.forEach(([name, , css], k) => {
      sw.append(h("button", { class: "sw2" + (opt.color[t] === k ? " on" : ""), title: name, style: `background:${css}`, onclick: () => { opt.color[t] = k; renderTray(); } }));
    });
    return sw;
  }

  function renderTray() {
    renderRibbon();
    root.dataset.tool = tool || "";
    root.dataset.mode = mode || "";
    root.classList.toggle("tool-pen", tool === "pen");
    root.classList.toggle("tool-place", tool === "note" || tool === "image" || tool === "sticky" || tool === "stamp");
    root.classList.toggle("tool-link", tool === "link" || tool === "shape" || snapOn);
    root.classList.toggle("hand", ptr === "hand" && !tool && !snapOn);
    root.classList.toggle("tool-markup", tool === "highlight" || tool === "underline" || tool === "strike" || tool === "squiggly");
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
    for (const [key, label, ik] of TOOLS[mode]) {
      const svg = ik.startsWith("ic:") ? ic[ik.slice(3)] : icon[ik];
      tray.append(h("button", { class: "tb" + (tool === key ? " on" : ""), onclick: () => setTool(key) }, [h("span", { html: svg }), label]));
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
  const pastel = (c) => c.map((v) => 1 - (1 - v) * 0.3); // light fill of a swatch colour, so dark text stays readable
  const NOTE_INK = [0.1, 0.1, 0.1];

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
    if (sideTab === "pages" || sideTab === "bookmark") refreshSide();
  }

  async function edit(fn, pages) {
    try {
      const r = await fn();
      setUndo(r);
      persistSoon();
      if (r && r.pages) applyInfo(r);
      else for (const i of pages || []) invalidate(i, false);
      pump();
      if (sideTab === "comments") drawComments();
      if (sel) reloadSel();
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
        const img = { buf, w: bmp.width, h: bmp.height };
        bmp.close?.();
        deliverImage(img);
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
    if (snapOn) {
      const pe = e.target.closest(".page");
      if (!pe) return;
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      const box = h("div", { class: "lkbox" });
      pe.append(box);
      stroke = { i: +pe.dataset.i, pe, link: true, kind: "snap", p0: ptOf(e, pe), box, id: e.pointerId };
      return;
    }
    if (!mode || !tool) return;
    const pe = e.target.closest(".page");
    if (!pe) return;
    const hadSel = !!sel;
    if (sel) clearSel();
    const i = +pe.dataset.i;
    if (tool === "pen") {
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      stroke = { i, pe, pts: [ptOf(e, pe)], canvas: drawCanvas(pe), id: e.pointerId };
      paintStroke();
    } else if (tool === "note" || tool === "image" || tool === "sticky" || tool === "stamp") {
      stroke = { i, pe, place: true, hadSel, x: e.clientX, y: e.clientY, id: e.pointerId };
    } else if (isMarkupTool(tool) && e.pointerType !== "mouse") {
      mkDrag = { id: e.pointerId, x: e.clientX, y: e.clientY, start: caretAt(e.clientX, e.clientY), moved: false };
    } else if (tool === "link" || tool === "shape") {
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      const box = tool === "shape" ? edLayer(i).appendChild(h("div", { class: "shsvg" })) : h("div", { class: "lkbox" });
      if (tool === "link") pe.append(box);
      stroke = { i, pe, link: true, kind: tool, p0: ptOf(e, pe), box, id: e.pointerId };
    }
  });

  const isMarkupTool = (t) => t === "highlight" || t === "underline" || t === "strike" || t === "squiggly";
  // text position under a fingertip (nudged up / down a little so a gap between lines still finds text)
  function caretAt(x, y) {
    if (!document.caretRangeFromPoint) return null;
    for (const dy of [0, -5, 5, -10, 10]) {
      const r = document.caretRangeFromPoint(x, y + dy);
      if (r && r.startContainer.nodeType === 3 && r.startContainer.parentElement?.closest(".tl")) return r;
    }
    return null;
  }
  function dragMark(e) {
    const d = mkDrag;
    if (!d.moved && Math.hypot(e.clientX - d.x, e.clientY - d.y) < 6) return;
    const c = caretAt(e.clientX, e.clientY);
    if (!c) return;
    if (!d.start) {
      d.start = c;
      return;
    }
    d.moved = true;
    getSelection().setBaseAndExtent(d.start.startContainer, d.start.startOffset, c.startContainer, c.startOffset);
  }
  const endMark = (e) => {
    if (!mkDrag || mkDrag.id !== e.pointerId) return;
    const d = mkDrag;
    mkDrag = null;
    if (!d.moved) return;
    clearTimeout(selTimer);
    onSelectionSettled(); // lifting the finger applies the mark
  };
  window.addEventListener("pointerup", endMark);
  window.addEventListener("pointercancel", endMark);

  pagesBox.addEventListener("pointermove", (e) => {
    if (mkDrag && mkDrag.id === e.pointerId) return dragMark(e);
    if (!stroke || stroke.id !== e.pointerId || stroke.place) return;
    if (stroke.link && stroke.kind === "shape") return updateShapePreview(stroke, ptOf(e, stroke.pe));
    if (stroke.link) {
      const [x0, y0, x1, y1] = linkRect(stroke, ptOf(e, stroke.pe));
      stroke.box.style.cssText = `left:${x0 * zoom}px;top:${y0 * zoom}px;width:${(x1 - x0) * zoom}px;height:${(y1 - y0) * zoom}px`;
      return;
    }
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
    if (s.link) {
      const p = ptOf(e, s.pe);
      const r = linkRect(s, p);
      const line = s.kind === "shape" && (opt.shape === "line" || opt.shape === "arrow");
      if (line ? Math.hypot(r[2] - r[0], r[3] - r[1]) < 6 : r[2] - r[0] < 6 || r[3] - r[1] < 6) return s.box.remove();
      if (s.kind === "snap") return doSnap(s, r);
      if (s.kind === "shape") return doShape(s, r, p);
      return askLink(s.i, s.box, r);
    }
    if (s.place) {
      if (Math.hypot(e.clientX - s.x, e.clientY - s.y) > 8) return; // it was a scroll, not a tap
      if (s.hadSel) return; // the first tap only drops the selection
      const [x, y] = ptOf(e, s.pe);
      if (tool === "note") {
        // tapping a note that is already there selects it instead of making a new one
        let list = [];
        try {
          list = (await engine.pageAnnots(s.i)).filter((a) => a.type === "FreeText");
        } catch (err) {}
        const hit = hitAnnot(list, [x, y], 7 / zoom);
        if (hit) return setSel(asSel(s.i, hit));
        return placeNote(s.i, x, y);
      }
      if (tool === "sticky") return placeSticky(s.i, x, y);
      if (tool === "stamp") return placeStamp(s.i, x, y);
      return placeImage(s.i, x, y);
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
    if (stroke && stroke.box) stroke.box.remove();
    stroke = null;
  });

  function linkRect(s, p) {
    const pg = info.pages[s.i];
    const cl = (v, m) => Math.max(0, Math.min(m, v));
    const x0 = cl(Math.min(s.p0[0], p[0]), pg.w);
    const x1 = cl(Math.max(s.p0[0], p[0]), pg.w);
    const y0 = cl(Math.min(s.p0[1], p[1]), pg.h);
    const y1 = cl(Math.max(s.p0[1], p[1]), pg.h);
    return [x0, y0, x1, y1];
  }

  function askLink(i, box, rect) {
    const inp = h("input", { class: "field", type: "url", placeholder: "https://…", inputmode: "url" });
    let done = false;
    sheet(
      (close) => [
        h("h2", {}, "Tạo liên kết"),
        h("p", {}, "Nhập địa chỉ web cho vùng đã chọn."),
        inp,
        h("button", { class: "pill", onclick: async () => {
          let u = inp.value.trim();
          if (!u) return;
          if (!/^[a-z][a-z0-9+.-]*:/i.test(u)) u = "https://" + u;
          if (!/^(https?|mailto|tel):/i.test(u)) return toast("Chỉ hỗ trợ liên kết http, https, mailto, tel");
          done = true;
          close();
          box.remove();
          if (await edit(() => engine.link(i, rect, u), [i])) toast("Đã tạo liên kết trong PDF");
        } }, "Tạo liên kết"),
        h("button", { class: "pill ghost", onclick: close }, "Hủy"),
      ],
      { onClose: () => { if (!done) box.remove(); } }
    );
    setTimeout(() => inp.focus(), 80);
  }

  function placeNote(i, x, y) {
    const ta = h("textarea", { class: "field ta", rows: 4, placeholder: "Nội dung ghi chú…" });
    sheet((close) => [
      h("h2", {}, "Ghi chú"),
      ta,
      h("button", { class: "pill", onclick: async () => {
        const text = ta.value.trim();
        if (!text) return close();
        close();
        const pg = info.pages[i];
        const w = Math.min(220, pg.w * 0.55);
        const x0 = Math.max(2, Math.min(pg.w - w - 2, x - w / 2));
        const y0 = Math.max(2, y - 10);
        // the height is worked out from the text; the new note is selected so it can be moved / resized at once
        const ok = await edit(() => engine.freetext(i, [x0, y0, x0 + w, y0 + 20], text, opt.noteSize, NOTE_INK, pastel(colorOf("note")), true), [i]);
        if (ok !== false) selectLast(i, "FreeText");
      } }, "Thêm ghi chú"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => ta.focus(), 80);
  }

  async function placeImage(i, x, y) {
    if (!pendingImage) return pickImage();
    if (isDesk()) return startDraft(i, { ...pendingImage, src: pendingImage, W: pendingImage.sig ? 170 : 200 }, x, y);
    const { buf, w, h: ih } = pendingImage;
    const pg = info.pages[i];
    const W = Math.min(pendingImage.sig ? 130 : 180, pg.w * 0.6);
    const H = (W * ih) / w;
    const x0 = Math.max(2, Math.min(pg.w - W - 2, x - W / 2));
    const y0 = Math.max(2, Math.min(pg.h - H - 2, y - H / 2));
    const copy = buf.slice(0);
    await edit(() => engine.stamp(i, [x0, y0, x0 + W, y0 + H], copy), [i]);
  }

  /* ------------------------------------------ on-page editing (desktop):
     live shape preview, select / move / resize annotations, drafts with ✓ ✕ */
  const isDesk = () => root.classList.contains("desk");
  const SVGNS = "http://www.w3.org/2000/svg";
  const cssRgb = (c) => `rgb(${c.map((v) => Math.round(v * 255))})`;
  const HEADS = [
    ["none", "—", "Không", ["None", "None"]],
    ["open", "→", "Hở", ["None", "OpenArrow"]],
    ["closed", "➤", "Đặc", ["None", "ClosedArrow"]],
    ["both", "◄►", "Hai đầu", ["ClosedArrow", "ClosedArrow"]],
  ];
  const headEnds = (k) => (HEADS.find((x) => x[0] === k) || HEADS[0])[3];
  const headKeyOf = (e) => {
    if (!e) return "none";
    const s = e.start || "None";
    const t = e.end || "None";
    if (s === "None" && t === "None") return "none";
    if (s !== "None") return "both";
    return /closed/i.test(t) ? "closed" : "open";
  };
  const SEL_NAMES = { Square: "Hình chữ nhật", Circle: "Elip", Line: "Đường thẳng / mũi tên", Stamp: "Ảnh / con dấu", FreeText: "Ghi chú", Text: "Ghi chú dán" };
  const sameColor = (a, b) => a && b && a.length === b.length && a.every((v, k) => Math.abs(v - b[k]) < 0.02);

  function edLayer(i) {
    const p = pageEls[i];
    let L = p.el.querySelector(":scope > .ed");
    if (!L) {
      L = h("div", { class: "ed" });
      p.el.append(L);
    }
    return L;
  }

  // arrow heads for the live preview (the real ones are drawn by MuPDF once the shape is saved)
  function headPath(tip, from, width, closed) {
    const z = zoom;
    const ang = Math.atan2(tip[1] - from[1], tip[0] - from[0]);
    const L = (6 + width * 3) * z;
    const sp = 0.45;
    const a = [tip[0] * z - L * Math.cos(ang - sp), tip[1] * z - L * Math.sin(ang - sp)];
    const b = [tip[0] * z - L * Math.cos(ang + sp), tip[1] * z - L * Math.sin(ang + sp)];
    return `M${a} L${tip[0] * z},${tip[1] * z} L${b}` + (closed ? " Z" : "");
  }

  function svgShape(kind, a, b, color, width, ends) {
    const z = zoom;
    const s = document.createElementNS(SVGNS, "svg");
    s.setAttribute("class", "shsvg");
    const mk = (t, at) => {
      const n = document.createElementNS(SVGNS, t);
      for (const k in at) n.setAttribute(k, at[k]);
      s.append(n);
      return n;
    };
    const col = cssRgb(color);
    const base = { fill: "none", stroke: col, "stroke-width": width * z, "stroke-linecap": "round", "stroke-linejoin": "round" };
    if (kind === "rect") mk("rect", { x: a[0] * z, y: a[1] * z, width: (b[0] - a[0]) * z, height: (b[1] - a[1]) * z, ...base });
    else if (kind === "ellipse") mk("ellipse", { cx: ((a[0] + b[0]) / 2) * z, cy: ((a[1] + b[1]) / 2) * z, rx: ((b[0] - a[0]) / 2) * z, ry: ((b[1] - a[1]) / 2) * z, ...base });
    else {
      mk("line", { x1: a[0] * z, y1: a[1] * z, x2: b[0] * z, y2: b[1] * z, ...base });
      const e = ends || ["None", "None"];
      if (e[1] !== "None") mk("path", { d: headPath(b, a, width, /closed/i.test(e[1])), ...base, fill: /closed/i.test(e[1]) ? col : "none" });
      if (e[0] !== "None") mk("path", { d: headPath(a, b, width, /closed/i.test(e[0])), ...base, fill: /closed/i.test(e[0]) ? col : "none" });
    }
    return s;
  }

  const shapeEnds = () => (opt.shape === "arrow" && opt.head === "none" ? headEnds("open") : headEnds(opt.head));

  function updateShapePreview(s, p) {
    const pg = info.pages[s.i];
    const isLine = opt.shape === "line" || opt.shape === "arrow";
    let svg;
    if (isLine) svg = svgShape("line", s.p0, clampPt(p, pg), colorOf("shape"), opt.shapeWidth, shapeEnds());
    else {
      const r = linkRect(s, p);
      svg = svgShape(opt.shape, [r[0], r[1]], [r[2], r[3]], colorOf("shape"), opt.shapeWidth);
    }
    s.box.replaceWith(svg);
    s.box = svg;
  }

  /* ---- generic drag gesture (window-level, survives re-drawing the overlay) */
  let lastGesture = 0;
  function gesture(e, g) {
    if (e.button != null && e.button !== 0) return;
    e.preventDefault();
    e.stopPropagation();
    const pg = info.pages[g.i];
    const pe = pageEls[g.i].el;
    const start = ptOf(e, pe);
    const o0 = g.rect ? g.rect.slice() : null;
    const l0 = g.line ? g.line.map((p) => p.slice()) : null;
    const cl = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
    let cur = { rect: o0 && o0.slice(), line: l0 && l0.map((p) => p.slice()) };
    let moved = false;
    const mv = (ev) => {
      const p = ptOf(ev, pe);
      const dx = p[0] - start[0];
      const dy = p[1] - start[1];
      if (Math.abs(dx) + Math.abs(dy) > 0.5) moved = true;
      if (g.kind === "move") {
        const b = o0 || [Math.min(l0[0][0], l0[1][0]), Math.min(l0[0][1], l0[1][1]), Math.max(l0[0][0], l0[1][0]), Math.max(l0[0][1], l0[1][1])];
        const ddx = cl(dx, -b[0], pg.w - b[2]);
        const ddy = cl(dy, -b[1], pg.h - b[3]);
        if (o0) cur.rect = [o0[0] + ddx, o0[1] + ddy, o0[2] + ddx, o0[3] + ddy];
        if (l0) cur.line = l0.map((q) => [q[0] + ddx, q[1] + ddy]);
      } else if (g.kind === "p1" || g.kind === "p2") {
        const k = g.kind === "p1" ? 0 : 1;
        cur.line = l0.map((q) => q.slice());
        cur.line[k] = [cl(l0[k][0] + dx, 0, pg.w), cl(l0[k][1] + dy, 0, pg.h)];
      } else {
        const c = g.corner;
        const ax = c.includes("w") ? o0[2] : o0[0];
        const ay = c.includes("n") ? o0[3] : o0[1];
        const cx0 = c.includes("w") ? o0[0] : o0[2];
        const cy0 = c.includes("n") ? o0[1] : o0[3];
        let nx = cl(cx0 + dx, 0, pg.w);
        let ny = cl(cy0 + dy, 0, pg.h);
        const minS = g.min || 6;
        if (g.lock) {
          const w0 = Math.abs(cx0 - ax) || 1;
          const h0 = Math.abs(cy0 - ay) || 1;
          const sx = c.includes("w") ? -1 : 1;
          const sy = c.includes("n") ? -1 : 1;
          let sc = Math.max(Math.abs(nx - ax) / w0, Math.abs(ny - ay) / h0);
          const maxX = sx > 0 ? pg.w - ax : ax;
          const maxY = sy > 0 ? pg.h - ay : ay;
          sc = Math.min(sc, maxX / w0, maxY / h0);
          sc = Math.max(sc, minS / Math.min(w0, h0));
          nx = ax + sx * w0 * sc;
          ny = ay + sy * h0 * sc;
        } else {
          if (Math.abs(nx - ax) < minS) nx = ax + (nx >= ax ? minS : -minS);
          if (Math.abs(ny - ay) < minS) ny = ay + (ny >= ay ? minS : -minS);
        }
        cur.rect = [Math.min(ax, nx), Math.min(ay, ny), Math.max(ax, nx), Math.max(ay, ny)];
      }
      g.update(cur);
    };
    const up = () => {
      window.removeEventListener("pointermove", mv);
      window.removeEventListener("pointerup", up);
      window.removeEventListener("pointercancel", up);
      lastGesture = performance.now();
      g.end?.(cur, moved);
    };
    window.addEventListener("pointermove", mv);
    window.addEventListener("pointerup", up);
    window.addEventListener("pointercancel", up);
  }

  const place = (el, r) => {
    el.style.left = r[0] * zoom + "px";
    el.style.top = r[1] * zoom + "px";
    el.style.width = (r[2] - r[0]) * zoom + "px";
    el.style.height = (r[3] - r[1]) * zoom + "px";
  };
  const CORNERS = ["nw", "ne", "sw", "se"];
  const cornerPos = (el, c, r) => {
    el.style.left = (c.includes("w") ? r[0] : r[2]) * zoom + "px";
    el.style.top = (c.includes("n") ? r[1] : r[3]) * zoom + "px";
  };

  /* ---- selecting existing annotations */
  let sel = null; // { i, idx, type, rect, line, color, width, ends }
  let selEls = [];
  const dropSelEls = () => {
    for (const n of selEls) n.remove();
    selEls = [];
  };
  const lineBox = (l) => [Math.min(l[0][0], l[1][0]), Math.min(l[0][1], l[1][1]), Math.max(l[0][0], l[1][0]), Math.max(l[0][1], l[1][1])];
  const asSel = (i, a) => ({
    i,
    idx: a.idx,
    type: a.type,
    rect: a.line ? lineBox(a.line) : a.rect.slice(),
    line: a.line ? a.line.map((p) => p.slice()) : null,
    color: a.color || null,
    width: a.width || null,
    ends: a.ends ? [a.ends.start, a.ends.end] : null,
    headKey: headKeyOf(a.ends),
    text: a.text != null ? a.text : null,
    size: a.size || null,
    tcolor: a.tcolor || null,
  });

  function clearSel() {
    if (!sel) return;
    sel = null;
    dropSelEls();
    renderTray();
  }

  function setSel(s) {
    sel = s;
    drawSel();
    renderTray();
  }

  function drawSel(preview) {
    dropSelEls();
    if (!sel || !pageEls[sel.i]) return;
    const L = edLayer(sel.i);
    const s = sel;
    const add = (n) => {
      L.append(n);
      selEls.push(n);
      return n;
    };
    const live = (cur) => {
      s.rect = cur.rect || lineBox(cur.line);
      if (cur.line) s.line = cur.line;
      drawSel(true);
    };
    const commit = (cur, moved) => {
      if (!moved) return drawSel();
      const o = s.line ? { line: cur.line } : { rect: cur.rect };
      s.rect = cur.rect || lineBox(cur.line);
      if (cur.line) s.line = cur.line;
      drawSel();
      edit(() => engine.updateAnnot(s.i, s.idx, o), [s.i]);
    };
    if (preview && s.color && (s.type === "Square" || s.type === "Circle" || s.type === "Line")) {
      const kind = s.type === "Square" ? "rect" : s.type === "Circle" ? "ellipse" : "line";
      const a = s.line ? s.line[0] : [s.rect[0], s.rect[1]];
      const b = s.line ? s.line[1] : [s.rect[2], s.rect[3]];
      add(svgShape(kind, a, b, s.color, s.width || 2, s.ends));
    }
    if (s.line) {
      const sv = document.createElementNS(SVGNS, "svg");
      sv.setAttribute("class", "shsvg selsvg");
      const mkl = (cls) => {
        const n = document.createElementNS(SVGNS, "line");
        n.setAttribute("x1", s.line[0][0] * zoom);
        n.setAttribute("y1", s.line[0][1] * zoom);
        n.setAttribute("x2", s.line[1][0] * zoom);
        n.setAttribute("y2", s.line[1][1] * zoom);
        n.setAttribute("class", cls);
        sv.append(n);
        return n;
      };
      mkl("selline");
      const hit = mkl("selhit");
      hit.addEventListener("pointerdown", (e) => gesture(e, { i: s.i, kind: "move", line: s.line, update: live, end: commit }));
      add(sv);
      for (const k of ["p1", "p2"]) {
        const hd = h("div", { class: "hd ep" });
        hd.style.left = s.line[k === "p1" ? 0 : 1][0] * zoom + "px";
        hd.style.top = s.line[k === "p1" ? 0 : 1][1] * zoom + "px";
        hd.addEventListener("pointerdown", (e) => gesture(e, { i: s.i, kind: k, line: s.line, update: live, end: commit }));
        add(hd);
      }
      return;
    }
    const box = h("div", { class: "selbox" });
    if (preview && s.type === "FreeText" && s.color) box.style.background = cssRgb(s.color) + "";
    place(box, s.rect);
    box.addEventListener("pointerdown", (e) => gesture(e, { i: s.i, kind: "move", rect: s.rect, update: live, end: commit }));
    add(box);
    if (s.type !== "Text") {
      for (const c of CORNERS) {
        const hd = h("div", { class: "hd " + c });
        cornerPos(hd, c, s.rect);
        hd.addEventListener("pointerdown", (e) => gesture(e, { i: s.i, kind: "resize", corner: c, rect: s.rect, lock: s.type === "Stamp", min: s.type === "FreeText" ? 36 : 6, update: live, end: commit }));
        add(hd);
      }
    }
  }

  async function reloadSel() {
    const s = sel;
    if (!s) return;
    try {
      const list = await engine.pageAnnots(s.i);
      const a = list.find((x) => x.idx === s.idx && x.type === s.type);
      if (sel !== s) return;
      if (!a) return clearSel();
      sel = asSel(s.i, a);
      drawSel();
      renderTray();
    } catch (e) {}
  }

  async function selectLast(i, type) {
    try {
      const list = await engine.pageAnnots(i);
      const a = [...list].reverse().find((x) => x.type === type);
      if (a) setSel(asSel(i, a));
    } catch (e) {}
  }

  function applySel(o) {
    const s = sel;
    if (!s) return;
    if (o.color) s.color = o.color;
    if (o.width) s.width = o.width;
    if (o.text != null) s.text = o.text;
    if (o.size) s.size = o.size;
    if (o.tcolor) s.tcolor = o.tcolor;
    if (o.ends) {
      s.ends = o.ends;
      s.headKey = HEADS.find((x) => x[3][0] === o.ends[0] && x[3][1] === o.ends[1])?.[0] || "none";
    }
    renderTray();
    return edit(() => engine.updateAnnot(s.i, s.idx, o), [s.i]);
  }

  // edit the words of the selected note
  function editNoteText() {
    const s = sel;
    if (!s || s.type !== "FreeText") return;
    const ta = h("textarea", { class: "field ta", rows: 5, placeholder: "Nội dung ghi chú…" });
    ta.value = s.text || "";
    sheet((close) => [
      h("h2", {}, "Sửa ghi chú"),
      ta,
      h("button", { class: "pill", onclick: () => {
        const t = ta.value.trim();
        close();
        if (t && t !== s.text && sel === s) applySel({ text: t });
      } }, "Lưu"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => ta.focus(), 80);
  }

  // controls for the selected annotation: shared by the phone options row and the desktop ribbon bar
  const noteFillRow = (s) => {
    const sw = h("div", { class: "swatches" });
    SWATCHES.forEach(([name, c, css]) => sw.append(h("button", { class: "sw2" + (sameColor(s.color, pastel(c)) ? " on" : ""), title: name, "aria-label": name, style: `background:${css}`, onclick: () => applySel({ color: pastel(c) }) })));
    return sw;
  };
  function selNodes() {
    const s = sel;
    const out = [h("span", { class: "hint strong" }, SEL_NAMES[s.type] || s.type)];
    if (s.type === "FreeText") {
      out.push(h("button", { class: "chip on", onclick: editNoteText }, "Sửa chữ"), noteFillRow(s));
      out.push(h("span", { class: "hint" }, "Cỡ chữ"), rangeOpt(8, 40, Math.round(s.size || 12), null, (v) => applySel({ size: v })));
    } else if (s.color) {
      out.push(swatchPick(s.color, (c) => applySel({ color: c })));
      out.push(h("span", { class: "hint" }, "Độ dày"), rangeOpt(1, 14, Math.round(s.width || 2), null, (v) => applySel({ width: v })));
      if (s.type === "Line") out.push(headChips(s.headKey, (k) => applySel({ ends: headEnds(k) })));
    } else if (s.type === "Stamp") out.push(h("span", { class: "hint" }, "Kéo ảnh để dời · kéo góc để đổi cỡ"));
    out.push(delBtn());
    return out;
  }
  function swatchPick(cur, pick) {
    const sw = h("div", { class: "swatches" });
    SWATCHES.forEach(([name, c, css]) => sw.append(h("button", { class: "sw2" + (sameColor(cur, c) ? " on" : ""), title: name, "aria-label": name, style: `background:${css}`, onclick: () => pick(c) })));
    return sw;
  }

  function deleteSel() {
    const s = sel;
    if (!s) return;
    clearSel();
    edit(() => engine.updateAnnot(s.i, s.idx, { del: true }), [s.i]);
  }

  // distance-based hit test, in page points
  function hitAnnot(list, p, tol) {
    const segDist = (a, b) => {
      const dx = b[0] - a[0];
      const dy = b[1] - a[1];
      const t = Math.max(0, Math.min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / (dx * dx + dy * dy || 1)));
      return Math.hypot(p[0] - (a[0] + t * dx), p[1] - (a[1] + t * dy));
    };
    for (let k = list.length - 1; k >= 0; k--) {
      const a = list[k];
      if (!a.box) continue;
      const [x0, y0, x1, y1] = a.rect;
      if (a.type === "Line" && a.line) {
        if (segDist(a.line[0], a.line[1]) <= Math.max(tol, (a.width || 1) / 2 + 2)) return a;
      } else if (a.type === "Square") {
        const dx = Math.min(Math.abs(p[0] - x0), Math.abs(p[0] - x1));
        const dy = Math.min(Math.abs(p[1] - y0), Math.abs(p[1] - y1));
        const inX = p[0] >= x0 - tol && p[0] <= x1 + tol;
        const inY = p[1] >= y0 - tol && p[1] <= y1 + tol;
        if ((inX && inY) && (dx <= tol || dy <= tol)) return a;
      } else if (a.type === "Circle") {
        const rx = (x1 - x0) / 2 || 1;
        const ry = (y1 - y0) / 2 || 1;
        const r = Math.hypot((p[0] - (x0 + x1) / 2) / rx, (p[1] - (y0 + y1) / 2) / ry);
        if (Math.abs(r - 1) * Math.min(rx, ry) <= tol) return a;
      } else if (p[0] >= x0 - tol && p[0] <= x1 + tol && p[1] >= y0 - tol && p[1] <= y1 + tol) return a;
    }
    return null;
  }

  pagesBox.addEventListener("click", async (e) => {
    if (tool || snapOn || !info) return;
    if (isDesk() ? ptr !== "select" : mode !== "annot") return; // on a phone, annotations are picked while the annotation bar is open
    if (performance.now() - lastGesture < 300) return;
    if (e.target.closest(".ed")) return;
    if (!mode && !hasValidPass()) return;
    const pe = e.target.closest(".page");
    if (!pe) return clearSel();
    if (!(getSelection() || "").isCollapsed) return;
    const i = +pe.dataset.i;
    const p = ptOf(e, pe);
    let list = [];
    try {
      list = await engine.pageAnnots(i);
    } catch (err) {}
    const a = hitAnnot(list, p, 7 / zoom);
    if (a) {
      getSelection()?.removeAllRanges();
      setSel(asSel(i, a));
    } else clearSel();
  });

  /* ---- drafts: a new image / stamp / signature that can still be moved and resized */
  let draft = null; // { i, buf, w, h, rect, url, src }
  let draftEls = [];
  const dropDraftEls = () => {
    for (const n of draftEls) n.remove();
    draftEls = [];
  };

  function discardDraft() {
    if (!draft) return;
    URL.revokeObjectURL(draft.url);
    draft = null;
    dropDraftEls();
  }

  function fitRect(r, pg) {
    const w = r[2] - r[0];
    const hh = r[3] - r[1];
    const x0 = Math.max(0, Math.min(pg.w - w, r[0]));
    const y0 = Math.max(0, Math.min(pg.h - hh, r[1]));
    return [x0, y0, x0 + w, y0 + hh];
  }

  // centre of what is currently visible on page i, in page points
  function viewCenter(i) {
    const pg = info.pages[i];
    const sr = scroller.getBoundingClientRect();
    const pr = pageEls[i].el.getBoundingClientRect();
    const cx = (sr.left + sr.width / 2 - pr.left) / zoom;
    const cy = (sr.top + sr.height / 2 - pr.top) / zoom;
    return [Math.max(0, Math.min(pg.w, cx)), Math.max(0, Math.min(pg.h, cy))];
  }

  function startDraft(i, img, x, y) {
    clearSel();
    const pg = info.pages[i];
    if (x == null) [x, y] = viewCenter(i);
    const W = Math.min(img.W || 180, pg.w * 0.6);
    const H = (W * img.h) / img.w;
    const keep = draft && draft.src === img.src ? draft : null;
    const rect = keep ? keep.rect : [x - W / 2, y - H / 2, x + W / 2, y + H / 2];
    const fw = rect[2] - rect[0];
    const fh = rect[3] - rect[1];
    const moved = keep ? fitRect([x - fw / 2, y - fh / 2, x + fw / 2, y + fh / 2], pg) : fitRect(rect, pg);
    if (keep) {
      keep.i = i;
      keep.rect = moved;
    } else {
      discardDraft();
      draft = { i, buf: img.buf, w: img.w, h: img.h, rect: moved, url: URL.createObjectURL(new Blob([img.buf], { type: "image/png" })), src: img.src, keepTool: img.keepTool };
    }
    drawDraft();
    renderRibbon();
  }

  function drawDraft() {
    dropDraftEls();
    if (!draft) return;
    const d = draft;
    const L = edLayer(d.i);
    const box = h("div", { class: "draftbox" }, [h("img", { src: d.url, draggable: "false", alt: "" })]);
    place(box, d.rect);
    const upd = (cur) => {
      d.rect = cur.rect;
      place(box, d.rect);
      for (const c of CORNERS) cornerPos(hds[c], c, d.rect);
      acts.style.left = d.rect[0] * zoom + "px";
      acts.style.top = (d.rect[3] * zoom + 44 > pageEls[d.i].el.clientHeight ? Math.max(0, d.rect[1] * zoom - 42) : d.rect[3] * zoom + 6) + "px";
    };
    box.addEventListener("pointerdown", (e) => gesture(e, { i: d.i, kind: "move", rect: d.rect, update: upd }));
    const hds = {};
    L.append(box);
    draftEls.push(box);
    for (const c of CORNERS) {
      const hd = h("div", { class: "hd " + c });
      cornerPos(hd, c, d.rect);
      hd.addEventListener("pointerdown", (e) => gesture(e, { i: d.i, kind: "resize", corner: c, rect: d.rect, lock: true, min: 8, update: upd }));
      hds[c] = hd;
      L.append(hd);
      draftEls.push(hd);
    }
    const acts = h("div", { class: "dact" }, [
      h("button", { class: "ok", onpointerdown: (e) => e.stopPropagation(), onclick: () => commitDraft() }, "✓ Đặt"),
      h("button", { onpointerdown: (e) => e.stopPropagation(), onclick: () => cancelDraft() }, "✕ Hủy"),
    ]);
    L.append(acts);
    draftEls.push(acts);
    upd({ rect: d.rect });
  }

  function cancelDraft() {
    discardDraft();
    if (tool === "image") {
      tool = null;
      pendingImage = null;
      renderTray();
    } else renderRibbon();
  }

  async function commitDraft() {
    const d = draft;
    if (!d) return;
    draft = null;
    dropDraftEls();
    URL.revokeObjectURL(d.url);
    const ok = await edit(() => engine.stamp(d.i, d.rect, d.buf.slice(0)), [d.i]);
    if (tool === "image") {
      tool = null;
      pendingImage = null;
      renderTray();
    } else renderRibbon();
    if (ok) selectLast(d.i, "Stamp");
  }

  // hand a freshly made picture (signature, stamp text, chosen image) to the page
  function deliverImage(img) {
    if (isDesk()) {
      if (mode !== "annot" && mode !== "edit") setMode("annot");
      if (tool !== "image") {
        tool = "image";
        renderTray();
      }
      pendingImage = img;
      startDraft(current, { ...img, src: img, W: img.sig ? 170 : 200 });
      return;
    }
    if (mode !== "annot") setMode("annot");
    tool = "image";
    pendingImage = img;
    renderTray();
    toast(img.sig ? "Chạm vào trang để đặt chữ ký" : "Chạm vào trang để đặt ảnh");
  }

  /* ------------------------------------------------ extra tools (desktop ribbon) */
  const clampPt = (p, pg) => [Math.max(0, Math.min(pg.w, p[0])), Math.max(0, Math.min(pg.h, p[1]))];

  function saveAs(buf, suffix) {
    const blob = new Blob([buf], { type: "application/pdf" });
    const a = h("a", { href: URL.createObjectURL(blob), download: (docMeta.name || "document").replace(/\.pdf$/i, "") + suffix + ".pdf" });
    document.body.append(a);
    a.click();
    setTimeout(() => {
      URL.revokeObjectURL(a.href);
      a.remove();
    }, 4000);
  }

  // "Save as": name the copy, then either download it or add it to the library as a new document
  function saveCopyDialog() {
    const base = (docMeta.name || "document").replace(/\.pdf$/i, "");
    const name = h("input", { class: "field", type: "text", value: base + " (copy)", autocomplete: "off" });
    const finalName = () => (name.value.trim().replace(/[\\/:*?"<>|]+/g, "_") || base + " (copy)").replace(/\.pdf$/i, "") + ".pdf";
    sheet((close) => [
      h("h2", {}, "Lưu thành bản sao"),
      h("p", {}, "Tạo một file PDF mới từ tài liệu đang mở (đã gồm các chú thích). Bản gốc không thay đổi."),
      name,
      h("button", { class: "pill", onclick: async () => {
        try {
          const buf = await engine.save();
          const fn = finalName();
          const a = h("a", { href: URL.createObjectURL(new Blob([buf], { type: "application/pdf" })), download: fn });
          document.body.append(a);
          a.click();
          setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 4000);
          close();
          toast("Đã tải bản sao về máy");
        } catch (e) {
          toast("Không lưu được: " + e.message);
        }
      } }, "Tải về máy"),
      onSaveCopy &&
        h("button", { class: "pill ghost", onclick: async () => {
          try {
            const buf = await engine.save();
            await onSaveCopy(finalName(), new Blob([buf], { type: "application/pdf" }));
            close();
            toast("Đã lưu bản sao vào thư viện");
          } catch (e) {
            toast("Không lưu được: " + e.message);
          }
        } }, "Lưu vào thư viện"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => { name.focus(); name.select(); }, 80);
  }

  function toggleSnap() {
    const was = snapOn;
    if (mode) setMode(null);
    tool = null;
    snapOn = !was;
    renderTray();
    if (snapOn) toast("Kéo chọn vùng trên trang cần chụp");
  }

  async function doSnap(s, r) {
    s.box.remove();
    snapOn = false;
    renderTray();
    const c = pageEls[s.i] && pageEls[s.i].canvas;
    const pg = info.pages[s.i];
    if (!c || !c.width) return toast("Trang chưa hiển thị xong, hãy thử lại");
    const k = c.width / pg.w;
    const out = document.createElement("canvas");
    out.width = Math.max(1, Math.round((r[2] - r[0]) * k));
    out.height = Math.max(1, Math.round((r[3] - r[1]) * k));
    out.getContext("2d").drawImage(c, r[0] * k, r[1] * k, out.width, out.height, 0, 0, out.width, out.height);
    const blob = await new Promise((res) => out.toBlob(res, "image/png"));
    const url = URL.createObjectURL(blob);
    sheet(
      (close) => [
        h("h2", {}, "Ảnh đã chụp"),
        h("img", { class: "snapimg", src: url, alt: "" }),
        h("button", { class: "pill", onclick: async () => {
          try {
            await navigator.clipboard.write([new ClipboardItem({ "image/png": blob })]);
            toast("Đã sao chép ảnh");
          } catch (e) {
            toast("Trình duyệt không cho sao chép ảnh, hãy dùng Tải ảnh PNG");
          }
        } }, "Sao chép ảnh"),
        h("button", { class: "pill ghost", onclick: () => {
          const a = h("a", { href: url, download: `H2X-trang-${s.i + 1}.png` });
          document.body.append(a);
          a.click();
          a.remove();
        } }, "Tải ảnh PNG"),
        h("button", { class: "pill ghost", onclick: close }, "Đóng"),
      ],
      { onClose: () => setTimeout(() => URL.revokeObjectURL(url), 1000) }
    );
  }

  async function doShape(s, r, p) {
    const pg = info.pages[s.i];
    const kind = opt.shape;
    const color = colorOf("shape");
    const width = opt.shapeWidth;
    const isLine = kind === "line" || kind === "arrow";
    const o = isLine ? { p1: s.p0, p2: clampPt(p, pg), color, width, ends: shapeEnds() } : { rect: r, color, width };
    const ok = await edit(() => engine.shape(s.i, isLine ? "line" : kind, o), [s.i]);
    s.box.remove();
    if (ok && isDesk()) selectLast(s.i, kind === "rect" ? "Square" : kind === "ellipse" ? "Circle" : "Line");
  }

  function placeSticky(i, x, y) {
    const ta = h("textarea", { class: "field ta", rows: 4, placeholder: "Nội dung ghi chú…" });
    sheet((close) => [
      h("h2", {}, "Ghi chú dán"),
      ta,
      h("button", { class: "pill", onclick: async () => {
        const text = ta.value.trim();
        close();
        if (!text) return;
        const pg = info.pages[i];
        await edit(() => engine.sticky(i, Math.max(2, Math.min(pg.w - 22, x)), Math.max(2, Math.min(pg.h - 22, y)), text, colorOf("sticky")), [i]);
      } }, "Thêm ghi chú"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => ta.focus(), 80);
  }

  async function placeStamp(i, x, y) {
    const [label, css] = STAMPS[opt.stamp];
    const c = document.createElement("canvas");
    const ctx = c.getContext("2d");
    const font = "700 44px Montserrat, Arial, sans-serif";
    ctx.font = font;
    c.width = Math.ceil(ctx.measureText(label).width) + 64;
    c.height = 112;
    ctx.font = font;
    ctx.fillStyle = css;
    ctx.strokeStyle = css;
    ctx.lineWidth = 6;
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.beginPath();
    ctx.roundRect(4, 4, c.width - 8, c.height - 8, 14);
    ctx.stroke();
    ctx.fillText(label, c.width / 2, c.height / 2 + 3);
    const blob = await new Promise((res) => c.toBlob(res, "image/png"));
    const buf = await blob.arrayBuffer();
    if (isDesk()) return startDraft(i, { buf, w: c.width, h: c.height, src: null, W: 170 }, x, y);
    const pg = info.pages[i];
    const W = Math.min(170, pg.w * 0.5);
    const H = (W * c.height) / c.width;
    const x0 = Math.max(2, Math.min(pg.w - W - 2, x - W / 2));
    const y0 = Math.max(2, Math.min(pg.h - H - 2, y - H / 2));
    await edit(() => engine.stamp(i, [x0, y0, x0 + W, y0 + H], buf), [i]);
  }

  // Signature pad. stampMode = "Dấu ký": a visible signature stamp (name + date/time + optional drawing).
  // It is NOT a certificate-based digital signature.
  function openSignPad(stampMode) {
    const cv = h("canvas", { class: "signpad", width: 560, height: stampMode ? 180 : 220 });
    const ctx = cv.getContext("2d");
    ctx.lineWidth = 4;
    ctx.lineCap = ctx.lineJoin = "round";
    ctx.strokeStyle = "#101a4a";
    let drawing = false;
    let last = null;
    let bb = null;
    const pos = (e) => {
      const r = cv.getBoundingClientRect();
      return [((e.clientX - r.left) * cv.width) / r.width, ((e.clientY - r.top) * cv.height) / r.height];
    };
    const grow = (p) => {
      bb = bb ? [Math.min(bb[0], p[0]), Math.min(bb[1], p[1]), Math.max(bb[2], p[0]), Math.max(bb[3], p[1])] : [p[0], p[1], p[0], p[1]];
    };
    cv.addEventListener("pointerdown", (e) => {
      e.preventDefault();
      cv.setPointerCapture(e.pointerId);
      drawing = true;
      last = pos(e);
      grow(last);
      ctx.beginPath();
      ctx.moveTo(last[0], last[1]);
      ctx.lineTo(last[0] + 0.1, last[1]);
      ctx.stroke();
    });
    cv.addEventListener("pointermove", (e) => {
      if (!drawing) return;
      const p = pos(e);
      grow(p);
      ctx.beginPath();
      ctx.moveTo(last[0], last[1]);
      ctx.lineTo(p[0], p[1]);
      ctx.stroke();
      last = p;
    });
    const up = () => (drawing = false);
    cv.addEventListener("pointerup", up);
    cv.addEventListener("pointercancel", up);

    let savedName = "";
    try {
      savedName = localStorage.getItem("h2x_signname") || "";
    } catch (e) {}
    const nameIn = h("input", { class: "field", type: "text", placeholder: "Họ tên người ký", value: savedName, autocomplete: "off" });
    const dateChk = h("input", { type: "checkbox", checked: true });
    const dateRow = h("label", { class: "chk" }, [dateChk, "Ghi ngày giờ ký"]);

    // the drawn signature, cropped to its bounding box (null when nothing was drawn)
    const cropDrawing = () => {
      if (!bb) return null;
      const pad = 10;
      const x0 = Math.max(0, Math.floor(bb[0] - pad));
      const y0 = Math.max(0, Math.floor(bb[1] - pad));
      const w = Math.min(cv.width - x0, Math.ceil(bb[2] - bb[0] + pad * 2));
      const hh = Math.min(cv.height - y0, Math.ceil(bb[3] - bb[1] + pad * 2));
      const out = document.createElement("canvas");
      out.width = w;
      out.height = hh;
      out.getContext("2d").drawImage(cv, x0, y0, w, hh, 0, 0, w, hh);
      return out;
    };
    const toPng = async (c) => ({ buf: await (await new Promise((res) => c.toBlob(res, "image/png"))).arrayBuffer(), w: c.width, h: c.height });

    const pad2 = (n) => String(n).padStart(2, "0");
    const stamp = async () => {
      const name = nameIn.value.trim();
      if (!name) return toast("Hãy nhập họ tên người ký");
      try {
        localStorage.setItem("h2x_signname", name);
      } catch (e) {}
      const d = new Date();
      const when = `${pad2(d.getDate())}/${pad2(d.getMonth() + 1)}/${d.getFullYear()} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
      const sig = cropDrawing();
      const font1 = "700 30px Montserrat, Arial, sans-serif";
      const font2 = "500 24px Montserrat, Arial, sans-serif";
      const m = document.createElement("canvas").getContext("2d");
      m.font = font1;
      const l1 = (getLang() === "en" ? "Signed by: " : "Ký bởi: ") + name;
      const l2 = (getLang() === "en" ? "Date: " : "Ngày: ") + when;
      const tw = Math.max(m.measureText(l1).width, (m.font = font2, m.measureText(l2).width));
      const sigH = sig ? 150 : 0;
      const W = Math.ceil(Math.max(tw + 60, sig ? 360 : 0, 300));
      const Hh = 36 + sigH + (dateChk.checked ? 84 : 52);
      const c = document.createElement("canvas");
      c.width = W;
      c.height = Hh;
      const g = c.getContext("2d");
      g.fillStyle = "#ffffffd9";
      g.beginPath();
      g.roundRect(3, 3, W - 6, Hh - 6, 12);
      g.fill();
      g.strokeStyle = "#1f3a8a";
      g.lineWidth = 5;
      g.stroke();
      if (sig) {
        const sc = Math.min((W - 60) / sig.width, (sigH - 10) / sig.height);
        const sw = sig.width * sc;
        const sh = sig.height * sc;
        g.drawImage(sig, (W - sw) / 2, 18 + (sigH - 10 - sh) / 2, sw, sh);
      }
      g.fillStyle = "#14214f";
      g.textBaseline = "middle";
      g.font = font1;
      g.fillText(l1, 30, 18 + sigH + 22);
      if (dateChk.checked) {
        g.font = font2;
        g.fillStyle = "#3a4a80";
        g.fillText(l2, 30, 18 + sigH + 58);
      }
      return { ...(await toPng(c)), sig: true };
    };

    sheet((close) => [
      h("h2", {}, stampMode ? "Dấu ký" : "Chữ ký"),
      stampMode
        ? h("p", {}, "Tạo một dấu ký hiển thị (họ tên, ngày giờ, chữ ký tay nếu muốn). Đây không phải chữ ký số có chứng thư số.")
        : h("p", {}, "Dùng chuột hoặc ngón tay ký vào ô bên dưới."),
      stampMode && nameIn,
      stampMode && dateRow,
      stampMode && h("p", { class: "hint" }, "Chữ ký tay (không bắt buộc):"),
      cv,
      h("button", { class: "pill", onclick: async () => {
        let img;
        if (stampMode) {
          img = await stamp();
          if (!img) return;
        } else {
          const c = cropDrawing();
          if (!c) return toast("Hãy ký vào ô trước");
          img = { ...(await toPng(c)), sig: true };
        }
        close();
        deliverImage(img);
      } }, stampMode ? "Tạo dấu ký" : "Chèn chữ ký"),
      h("button", { class: "pill ghost", onclick: () => {
        ctx.clearRect(0, 0, cv.width, cv.height);
        bb = null;
      } }, "Xóa chữ ký tay"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    if (stampMode) setTimeout(() => nameIn.focus(), 80);
  }

  function copySelection() {
    const t = (getSelection() || "").toString().trim();
    if (!t) return toast("Hãy bôi chọn văn bản trước");
    navigator.clipboard.writeText(t).then(
      () => toast("Đã sao chép văn bản"),
      () => toast("Trình duyệt không cho sao chép")
    );
  }

  async function printDoc() {
    try {
      const buf = await engine.save();
      const url = URL.createObjectURL(new Blob([buf], { type: "application/pdf" }));
      const f = h("iframe", { style: "position:fixed;right:0;bottom:0;width:0;height:0;border:0", src: url });
      f.addEventListener("load", () => {
        try {
          f.contentWindow.focus();
          f.contentWindow.print();
        } catch (e) {
          window.open(url);
        }
      });
      document.body.append(f);
      setTimeout(() => {
        f.remove();
        URL.revokeObjectURL(url);
      }, 180000);
    } catch (e) {
      toast("Không in được: " + e.message);
    }
  }

  function toggleNight() {
    night = !night;
    root.classList.toggle("night", night);
    renderRibbon();
  }

  function askPassword() {
    const a = h("input", { class: "field", type: "password", placeholder: "Mật khẩu", autocomplete: "new-password" });
    const b = h("input", { class: "field", type: "password", placeholder: "Nhập lại mật khẩu", autocomplete: "new-password" });
    sheet((close) => [
      h("h2", {}, "Đặt mật khẩu"),
      h("p", {}, "Lưu ra một bản PDF mới được khóa bằng mật khẩu (AES-256). Bản đang mở không thay đổi."),
      a,
      b,
      h("button", { class: "pill", onclick: async () => {
        if (a.value.length < 4) return toast("Mật khẩu cần ít nhất 4 ký tự");
        if (a.value !== b.value) return toast("Hai mật khẩu chưa giống nhau");
        if (a.value.includes(",")) return toast("Mật khẩu không dùng dấu phẩy");
        try {
          const buf = await engine.saveProtected(a.value);
          close();
          saveAs(buf, "-locked");
          toast("Đã lưu bản PDF có mật khẩu");
        } catch (e) {
          toast("Không đặt được mật khẩu: " + e.message);
        }
      } }, "Lưu bản có mật khẩu"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
    setTimeout(() => a.focus(), 80);
  }

  async function shareFile() {
    try {
      const buf = await engine.save();
      const name = (docMeta.name || "document").replace(/\.pdf$/i, "") + "-H2X.pdf";
      const file = new File([buf], name, { type: "application/pdf" });
      if (navigator.canShare && navigator.canShare({ files: [file] })) await navigator.share({ files: [file], title: name });
      else {
        saveAs(buf, "-H2X");
        toast("Trình duyệt này chưa hỗ trợ chia sẻ, đã lưu file về máy");
      }
    } catch (e) {
      if (e && e.name !== "AbortError") toast("Không chia sẻ được: " + e.message);
    }
  }

  // sidebar "Comments": every annotation in the document, click to jump
  let cmGen = 0;
  const CM_TYPES = {
    Highlight: "Tô sáng",
    Underline: "Gạch chân",
    StrikeOut: "Gạch ngang",
    Squiggly: "Gạch lượn sóng",
    Ink: "Nét vẽ",
    FreeText: "Văn bản",
    Text: "Ghi chú",
    Stamp: "Ảnh / con dấu",
    Square: "Hình chữ nhật",
    Circle: "Elip",
    Line: "Đường thẳng",
  };
  async function drawComments() {
    const gen = ++cmGen;
    sidePanel.querySelector(".cmlist")?.remove();
    const box = h("div", { class: "navbody cmlist" }, h("p", { class: "cm-empty" }, "Đang tải…"));
    sidePanel.append(box);
    let list = [];
    try {
      list = await engine.annots();
    } catch (e) {}
    if (gen !== cmGen || sideTab !== "comments") return;
    box.replaceChildren();
    if (!list.length) return box.append(h("p", { class: "cm-empty" }, "Chưa có chú thích nào trong tài liệu."));
    list.sort((p, q) => p.page - q.page || p.y - q.y);
    for (const a of list) {
      box.append(h("button", { class: "cm", onclick: () => gotoPage(a.page) }, [h("span", { class: "ct" }, CM_TYPES[a.type] || a.type), a.text ? h("span", { class: "cx" }, a.text) : null, h("span", { class: "cp" }, "Trang " + (a.page + 1))]));
    }
  }

  /* --------------------------------------------- selection → markup tools */
  function hideSel() {
    selPop.classList.add("hidden");
  }

  document.addEventListener("selectionchange", () => {
    if (root.classList.contains("hidden")) return;
    clearTimeout(selTimer);
    if (mkDrag) return; // still dragging: wait for the finger to lift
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
    if (mode === "annot" && (tool === "highlight" || tool === "underline" || tool === "strike" || tool === "squiggly")) {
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

    /* zoom: pinch / Ctrl+wheel / + - keys. The current slide is scaled with a CSS transform and,
       once the gesture settles, re-rendered at a higher resolution so it stays sharp. */
    const ZMAX = 5;
    let z = 1, tx = 0, ty = 0, sharpened = false, sharpTimer = 0;
    const cvNow = () => slots[0].firstChild;
    const badge = h("button", { class: "pzoom hidden", onpointerdown: (e) => e.stopPropagation(), onclick: () => resetZoom(true) }, "100%");
    ov.append(badge);
    const clampPan = () => {
      const cv = cvNow();
      const mx = Math.max(0, (cv.offsetWidth * z - ov.clientWidth) / 2);
      const my = Math.max(0, (cv.offsetHeight * z - ov.clientHeight) / 2);
      tx = Math.min(mx, Math.max(-mx, tx));
      ty = Math.min(my, Math.max(-my, ty));
    };
    const applyZoom = () => {
      cvNow().style.transform = z > 1 ? `translate3d(${tx}px,${ty}px,0) scale(${z})` : "";
      badge.classList.toggle("hidden", z <= 1);
      badge.textContent = Math.round(z * 100) + "%";
      ov.style.cursor = z > 1 ? "grab" : "";
    };
    const sharpen = async () => {
      if (z <= 1.05 || !info) return;
      const idx = i;
      const pg = info.pages[idx];
      const fit = Math.min(innerWidth / pg.w, innerHeight / pg.h);
      let s = fit * Math.min(window.devicePixelRatio || 1, 2) * z;
      if (pg.w * s * pg.h * s > MAX_PIXELS) s = Math.sqrt(MAX_PIXELS / (pg.w * pg.h));
      const my = ++tokens[0];
      try {
        const r = await engine.render(idx, s);
        if (my !== tokens[0] || idx !== i || z <= 1.05) return;
        const cv = cvNow();
        cv.width = r.width;
        cv.height = r.height;
        cv.getContext("2d").putImageData(new ImageData(new Uint8ClampedArray(r.data), r.width, r.height), 0, 0);
        sharpened = true;
      } catch (e) {}
    };
    const sharpenLater = () => {
      clearTimeout(sharpTimer);
      sharpTimer = setTimeout(sharpen, 260);
    };
    const resetZoom = (repaint) => {
      clearTimeout(sharpTimer);
      const had = z > 1;
      z = 1; tx = 0; ty = 0;
      if (had) applyZoom();
      if (sharpened) {
        sharpened = false;
        if (repaint) paint(0, i); // back to the normal-size bitmap
      }
    };
    const zoomAt = (nz, cx, cy) => {
      nz = Math.min(ZMAX, nz);
      if (nz <= 1.02) return resetZoom(true);
      const k = nz / z;
      const ox = cx - ov.clientWidth / 2;
      const oy = cy - ov.clientHeight / 2;
      tx = ox - (ox - tx) * k;
      ty = oy - (oy - ty) * k;
      z = nz;
      clampPan();
      applyZoom();
      sharpenLater();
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
      if (z > 1) resetZoom(false);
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
      clearTimeout(sharpTimer);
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
      else if (e.key === "+" || e.key === "=") zoomAt(z * 1.25, ov.clientWidth / 2, ov.clientHeight / 2);
      else if (e.key === "-" || e.key === "_") zoomAt(z / 1.25, ov.clientWidth / 2, ov.clientHeight / 2);
      else if (e.key === "0") resetZoom(true);
    };
    const onPop = () => exit(true); // the browser/phone Back button
    const onFs = () => { if (!document.fullscreenElement) exit(false); };
    const onResize = () => { resetZoom(false); layout(0, false); paintAll(); };
    addEventListener("keydown", onKey);
    addEventListener("popstate", onPop);
    addEventListener("resize", onResize);
    document.addEventListener("fullscreenchange", onFs);

    // touch / mouse: drag follows the finger; two fingers pinch-zoom; a zoomed page is panned
    let drag = null;
    let pan = null;
    let pinch = null;
    let blockSingle = false; // after a pinch, the remaining finger must not turn into a swipe
    const pts = new Map();
    const mid = () => {
      const [a, b] = [...pts.values()];
      return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, d: Math.hypot(a.x - b.x, a.y - b.y) || 1 };
    };
    ov.addEventListener("pointerdown", (e) => {
      pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
      try { ov.setPointerCapture?.(e.pointerId); } catch (err) {}
      if (pts.size === 2) {
        drag = null;
        pan = null;
        layout(0, false);
        const m = mid();
        pinch = { z0: z, d0: m.d, x: m.x, y: m.y };
        blockSingle = true;
        return;
      }
      if (busy || blockSingle) return;
      if (z > 1) {
        pan = { x: e.clientX, y: e.clientY, tx, ty };
        ov.style.cursor = "grabbing";
      } else drag = { x: e.clientX, t: performance.now(), dx: 0, moved: false };
    });
    ov.addEventListener("pointermove", (e) => {
      if (pts.has(e.pointerId)) pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
      if (pinch && pts.size >= 2) {
        const m = mid();
        const nz = Math.max(1, Math.min(ZMAX, pinch.z0 * (m.d / pinch.d0)));
        // keep the point between the fingers where it was, and follow the fingers' movement
        const ox = pinch.x - ov.clientWidth / 2;
        const oy = pinch.y - ov.clientHeight / 2;
        const k = nz / z;
        tx = ox - (ox - tx) * k + (m.x - pinch.x);
        ty = oy - (oy - ty) * k + (m.y - pinch.y);
        z = nz;
        pinch.x = m.x;
        pinch.y = m.y;
        clampPan();
        applyZoom();
        return;
      }
      if (pan) {
        tx = pan.tx + (e.clientX - pan.x);
        ty = pan.ty + (e.clientY - pan.y);
        clampPan();
        applyZoom();
        return;
      }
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
    const up = (e) => {
      pts.delete(e.pointerId);
      if (pinch && pts.size < 2) {
        pinch = null;
        if (z < 1.02) resetZoom(true);
        else sharpenLater();
      }
      if (pts.size === 0) blockSingle = false;
      if (pan) {
        pan = null;
        ov.style.cursor = z > 1 ? "grab" : "";
        return;
      }
      release(e);
    };
    ov.addEventListener("pointerup", up);
    ov.addEventListener("pointercancel", (e) => {
      pts.delete(e.pointerId);
      if (pts.size === 0) blockSingle = false;
      pinch = null;
      drag = null;
      pan = null;
      if (z > 1) sharpenLater();
      else layout(0, animate);
    });
    // PC: Ctrl+wheel (also a trackpad pinch) zooms at the pointer; the wheel pans while zoomed
    ov.addEventListener(
      "wheel",
      (e) => {
        e.preventDefault();
        if (e.ctrlKey || e.metaKey) {
          const speed = Math.abs(e.deltaY) >= 50 ? 0.002 : 0.01; // mouse wheel vs. trackpad pinch
          zoomAt(z * Math.exp(-e.deltaY * speed), e.clientX, e.clientY);
        } else if (z > 1) {
          tx -= e.deltaX;
          ty -= e.deltaY;
          clampPan();
          applyZoom();
        }
      },
      { passive: false }
    );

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
