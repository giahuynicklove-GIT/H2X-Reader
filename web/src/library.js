// Library screen: recent documents, favourites, search, list/grid, open / drop PDF.
import { tr } from "./i18n.js";
import { showSettings } from "./settings.js";
import { h, icon, toast, sheet, fmtSize, fmtTime, dayLabel, initials } from "./ui.js";
import { docs } from "./store.js";
import * as access from "./access.js";
import { showAccount } from "./account.js";

export function createLibrary({ onOpen, onFiles }) {
  const state = {
    filter: "all",
    query: "",
    sort: localStorage.getItem("h2x_sort") || "recent",
    mode: localStorage.getItem("h2x_mode") || "list",
    items: [],
    searching: false,
  };
  const urls = [];

  const root = h("div", { class: "view" });
  const fileInput = h("input", { type: "file", accept: "application/pdf,.pdf", multiple: true, class: "hidden" });
  fileInput.addEventListener("change", () => {
    if (fileInput.files.length) onFiles([...fileInput.files]);
    fileInput.value = "";
  });

  const title = h("div", { class: "t" }, "H2X Reader");
  const count = h("div", { class: "c" });
  const avatar = h("button", { class: "circle avatar", onclick: () => showAccount(refreshAvatar), "aria-label": "Tài khoản" });
  const settingsBtn = h("button", { class: "circle", "aria-label": "Cài đặt", html: icon.settings, onclick: () => openSettings() });
  const searchInput = h("input", { placeholder: "Tìm tài liệu…", type: "search" });
  const searchRow = h("div", { class: "searchrow hidden" }, searchInput);
  const searchBtn = h("button", { class: "circle", "aria-label": "Tìm", html: icon.search, onclick: () => {
    state.searching = !state.searching;
    searchRow.classList.toggle("hidden", !state.searching);
    if (state.searching) searchInput.focus();
    else { searchInput.value = ""; state.query = ""; render(); }
  } });
  searchInput.addEventListener("input", () => { state.query = searchInput.value.trim().toLowerCase(); render(); });

  const chips = {};
  const chipRow = h("div", { class: "chips" });
  for (const [key, label] of [["all", "Tất cả"], ["recent", "Gần đây"], ["favorites", "Yêu thích"]]) {
    chips[key] = h("button", { class: "chip", onclick: () => { state.filter = key; render(); } }, label);
    chipRow.append(chips[key]);
  }
  chipRow.append(h("div", { class: "grow" }));
  const sortBtn = h("button", { class: "circle", html: icon.sort, "aria-label": "Sắp xếp", onclick: () => showSort() });
  const modeBtn = h("button", { class: "circle", "aria-label": "Dạng hiển thị", onclick: () => {
    state.mode = state.mode === "list" ? "grid" : "list";
    localStorage.setItem("h2x_mode", state.mode);
    render();
  } });
  chipRow.append(sortBtn, modeBtn);

  const body = h("div", { class: "lib-scroll" });
  // bottom navigation (same four entries as the Android app)
  const navDefs = [
    ["all", icon.folder, "Thư viện"],
    ["recent", icon.clock, "Gần đây"],
    ["favorites", icon.star, "Yêu thích"],
    ["account", icon.user, "Tài khoản"],
  ];
  const navBtns = {};
  const nav = h("nav", { class: "bnav" }, h("div", { class: "bnav-in" }, navDefs.map(([key, ic, label]) => {
    const b = h("button", { class: "nb", onclick: () => (key === "account" ? showAccount(refreshAvatar) : ((state.filter = key), render())) }, [h("span", { class: "nbi", html: ic }), h("span", { class: "nbl" }, label)]);
    navBtns[key] = b;
    return b;
  })));
  const fab = h("button", { class: "fab", onclick: () => fileInput.click() }, [h("span", { html: icon.plus }), "Mở PDF"]);

  const logo = h("button", { class: "logo", style: "padding:2px", "aria-label": "Menu", onclick: () => showMenu() }, h("img", { src: "./logo.png", alt: "H2X" }));
  root.append(
    h("div", { class: "lib-head" }, [logo, h("div", { class: "titles" }, [title, count]), searchBtn, settingsBtn, avatar]),
    searchRow,
    chipRow,
    body,
    fab,
    nav,
    fileInput
  );

  function refreshAvatar() {
    const p = access.currentPass();
    const on = p && access.hasValidPass();
    avatar.textContent = on ? initials(p) : "H2X";
    avatar.classList.toggle("off", !on);
  }
  access.onAccessChange(refreshAvatar);
  refreshAvatar();

  function openSettings() {
    showSettings({
      onViewChange: (m) => { state.mode = m; render(); },
      onAccount: () => showAccount(refreshAvatar),
      onClearRecent: async () => { await docs.clear(); await load(); toast("Đã xóa danh sách gần đây"); },
    });
  }

  function showMenu() {
    sheet((close) => [
      h("h2", {}, "H2X Reader"),
      h("div", { class: "menu" }, [
        h("button", { onclick: () => { close(); fileInput.click(); } }, [h("span", { html: icon.plus }), "Mở PDF"]),
        h("button", { onclick: () => { close(); openSettings(); } }, [h("span", { html: icon.settings }), "Cài đặt"]),
        h("button", { onclick: () => { close(); showAccount(refreshAvatar); } }, [h("span", { html: icon.user }), "Tài khoản GHM"]),
      ]),
    ]);
  }

  function showSort() {
    sheet((close) => [
      h("h2", {}, "Sắp xếp"),
      h("div", { class: "menu" }, [
        ["recent", "Mới mở gần nhất"],
        ["name", "Tên A → Z"],
        ["size", "Dung lượng lớn → nhỏ"],
      ].map(([k, label]) => h("button", { onclick: () => { state.sort = k; localStorage.setItem("h2x_sort", k); close(); render(); } }, (state.sort === k ? "● " : "○ ") + label))),
    ]);
  }

  async function load() {
    state.items = await docs.list();
    render();
  }

  function visible() {
    let a = state.items.slice();
    if (state.filter === "favorites") a = a.filter((d) => d.favorite);
    if (state.query) a = a.filter((d) => d.name.toLowerCase().includes(state.query));
    if (state.sort === "name") a.sort((x, y) => x.name.localeCompare(y.name, "vi"));
    else if (state.sort === "size") a.sort((x, y) => (y.size || 0) - (x.size || 0));
    else a.sort((x, y) => y.lastOpened - x.lastOpened);
    if (state.filter === "recent") a = a.slice(0, 20);
    return a;
  }

  function thumbEl(d) {
    const t = h("div", { class: "thumb" });
    if (d.thumb) {
      const url = URL.createObjectURL(d.thumb);
      urls.push(url);
      t.append(h("img", { src: url, alt: "" }));
    } else t.textContent = "PDF";
    return t;
  }

  function card(d) {
    const star = h("button", { class: "star" + (d.favorite ? " on" : ""), html: d.favorite ? icon.starOn : icon.star, "aria-label": "Yêu thích", onclick: async (e) => {
      e.stopPropagation();
      d.favorite = !d.favorite;
      await docs.put(d);
      render();
    } });
    const sub = h("div", { class: "sub" }, [h("span", { class: "badge" }, "PDF"), [fmtSize(d.size), fmtTime(d.lastOpened)].filter(Boolean).join("  ·  ")]);
    const el = h("div", { class: "card", onclick: () => onOpen(d.id) }, [thumbEl(d), h("div", { class: "meta" }, [h("div", { class: "name" }, d.name.replace(/\.pdf$/i, "")), sub]), star]);
    el.addEventListener("contextmenu", (e) => {
      e.preventDefault();
      sheet((close) => [h("h2", {}, "Tài liệu"), h("p", {}, d.name), h("button", { class: "pill ghost danger", onclick: async () => { await docs.remove(d.id); close(); load(); } }, "Xóa khỏi thư viện")]);
    });
    return el;
  }

  function render() {
    for (const u of urls.splice(0)) URL.revokeObjectURL(u);
    for (const [k, c] of Object.entries(chips)) c.classList.toggle("on", state.filter === k);
    for (const [k, b] of Object.entries(navBtns)) b.classList.toggle("on", state.filter === k);
    modeBtn.innerHTML = state.mode === "list" ? icon.grid : icon.list;
    const items = visible();
    count.textContent = tr(items.length + " tài liệu");
    body.replaceChildren();
    if (!items.length) {
      body.append(h("div", { class: "empty" }, [h("b", {}, state.items.length ? "Không có tài liệu phù hợp" : "Chưa có tài liệu nào"), state.items.length ? "Thử bộ lọc khác." : "Bấm “Mở PDF” hoặc kéo thả file PDF vào đây."]));
      return;
    }
    if (state.mode === "grid") {
      body.append(h("div", { class: "grid" }, items.map(card)));
      return;
    }
    if (state.sort === "recent") {
      let last = "";
      let list = null;
      for (const d of items) {
        const lab = dayLabel(d.lastOpened);
        if (lab !== last) {
          last = lab;
          body.append(h("div", { class: "sec" }, lab));
          list = h("div", { class: "list" });
          body.append(list);
        }
        list.append(card(d));
      }
    } else body.append(h("div", { class: "list" }, items.map(card)));
  }

  return { el: root, load, openPicker: () => fileInput.click() };
}
