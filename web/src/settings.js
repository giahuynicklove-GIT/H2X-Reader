// Settings sheet: language, library view, presentation transition, account, data.
import { h, icon, sheet, toast } from "./ui.js";
import { LANGS, getLang, setLang } from "./i18n.js";

export function getPref(key, fallback) {
  try {
    return localStorage.getItem("h2x_" + key) || fallback;
  } catch (e) {
    return fallback;
  }
}
export function setPref(key, value) {
  try {
    localStorage.setItem("h2x_" + key, value);
  } catch (e) {}
}

export function applyTheme(k) {
  setPref("theme", k);
  if (k === "light") document.documentElement.dataset.theme = "light";
  else delete document.documentElement.dataset.theme;
  const m = document.querySelector('meta[name="theme-color"]');
  if (m) m.setAttribute("content", k === "light" ? "#eceef2" : "#08090A");
}

function segmented(options, value, onPick) {
  const row = h("div", { class: "seg" });
  const draw = (v) => {
    row.replaceChildren(
      ...options.map(([k, label]) => h("button", { class: "chip" + (k === v ? " on" : ""), onclick: () => { onPick(k); draw(k); } }, label))
    );
  };
  draw(value);
  return row;
}

/** hooks: { onViewChange(mode), onAccount(), onClearRecent() } */
export function showSettings(hooks = {}) {
  sheet((close) => [
    h("h2", {}, "Cài đặt"),

    h("div", { class: "set" }, [
      h("div", { class: "k" }, "Ngôn ngữ"),
      segmented(LANGS.map(([k, label]) => [k, label]), getLang(), (k) => {
        if (k === getLang()) return;
        setLang(k);
        setTimeout(() => location.reload(), 120);
      }),
    ]),

    h("div", { class: "set" }, [
      h("div", { class: "k" }, "Giao diện"),
      segmented([["dark", "Tối"], ["light", "Sáng"]], getPref("theme", "dark"), (k) => applyTheme(k)),
    ]),

    hooks.onViewChange &&
      h("div", { class: "set" }, [
        h("div", { class: "k" }, "Hiển thị thư viện"),
        segmented([["list", "Danh sách"], ["grid", "Lưới"]], getPref("mode", "list"), (k) => {
          setPref("mode", k);
          hooks.onViewChange?.(k);
        }),
      ]),

    h("div", { class: "set" }, [
      h("div", { class: "k" }, "Hiệu ứng chuyển trang khi trình chiếu"),
      segmented([["slide", "Trượt"], ["none", "Không"]], getPref("anim", "slide"), (k) => setPref("anim", k)),
    ]),

    h("div", { class: "menu" }, [
      h("button", { onclick: () => { close(); hooks.onAccount?.(); } }, [h("span", { html: icon.user }), "Tài khoản GHM"]),
      hooks.onClearRecent && h("button", { onclick: async () => { close(); await hooks.onClearRecent?.(); } }, [h("span", { html: icon.trash }), "Xóa danh sách gần đây"]),
    ]),
    h("p", {}, "H2X Reader web · MuPDF engine · v0.2"),
    h("p", { class: "about" }, [
      h("a", { href: "https://github.com/giahuynicklove-GIT/h2x-reader", target: "_blank", rel: "noopener" }, "Mã nguồn (AGPL-3.0)"),
      " · ",
      h("a", { href: "/privacy.html", target: "_blank", rel: "noopener" }, "Chính sách quyền riêng tư"),
    ]),
    h("button", { class: "pill ghost", onclick: close }, "Đóng"),
  ]);
}
