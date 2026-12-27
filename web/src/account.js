// Account / login bottom sheets.
import { tr, getLang } from "./i18n.js";
import { h, icon, sheet, toast, fmtDate, fmtTime, fillAvatar } from "./ui.js";
import * as access from "./access.js";

/** Called when the GHM sign-in page hands the person back to the app. */
export async function finishGhmReturn(query) {
  const q = new URLSearchParams(query);
  const r = await access.completeGhmLogin(q.get("ghmCode"), q.get("ghmState"));
  toast(r.ok ? "Đã mở khóa bản nâng cao" : r.message);
  return r;
}

export function isAdvanced() {
  return access.hasValidPass();
}

/** Account sheet: login form when signed out, pass details when signed in. */
export function showAccount(onDone) {
  const p = access.currentPass();
  if (p && access.hasValidPass()) return showSignedIn(p, onDone);
  return showLogin({ onDone, expired: !!p });
}

/** Gate for Advanced-only actions. Returns true when allowed; otherwise shows the explanation sheet. */
export function requireAdvanced(featureName, onDone) {
  if (isAdvanced()) return true;
  sheet((close) => [
    h("h2", {}, "Bản nâng cao"),
    h("p", {}, `“${featureName}” là chức năng trong bản nâng cao. Đăng nhập tài khoản GHM đã được cấp quyền để dùng.`),
    h("button", { class: "pill", onclick: () => { close(); showLogin({ onDone }); } }, "Đăng nhập"),
    h("button", { class: "pill ghost", onclick: close }, "Để sau"),
  ]);
  return false;
}

// Same Google OAuth client that GHM Platform itself uses for "Continue with Google".
// pages of the GHM account portal (they open in the browser, outside the app)
const GHM_REGISTER = "https://account.ghmplatform.com/register";
const GHM_FORGOT = "https://account.ghmplatform.com/forgot-password";
const GHM_LOGIN = "https://account.ghmplatform.com/login";
const ext = (href, text, cls) => h("a", { href, target: "_blank", rel: "noopener", class: cls || "lnk" }, text);

const GOOGLE_CLIENT_ID = "1079247279851-cen0qk9kapr409u4kbif02q0ntpmbdi8.apps.googleusercontent.com";
let gisPromise = null;
function loadGis() {
  if (window.google && window.google.accounts && window.google.accounts.id) return Promise.resolve();
  if (!gisPromise) {
    gisPromise = new Promise((resolve, reject) => {
      const sc = document.createElement("script");
      sc.src = "https://accounts.google.com/gsi/client";
      sc.async = true;
      sc.onload = () => resolve();
      sc.onerror = () => {
        gisPromise = null;
        reject(new Error("gis"));
      };
      document.head.append(sc);
    });
  }
  return gisPromise;
}

