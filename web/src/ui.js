// Small UI helpers: element builder, icons, toast, bottom sheets.
import { tr } from "./i18n.js";
export function h(tag, attrs, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === "class") e.className = v;
    else if (k === "html") e.innerHTML = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? "" : k === "placeholder" || k === "aria-label" || k === "title" ? tr(v) : v);
  }
  for (const kid of kids.flat()) {
    if (kid == null || kid === false) continue;
    e.append(kid.nodeType ? kid : document.createTextNode(tr(String(kid))));
  }
  return e;
}

const S = (d, extra = "") =>
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" ${extra}>${d}</svg>`;

export const icon = {
  back: S('<path d="M15 5l-7 7 7 7"/>'),
  search: S('<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>'),
  plus: S('<path d="M12 5v14M5 12h14"/>'),
  minus: S('<path d="M5 12h14"/>'),
  more: S('<circle cx="12" cy="5.5" r="1.6" fill="currentColor"/><circle cx="12" cy="12" r="1.6" fill="currentColor"/><circle cx="12" cy="18.5" r="1.6" fill="currentColor"/>'),
  star: S('<path d="M12 3.5l2.7 5.6 6.1.8-4.5 4.2 1.1 6.1L12 17.3 6.6 20.2l1.1-6.1L3.2 9.9l6.1-.8z"/>'),
  starOn: S('<path d="M12 3.5l2.7 5.6 6.1.8-4.5 4.2 1.1 6.1L12 17.3 6.6 20.2l1.1-6.1L3.2 9.9l6.1-.8z" fill="currentColor"/>'),
  list: S('<path d="M5 6h14M5 12h14M5 18h14"/>'),
  grid: S('<rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/>'),
  sort: S('<path d="M4 7h16M7 12h10M10 17h4"/>'),
  user: S('<circle cx="12" cy="8.5" r="3.6"/><path d="M5 20c.8-3.6 3.6-5.4 7-5.4s6.2 1.8 7 5.4"/>'),
  pen: S('<path d="M4 20l4-1 11-11a2.1 2.1 0 0 0-3-3L5 16l-1 4z"/><path d="M14 7l3 3"/>'),
  pages: S('<rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/>'),
  present: S('<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M12 16v4M8 20h8"/>'),
  save: S('<path d="M12 4v11M7 11l5 5 5-5"/><path d="M5 20h14"/>'),
  up: S('<path d="M6 15l6-6 6 6"/>'),
  down: S('<path d="M6 9l6 6 6-6"/>'),
  close: S('<path d="M6 6l12 12M18 6L6 18"/>'),
  refresh: S('<path d="M20 11a8 8 0 1 0-2.3 5.7"/><path d="M20 4v7h-7"/>'),
  lock: S('<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>', 'width="11" height="11" stroke-width="2.6"'),
  undo: S('<path d="M9 14L4 9l5-5"/><path d="M4 9h9a6 6 0 0 1 0 12h-3"/>'),
  redo: S('<path d="M15 14l5-5-5-5"/><path d="M20 9h-9a6 6 0 0 0 0 12h3"/>'),
  bookmark: S('<path d="M7 4h10a1 1 0 0 1 1 1v15l-6-4-6 4V5a1 1 0 0 1 1-1z"/>'),
  bookmarkOn: S('<path d="M7 4h10a1 1 0 0 1 1 1v15l-6-4-6 4V5a1 1 0 0 1 1-1z" fill="currentColor"/>'),
  toc: S('<path d="M9 6h11M9 12h11M9 18h11"/><circle cx="4.5" cy="6" r="1" fill="currentColor"/><circle cx="4.5" cy="12" r="1" fill="currentColor"/><circle cx="4.5" cy="18" r="1" fill="currentColor"/>'),
  marker: S('<path d="M5 20h6"/><path d="M14 4l6 6-8 8-3-1-1-3z"/>'),
  underline: S('<path d="M7 4v7a5 5 0 0 0 10 0V4"/><path d="M5 20h14"/>'),
  strike: S('<path d="M5 12h14"/><path d="M16.5 7.5C16 5.8 14.4 5 12 5S8 6 8 8s1.8 2.6 4 3.2M7.5 16.5C8 18.2 9.6 19 12 19s4-1 4-3-1.8-2.6-4-3.2"/>'),
  note: S('<rect x="4" y="5" width="16" height="12" rx="2"/><path d="M9 21l3-4 3 4"/><path d="M8 9h8M8 13h5"/>'),
  image: S('<rect x="4" y="5" width="16" height="14" rx="2"/><circle cx="9" cy="10" r="1.6"/><path d="M5 17l5-4 3 2.5 3-3L19 16"/>'),
  rotateL: S('<path d="M4 9a8 8 0 1 1-1 5"/><path d="M4 4v5h5"/>'),
  rotateR: S('<path d="M20 9a8 8 0 1 0 1 5"/><path d="M20 4v5h-5"/>'),
  draw: S('<path d="M4 20l1-4L17 4a2.1 2.1 0 0 1 3 3L8 19z"/><path d="M14 7l3 3"/>'),
  find: S('<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>'),
  clock: S('<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>'),
  folder: S('<path d="M3.5 7.5A1.5 1.5 0 0 1 5 6h4l2 2h8a1.5 1.5 0 0 1 1.5 1.5v8A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z"/>'),
  settings: S('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 0 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 0 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 0 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 0 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>'),
  first: S('<path d="M18 6l-6 6 6 6M10 6l-6 6 6 6"/>'),
  last: S('<path d="M6 6l6 6-6 6M14 6l6 6-6 6"/>'),
  next: S('<path d="M9 5l7 7-7 7"/>'),
  fitw: S('<path d="M4 12h16M7 8l-4 4 4 4M17 8l4 4-4 4"/>'),
  fitp: S('<rect x="7" y="3.5" width="10" height="17" rx="1.5"/>'),
  trash: S('<path d="M5 7h14M10 7V5h4v2M7 7l1 13h8l1-13"/>'),
};

