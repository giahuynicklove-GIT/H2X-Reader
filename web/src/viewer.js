// PDF viewer — same layout as the Android app:
//   top bar    : Xong/Back · title · undo · redo · save · bookmark · more
//   bottom bar : Mục lục · Chú thích · Chỉnh sửa · Trang · Thêm  (+ page slider)
//   Chú thích  : pen, highlight, underline, strike-through, text note        (Advanced)
//   Chỉnh sửa  : image, rotate page, delete page                             (Advanced)
import { tr } from "./i18n.js";
import { h, icon, ic, sheet, toast, flags } from "./ui.js";
import { onAccessChange, hasValidPass } from "./access.js";
import { getPref, showSettings } from "./settings.js";
import { showAccount } from "./account.js";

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
  let snapOn = false;
  let night = false;
  let stroke = null;
  const opt = { color: { pen: 1, highlight: 3, underline: 1, strike: 1, squiggly: 1, note: 0, shape: 1, sticky: 3 }, penWidth: 3, opacity: 1, noteSize: 14, shape: "rect", shapeWidth: 2, stamp: 0 };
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
  def("fillsign", ic.fillsign, "Điền & ký", gated("Chú thích", () => openSignPad()));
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
  devc("digsign", ic.sb_signature, "Chữ ký số");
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
    file: [["library", "save", "close"], ["print"], ["settings", "account"]],
    home: [["hand", "select", "snapshot"], ["clipboard"], ["zoomin", "zoomout", "fitp", "reflow", "rotview"], ["typewriter", "highlight", "link", "bookmark"], ["image", "attach", "avmedia", "fillsign"], ["find", "present"]],
    annot: [["highlight", "underline", "strike", "squiggly"], ["typewriter", "stickynote", "callout", "textbox"], ["pen", "shapes", "stamp", "measure"], ["link", "attach"]],
    edit: [["image", "rotL", "rotR", "delPage"], ["crop", "ocr"]],
    view: [["hand", "select"], ["zoomin", "zoomout", "fitw", "fitp"], ["vsingle", "vcont", "vfacing", "vface"], ["rotview", "reflow", "night"], ["present", "fullscreen"]],
    form: [["formfill", "formtext"]],
    protect: [["password", "digsign"]],
    share: [["save", "share", "print"]],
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
  const desktop = h("div", { class: "desktop" }, [h("div", { class: "dtop" }, [libBtn, h("div", { class: "dchip", title: "" }, docTabTitle), ribbonTabs, h("div", { class: "grow" }), quick, tellWrap]), ribbonPanel]);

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
      if (mode === rtab) {
        const nodes = optionNodes();
        if (nodes.length) g.push(h("div", { class: "rgroup ropts" }, nodes));
      }
    }
    ribbonPanel.replaceChildren(...g);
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
    snapOn = false;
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
      ];
    }
    if (!["pen", "highlight", "underline", "strike", "squiggly", "note"].includes(tool)) return [];
    const out = [swatchRow(tool)];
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
    const i = +pe.dataset.i;
    if (tool === "pen") {
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      stroke = { i, pe, pts: [ptOf(e, pe)], canvas: drawCanvas(pe), id: e.pointerId };
      paintStroke();
    } else if (tool === "note" || tool === "image" || tool === "sticky" || tool === "stamp") {
      stroke = { i, pe, place: true, x: e.clientX, y: e.clientY, id: e.pointerId };
    } else if (tool === "link" || tool === "shape") {
      e.preventDefault();
      pe.setPointerCapture(e.pointerId);
      const box = h("div", { class: "lkbox" });
      pe.append(box);
      stroke = { i, pe, link: true, kind: tool, p0: ptOf(e, pe), box, id: e.pointerId };
    }
  });

  pagesBox.addEventListener("pointermove", (e) => {
    if (!stroke || stroke.id !== e.pointerId || stroke.place) return;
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
      const [x, y] = ptOf(e, s.pe);
      if (tool === "note") return placeNote(s.i, x, y);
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
    const W = Math.min(pendingImage.sig ? 130 : 180, pg.w * 0.6);
    const H = (W * ih) / w;
    const x0 = Math.max(2, Math.min(pg.w - W - 2, x - W / 2));
    const y0 = Math.max(2, Math.min(pg.h - H - 2, y - H / 2));
    const copy = buf.slice(0);
    await edit(() => engine.stamp(i, [x0, y0, x0 + W, y0 + H], copy), [i]);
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
    const o = kind === "line" || kind === "arrow" ? { p1: s.p0, p2: clampPt(p, pg), color, width } : { rect: r, color, width };
    await edit(() => engine.shape(s.i, kind, o), [s.i]);
    s.box.remove();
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
    const pg = info.pages[i];
    const W = Math.min(170, pg.w * 0.5);
    const H = (W * c.height) / c.width;
    const x0 = Math.max(2, Math.min(pg.w - W - 2, x - W / 2));
    const y0 = Math.max(2, Math.min(pg.h - H - 2, y - H / 2));
    await edit(() => engine.stamp(i, [x0, y0, x0 + W, y0 + H], buf), [i]);
  }

  function openSignPad() {
    const cv = h("canvas", { class: "signpad", width: 560, height: 220 });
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
    sheet((close) => [
      h("h2", {}, "Chữ ký"),
      h("p", {}, "Dùng chuột hoặc ngón tay ký vào ô bên dưới."),
      cv,
      h("button", { class: "pill", onclick: async () => {
        if (!bb) return toast("Hãy ký vào ô trước");
        const pad = 10;
        const x0 = Math.max(0, Math.floor(bb[0] - pad));
        const y0 = Math.max(0, Math.floor(bb[1] - pad));
        const w = Math.min(cv.width - x0, Math.ceil(bb[2] - bb[0] + pad * 2));
        const hh = Math.min(cv.height - y0, Math.ceil(bb[3] - bb[1] + pad * 2));
        const out = document.createElement("canvas");
        out.width = w;
        out.height = hh;
        out.getContext("2d").drawImage(cv, x0, y0, w, hh, 0, 0, w, hh);
        const blob = await new Promise((res) => out.toBlob(res, "image/png"));
        const buf = await blob.arrayBuffer();
        close();
        if (mode !== "annot") setMode("annot");
        tool = "image";
        pendingImage = { buf, w, h: hh, sig: true };
        renderTray();
        toast("Chạm vào trang để đặt chữ ký");
      } }, "Chèn chữ ký"),
      h("button", { class: "pill ghost", onclick: () => {
        ctx.clearRect(0, 0, cv.width, cv.height);
        bb = null;
      } }, "Xóa"),
      h("button", { class: "pill ghost", onclick: close }, "Hủy"),
    ]);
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
