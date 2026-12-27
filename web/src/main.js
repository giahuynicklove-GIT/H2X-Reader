import { h, sheet, toast, flags } from "./ui.js";
import { PdfEngine } from "./pdf.js";
import { createLibrary } from "./library.js";
import { createViewer } from "./viewer.js";
import { requireAdvanced } from "./account.js";
import { initAccess } from "./access.js";
import { finishGhmReturn } from "./account.js";
import { docs, newId } from "./store.js";
import { initAndroid } from "./android.js";

const app = document.getElementById("app");
const engine = new PdfEngine();
let crashShown = false;
engine.onCrash = () => {
  if (crashShown) return;
  crashShown = true;
  toast("Bộ xử lý PDF bị dừng, có thể do file quá nặng. Hãy tải lại trang rồi mở lại file.");
};

const library = createLibrary({
  onOpen: (id) => openDoc(id),
  onFiles: (files) => addFiles(files),
});

const viewer = createViewer({
  engine,
  requireAdvanced: (name, cb) => requireAdvanced(name, cb || (() => {})),
  onMeta: (meta) => docs.put(meta),
  onBack: () => {
    if (history.state && history.state.view === "viewer") history.back();
    else closeViewer();
  },
  onSaveCopy: async (name, blob) => {
    const id = newId();
    await docs.putBlob(id, blob);
    await docs.put({ id, name, size: blob.size, lastOpened: Date.now(), favorite: false, thumb: null });
  },
  onChanged: async (meta, blob) => {
    meta.size = blob.size;
    await docs.putBlob(meta.id, blob);
    await docs.put(meta);
  },
});

app.append(library.el, viewer.el);

function closeViewer() {
  viewer.hide();
  library.el.classList.remove("hidden");
  library.load();
}

addEventListener("popstate", () => {
  if (flags.ignorePop) {
    flags.ignorePop = false;
    return;
  }
  if (flags.presenting) return; // only the presentation itself reacts to Back while presenting
  if (viewer.isOpen()) closeViewer();
});

async function addFiles(files) {
  const pdfs = files.filter((f) => /\.pdf$/i.test(f.name) || f.type === "application/pdf");
  if (!pdfs.length) return toast("Chỉ mở được file PDF");
  let first = null;
  for (const f of pdfs) {
    const id = newId();
    await docs.putBlob(id, f);
    await docs.put({ id, name: f.name, size: f.size, lastOpened: Date.now(), favorite: false, thumb: null });
    first = first || id;
  }
  if (pdfs.length === 1) await openDoc(first);
  else {
    await library.load();
    toast(`Đã thêm ${pdfs.length} tài liệu`);
  }
}

function askPassword(wrong) {
  return new Promise((resolve) => {
    let done = false;
    const input = h("input", { class: "field", type: "password", placeholder: "Mật khẩu PDF", autocomplete: "off" });
    const finish = (v, close) => {
      if (done) return;
      done = true;
      close();
      resolve(v);
    };
    sheet(
      (close) => {
        input.addEventListener("keydown", (e) => e.key === "Enter" && finish(input.value, close));
        return [
          h("h2", {}, "Tài liệu có mật khẩu"),
          h("p", {}, wrong ? "Mật khẩu chưa đúng. Thử lại." : "Nhập mật khẩu để mở file PDF này."),
          input,
          h("button", { class: "pill", onclick: () => finish(input.value, close) }, "Mở"),
          h("button", { class: "pill ghost", onclick: () => finish(null, close) }, "Hủy"),
        ];
      },
      { onClose: () => { if (!done) { done = true; resolve(null); } } }
    );
    setTimeout(() => input.focus(), 50);
  });
}

async function openDoc(id) {
  try {
    const meta = await docs.get(id);
    const blob = await docs.blob(id);
    if (!meta || !blob) return toast("Không tìm thấy file này nữa");
    let info = await engine.open(blob);
    let wrong = false;
    while (info.needsPassword) {
      const pw = await askPassword(wrong);
      if (pw == null) return;
      info = await engine.password(pw);
      wrong = true;
    }
    meta.lastOpened = Date.now();
    if (!meta.thumb) {
      try {
        meta.thumb = new Blob([await engine.thumb(0, 220)], { type: "image/jpeg" });
      } catch (e) {}
    }
    await docs.put(meta);
    library.el.classList.add("hidden");
    history.pushState({ view: "viewer" }, "");
    viewer.show(meta, info);
  } catch (e) {
    console.error(e);
    toast("Không mở được file: " + (e.message || e));
  }
}

// drag & drop
let dragDepth = 0;
let dropEl = null;
addEventListener("dragenter", (e) => {
  if (!e.dataTransfer || !e.dataTransfer.types.includes("Files")) return;
  dragDepth++;
  if (!dropEl) document.body.append((dropEl = h("div", { class: "drop" }, "Thả file PDF để mở")));
});
addEventListener("dragleave", () => {
  if (--dragDepth <= 0) {
    dragDepth = 0;
    dropEl?.remove();
    dropEl = null;
  }
});
addEventListener("dragover", (e) => e.preventDefault());
addEventListener("drop", (e) => {
  e.preventDefault();
  dragDepth = 0;
  dropEl?.remove();
  dropEl = null;
  if (e.dataTransfer && e.dataTransfer.files.length) addFiles([...e.dataTransfer.files]);
});

// installed PWA: "Open with H2X Reader" on Windows
if ("launchQueue" in window) {
  window.launchQueue.setConsumer(async (p) => {
    const files = [];
    for (const handle of p.files || []) files.push(await handle.getFile());
    if (files.length) addFiles(files);
  });
}

// Android app shell (no-op in a browser)
// the GHM sign-in page sends back ?ghmCode=...&ghmState=...
const accessReady = initAccess();
const finishGhm = (query) => accessReady.then(() => finishGhmReturn(query));
initAndroid(addFiles, finishGhm);
if (new URLSearchParams(location.search).has("ghmCode")) {
  const query = location.search;
  history.replaceState(history.state, "", location.pathname);
  finishGhm(query);
}

library.load();

// offline support
if ("serviceWorker" in navigator && import.meta.env.PROD) {
  const hadController = !!navigator.serviceWorker.controller;
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (!hadController || document.getElementById("updbar")) return;
    document.body.append(
      h("button", { id: "updbar", class: "updbar", onclick: () => location.reload() }, "Có bản mới — bấm để cập nhật")
    );
  });
  addEventListener("load", () => navigator.serviceWorker.register("./sw.js").catch(() => {}));
}