let toastEl = null;
let toastTimer = 0;
export const flags = { presenting: false, ignorePop: false };

export function toast(msg, ms = 2400) {
  if (flags.presenting) return; // presentation mode never shows notifications
  toastEl?.remove();
  toastEl = h("div", { class: "toast" }, msg);
  document.body.append(toastEl);
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toastEl?.remove(), ms);
}

/** Opens a bottom sheet. build(close) returns the sheet's children. Returns close(). */
export function sheet(build, opts = {}) {
  const scrim = h("div", { class: "scrim" });
  const box = h("div", { class: "sheet" }, h("div", { class: "grab" }));
  let closed = false;
  const close = () => {
    if (closed) return;
    closed = true;
    scrim.remove();
    opts.onClose?.();
  };
  scrim.addEventListener("pointerdown", (e) => {
    if (e.target === scrim) close();
  });
  box.append(...[].concat(build(close)));
  scrim.append(box);
  document.body.append(scrim);
  return close;
}

export function fmtSize(n) {
  if (!n) return "";
  if (n < 1024 * 1024) return Math.max(1, Math.round(n / 1024)) + " KB";
  return (n / 1024 / 1024).toFixed(n < 10 * 1024 * 1024 ? 1 : 0) + " MB";
}

export function fmtTime(ts) {
  const d = new Date(ts);
  const p = (x) => String(x).padStart(2, "0");
  return p(d.getHours()) + ":" + p(d.getMinutes());
}

export function fmtDate(ts) {
  const d = new Date(ts);
  const p = (x) => String(x).padStart(2, "0");
  return p(d.getDate()) + "/" + p(d.getMonth() + 1) + "/" + d.getFullYear();
}

export function dayLabel(ts) {
  const d = new Date(ts);
  const t = new Date();
  const day = (x) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const diff = Math.round((day(t) - day(d)) / 86400000);
  if (diff <= 0) return "Hôm nay";
  if (diff === 1) return "Hôm qua";
  if (diff < 7) return "Tuần này";
  return "Trước đó";
}

/** Puts the account photo (if any) into el, falling back to initials / fallbackText. */
export function fillAvatar(el, pass, fallbackText) {
  const text = pass ? initials(pass) : fallbackText || "H2X";
  el.textContent = text;
  if (pass && pass.avatar) {
    const img = document.createElement("img");
    img.alt = "";
    img.referrerPolicy = "no-referrer";
    img.className = "ph";
    img.addEventListener("load", () => el.replaceChildren(img));
    img.addEventListener("error", () => {});
    img.src = pass.avatar;
  }
}

export function initials(pass) {
  const src = (pass && (pass.name || pass.email)) || "";
  const parts = src.replace(/@.*/, "").split(/[\s._-]+/).filter(Boolean);
  if (!parts.length) return "H2X";
  const a = parts[0][0] || "";
  const b = parts.length > 1 ? parts[parts.length - 1][0] : parts[0][1] || "";
  return (a + b).toUpperCase();
}
