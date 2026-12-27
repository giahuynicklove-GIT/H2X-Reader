// Android shell (android-web/): a thin native app that hosts this page in a WebView.
// It exposes `window.H2XAndroid`. Everything here is a no-op in a normal browser.
//  - PDFs opened from Zalo / Files / other apps are handed to addFiles()
//  - "download" links (blob:) and Share are routed to native code, because WebView cannot do them itself
//  - the page theme is reported so the status bar matches
import { toast } from "./ui.js";

const A = window.H2XAndroid;

export function initAndroid(addFiles, onGhmReturn) {
  if (!A) return;

  // 1) files opened from other apps (Zalo "Open with...")
  async function takePending() {
    let list = [];
    try {
      list = JSON.parse(A.takePending() || "[]");
    } catch (e) {}
    const files = [];
    for (const it of list) {
      try {
        const res = await fetch("/__android_file/" + encodeURIComponent(it.id), { cache: "no-store" });
        if (!res.ok) throw new Error("HTTP " + res.status);
        files.push(new File([await res.blob()], it.name, { type: "application/pdf" }));
      } catch (e) {
        toast("Không đọc được file từ ứng dụng kia: " + (e.message || e));
      }
    }
    if (files.length) addFiles(files);
  }
  window.h2xAndroidFile = takePending; // native calls this when the app is already open
  takePending();

  // the browser handed the person back after signing in on the GHM page
  if (A.takeAuth) {
    const takeAuth = () => {
      const query = A.takeAuth();
      if (query) onGhmReturn("?" + query);
    };
    window.h2xAndroidAuth = takeAuth;
    takeAuth();
  }

  // 2) saving / sharing: send the bytes to native code in chunks
  async function sendBlob(blob, name, mode) {
    const ok = A.saveBegin(name, blob.type || "application/octet-stream", mode);
    if (!ok) throw new Error("Không tạo được file");
    const CH = 768 * 1024;
    try {
      for (let o = 0; o < blob.size; o += CH) {
        const b64 = await new Promise((resolve, reject) => {
          const fr = new FileReader();
          fr.onload = () => resolve(String(fr.result).split(",")[1] || "");
          fr.onerror = () => reject(fr.error);
          fr.readAsDataURL(blob.slice(o, o + CH));
        });
        if (!A.saveChunk(b64)) throw new Error("Ghi file bị lỗi");
      }
      A.saveEnd(true);
    } catch (e) {
      A.saveEnd(false);
      throw e;
    }
  }

  const origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.download && this.href.startsWith("blob:")) {
      const name = this.download;
      fetch(this.href)
        .then((r) => r.blob())
        .then((b) => sendBlob(b, name, "save"))
        .catch((e) => toast("Không lưu được: " + (e.message || e)));
      return;
    }
    return origClick.call(this);
  };

  try {
    Object.defineProperty(navigator, "canShare", { configurable: true, value: (d) => !!(d && d.files && d.files.length) });
    Object.defineProperty(navigator, "share", {
      configurable: true,
      value: async (d) => {
        const f = d && d.files && d.files[0];
        if (f) await sendBlob(f, f.name, "share");
      },
    });
  } catch (e) {}

  // 3) status bar follows the page theme
  const reportTheme = () => A.setTheme(document.documentElement.dataset.theme === "light" ? "light" : "dark");
  new MutationObserver(reportTheme).observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });
  reportTheme();
}