function showLogin({ onDone, expired } = {}) {
  let busy = false;
  const email = h("input", { class: "field", type: "email", placeholder: "Email GHM", autocomplete: "username", value: access.lastEmail(), inputmode: "email", autocapitalize: "off" });
  const pass = h("input", { class: "field", type: "password", placeholder: "Mật khẩu", autocomplete: "current-password" });
  const err = h("div", { class: "err" });
  const btn = h("button", { class: "pill" }, "Đăng nhập");

  return sheet((close) => {
    const go = async () => {
      if (busy) return;
      busy = true;
      btn.disabled = true;
      btn.textContent = tr("Đang đăng nhập…");
      err.textContent = "";
      const r = await access.login(email.value, pass.value);
      busy = false;
      btn.disabled = false;
      btn.textContent = tr("Đăng nhập");
      if (!r.ok) {
        err.textContent = tr(r.message);
        return;
      }
      close();
      toast("Đã mở khóa bản nâng cao");
      onDone?.();
    };
    const finish = async (r) => {
      if (!r.ok) {
        err.textContent = tr(r.message);
        return;
      }
      close();
      toast("Đã mở khóa bản nâng cao");
      onDone?.();
    };
    // the Android app shell cannot complete Google's pop-up sign-in, so there only email + password is offered
    const inApp = !!window.H2XAndroid;
    // an APK built before this change cannot receive the answer from the browser
    const canReturn = !inApp || !!window.H2XAndroid.takeAuth;
    const ghmBtn = h("button", { class: "pill ghost", onclick: async () => { await access.startGhmLogin(inApp); close(); } }, "Đăng nhập bằng trang GHM");
    const gbox = h("div", { class: "gbox" });
    (inApp ? Promise.reject(new Error("in-app")) : loadGis())
      .then(() => {
        google.accounts.id.initialize({
          client_id: GOOGLE_CLIENT_ID,
          callback: async (resp) => {
            if (busy) return;
            busy = true;
            err.textContent = "";
            gbox.classList.add("busy");
            const r = await access.loginWithGoogle(resp && resp.credential);
            busy = false;
            gbox.classList.remove("busy");
            finish(r);
          },
        });
        google.accounts.id.renderButton(gbox, {
          theme: "filled_black",
          size: "large",
          shape: "pill",
          text: "continue_with",
          width: Math.min(360, Math.max(240, (innerWidth || 360) - 48)),
          locale: getLang(),
        });
      })
      .catch(() => gbox.remove());
    btn.addEventListener("click", go);
    pass.addEventListener("keydown", (e) => e.key === "Enter" && go());
    email.addEventListener("keydown", (e) => e.key === "Enter" && pass.focus());
    return [
      h("h2", {}, "Tài khoản GHM"),
      h("p", {}, expired ? "Phiên của bạn đã hết hạn. Đăng nhập lại để dùng bản nâng cao." : "Đọc PDF không cần đăng nhập. Đăng nhập để dùng Chú thích và Chỉnh sửa (bản nâng cao)."),
      email,
      pass,
      err,
      btn,
      h("div", { class: "loginlinks" }, [ext(GHM_FORGOT, "Quên mật khẩu?"), ext(GHM_REGISTER, "Đăng ký GHM")]),
      canReturn && ghmBtn,
      !canReturn
        ? h("div", { class: "gapp" }, [
            h("p", { class: "hint" }, "Tài khoản tạo bằng Google? Bấm “Quên mật khẩu?” để đặt mật khẩu, hoặc đăng nhập Google ở trang GHM, rồi tự quay lại app và nhập email, mật khẩu."),
            ext(GHM_LOGIN, "Mở trang GHM", "pill ghost"),
          ])
        : inApp
          ? h("p", { class: "hint" }, "Tài khoản tạo bằng Google? Dùng nút trên, đăng nhập xong app tự nhận.")
          : h("div", { class: "or" }, "hoặc"),
      gbox,
      h("button", { class: "pill ghost", onclick: close }, "Đóng"),
    ];
  });
}

function showSignedIn(p, onDone) {
  const left = Math.max(0, Math.ceil((p.expires - Date.now()) / 86400000));
  const msg = h("div", { class: "err" });
  const refreshBtn = h("button", { class: "pill" }, h("span", { html: icon.refresh }), "Làm mới quyền");
  return sheet((close) => {
    refreshBtn.addEventListener("click", async () => {
      refreshBtn.disabled = true;
      msg.textContent = "";
      const r = await access.refreshNow();
      refreshBtn.disabled = false;
      if (r.ok) {
        close();
        toast("Đã gia hạn thêm 30 ngày");
        onDone?.();
      } else {
        msg.textContent = tr(r.message);
        if (r.denied) onDone?.();
      }
    });
    return [
      h("div", { class: "acct" }, [
        (() => { const b = h("div", { class: "big" }); fillAvatar(b, p); return b; })(),
        h("div", {}, [h("div", { class: "nm" }, p.name || p.email.split("@")[0]), h("div", { class: "em" }, p.email), h("div", { class: "tag" }, [h("i"), "Bản nâng cao"])]),
      ]),
      h("div", { class: "tiles" }, [
        h("div", { class: "tile" }, [h("div", { class: "k" }, "Dùng được tới"), h("div", { class: "v" }, fmtDate(p.expires)), h("div", { class: "s" }, `Còn ${left} ngày`)]),
        h("div", { class: "tile" }, [h("div", { class: "k" }, "Kiểm tra lần cuối"), h("div", { class: "v" }, new Date(p.lastCheck).toDateString() === new Date().toDateString() ? "Hôm nay " + fmtTime(p.lastCheck) : fmtDate(p.lastCheck)), h("div", { class: "s m" }, "Tự gia hạn khi có mạng")]),
      ]),
      msg,
      refreshBtn,
      h("button", { class: "pill ghost danger", onclick: async () => { await access.logout(); close(); toast("Đã đăng xuất"); onDone?.(); } }, "Đăng xuất"),
    ];
  });
}
