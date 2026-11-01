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

// Desktop (Foxit-style) icon set, drawn to match the H2X icon sheet: outline, 24x24, stroke 2, round.
// Paths with class="ac" take the accent colour.
const C = (n) => `<circle cx="${n[0]}" cy="${n[1]}" r="${n[2]}" fill="currentColor" stroke="none"/>`;
const BUBBLE = "M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-6.5L8 21v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z";
const MAGNIFY = '<circle cx="10.5" cy="10.5" r="6.5"/><path d="M20 20l-4.9-4.9"/>';
const CLIP = "M20.2 11.3l-8 8a5 5 0 0 1-7.1-7.1l8.5-8.5a3.3 3.3 0 0 1 4.7 4.7l-8.5 8.5a1.7 1.7 0 0 1-2.4-2.4L15 7";
const BOOK = "M7 4h10a1 1 0 0 1 1 1v15l-6-4-6 4V5a1 1 0 0 1 1-1z";
export const ic = {
  file: S('<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5"/>'),
  hand: S('<path d="M8 13V6.5a1.5 1.5 0 0 1 3 0V11"/><path d="M11 10.5V4.5a1.5 1.5 0 0 1 3 0V11"/><path d="M14 11V6.5a1.5 1.5 0 0 1 3 0V14"/><path d="M17 9.5a1.5 1.5 0 0 1 3 0V15a6 6 0 0 1-6 6h-1.5c-2.2 0-3.6-1-4.9-2.7L4.3 14a1.5 1.5 0 0 1 2.3-1.9L8 13.5"/>'),
  select: S('<path d="M5.5 3.5l12.5 7.6-5.8 1.5L9.4 18.5z"/><path d="M13 13.5l4.5 5.5"/>'),
  snapshot: S('<path d="M4 8.5a2 2 0 0 1 2-2h2l1.5-2h5l1.5 2h2a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z"/><circle cx="12" cy="12.8" r="3.2"/>'),
  clipboard: S('<rect x="5" y="4.5" width="14" height="16.5" rx="2"/><rect x="9" y="2.5" width="6" height="4" rx="1.2"/><path d="M9 11h6M9 14.5h6M9 18h3.5"/>'),
  zoom: S(MAGNIFY + '<path d="M10.5 7.5v6M7.5 10.5h6"/>'),
  zoom_plus: S(MAGNIFY + '<path d="M10.5 7.5v6M7.5 10.5h6"/>'),
  zoom_minus: S(MAGNIFY + '<path d="M7.5 10.5h6"/>'),
  find: S(MAGNIFY),
  pagefit: S('<path d="M4 8.5V6a2 2 0 0 1 2-2h2.5M15.5 4H18a2 2 0 0 1 2 2v2.5M20 15.5V18a2 2 0 0 1-2 2h-2.5M8.5 20H6a2 2 0 0 1-2-2v-2.5"/><rect x="9" y="8" width="6" height="8" rx="1"/>'),
  reflow: S('<rect x="5" y="3.5" width="14" height="17" rx="2"/><path d="M8.5 8h7M8.5 12h7M8.5 16h4"/>'),
  rotateview: S('<path d="M20 10.5A8 8 0 0 0 6 6.5L4.5 8.5"/><path d="M4.5 4v4.5H9"/><path d="M4 13.5A8 8 0 0 0 18 17.5l1.5-2"/><path d="M19.5 20v-4.5H15"/>'),
  typewriter: S('<path d="M3 6h9M7.5 6v12M5.5 18h4"/><path d="M15 6h6M18 6v12M15.5 18h5"/>'),
  highlight: S('<path d="M14.5 4l5.5 5.5L11 18.5H6.5L5 17l.5-4.5z"/><path d="M12 6.5l5.5 5.5"/><path class="ac" d="M4 21.5h9"/>'),
  underline: S('<path d="M7 4v7a5 5 0 0 0 10 0V4"/><path class="ac" d="M5 20.5h14"/>'),
  strikeout: S('<path d="M16.5 7.5C16 5.8 14.4 5 12 5S8 6 8 8s1.8 2.6 4 3.2M7.5 16.5C8 18.2 9.6 19 12 19s4-1 4-3-1.8-2.6-4-3.2"/><path class="ac" d="M4 12h16"/>'),
  squiggly: S('<path class="ac" d="M3 15c1.5-3.4 3-3.4 4.5 0s3 3.4 4.5 0 3-3.4 4.5 0 3 3.4 4.5 0"/><path d="M7 4v5M17 4v5M7 6.5h10"/>'),
  note: S('<path d="' + BUBBLE + '"/><path d="M7.5 9h9M7.5 12.5h5.5"/>'),
  pen: S('<path d="M4 20l1-4L16.5 4.5a2.1 2.1 0 0 1 3 3L8 19z"/><path d="M14 7l3 3"/>'),
  callout: S('<path d="M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z"/>'),
  textbox: S('<rect x="4" y="4" width="16" height="16" rx="2" stroke-dasharray="3.2 3.2"/><path d="M9 9h6M12 9v7"/>'),
  shapes: S('<circle cx="9.5" cy="9.5" r="5.5"/><rect x="11.5" y="11.5" width="8.5" height="8.5" rx="2"/>'),
  stamp: S('<path d="M10 10.5a3.2 3.2 0 1 1 4 0l.8 3.5H9.2z"/><rect x="5" y="14" width="14" height="4" rx="1.5"/><path d="M5 21h14"/>'),
  measure: S('<rect x="2.5" y="8" width="19" height="8" rx="2"/><path d="M6.5 8v3M10 8v4M13.5 8v3M17 8v4"/>'),
  link: S('<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1"/><path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>'),
  bookmark: S('<path d="' + BOOK + '"/>'),
  bookmarkOn: S('<path d="' + BOOK + '" fill="currentColor"/>'),
  attachment: S('<path d="' + CLIP + '"/>'),
  imageannot: S('<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><circle cx="9" cy="10" r="1.6"/><path d="M4.5 17l5-4.5 3.5 3 3-2.5 4 3.5"/>'),
  audiovideo: S('<rect x="3" y="6.5" width="12.5" height="11" rx="2.5"/><path d="M15.5 10.5l5.5-3v9l-5.5-3z"/>'),
  fillsign: S('<path d="M14.5 4l5 5L10 18.5H5v-5z"/><path d="M3 21.5h4c1.4 0 2-1.4 3.4-1.4s1.8 1.4 3.4 1.4H21"/>'),
  undo: S('<path d="M9 14L4 9l5-5"/><path d="M4 9h9a6 6 0 0 1 0 12h-3"/>'),
  redo: S('<path d="M15 14l5-5-5-5"/><path d="M20 9h-9a6 6 0 0 0 0 12h3"/>'),
  save: S('<path d="M5 4h11l4 4v11a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z"/><path d="M8 4v5h7V4M8 20v-6h8v6"/>'),
  print: S('<path d="M7 9V4h10v5"/><rect x="3.5" y="9" width="17" height="8" rx="2"/><path d="M7 14h10v6H7z"/>'),
  present: S('<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M12 16v4M8 20h8"/><path d="M10.5 7.5l4 2.5-4 2.5z"/>'),
  tellme: S('<path d="M9 18h6M10 21h4"/><path d="M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z"/>'),
  settings: icon.settings,
  account: S('<circle cx="12" cy="8.5" r="3.6"/><path d="M5 20c.8-3.6 3.6-5.4 7-5.4s6.2 1.8 7 5.4"/>'),
  close: S('<path d="M6 6l12 12M18 6L6 18"/>'),
  folder: S('<path d="M3.5 7.5A1.5 1.5 0 0 1 5 6h4l2 2h8a1.5 1.5 0 0 1 1.5 1.5v8A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z"/>'),
  share: S('<path d="M12 15V3.5M8 7l4-4 4 4"/><path d="M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7"/>'),
  moon: S('<path d="M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"/>'),
  info: S('<circle cx="12" cy="12" r="9"/><path d="M12 11v5.5"/>' + C([12, 7.7, 1.2])),
  keyboard: S('<rect x="2.5" y="6" width="19" height="12" rx="2.5"/><path d="M6.5 10h.01M10 10h.01M14 10h.01M17.5 10h.01M7 14h10"/>'),
  form: S('<rect x="4" y="4" width="16" height="16" rx="3"/><path d="M8 12.2l2.8 2.8L16 9.5"/>'),
  textfield: S('<rect x="3" y="7" width="18" height="10" rx="2"/><path d="M7 10.5v3"/>'),
  crop: S('<path d="M7 3v14a2 2 0 0 0 2 2h12M3 7h14a2 2 0 0 1 2 2v12"/>'),
  ocr: S('<path d="M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16"/><path d="M8 9h8M8 12h8M8 15h5"/>'),
  rotateL: S('<path d="M4 9a8 8 0 1 1-1 5"/><path d="M4 4v5h5"/>'),
  rotateR: S('<path d="M20 9a8 8 0 1 0 1 5"/><path d="M20 4v5h-5"/>'),
  trash: S('<path d="M5 7h14M10 7V5h4v2M7 7l1 13h8l1-13"/>'),
  fullscreen: S('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
  fit_width: S('<rect x="3" y="5.5" width="18" height="13" rx="2.5"/><path d="M7 12h10M10 9l-3 3 3 3M14 9l3 3-3 3"/>'),
  fit_page: S('<rect x="5" y="3" width="14" height="18" rx="2.5"/><path d="M12 7v10M9 10l3-3 3 3M9 14l3 3 3-3"/>'),
  first: S('<path d="M5 5v14M20 6l-6 6 6 6M14 6l-6 6 6 6"/>'),
  last: S('<path d="M19 5v14M4 6l6 6-6 6M10 6l6 6-6 6"/>'),
  prev: S('<path d="M15 5l-7 7 7 7"/>'),
  next: S('<path d="M9 5l7 7-7 7"/>'),
  view_single: S('<rect x="6.5" y="3.5" width="11" height="17" rx="2"/>'),
  view_continuous: S('<rect x="6" y="3" width="12" height="8" rx="2"/><rect x="6" y="13" width="12" height="8" rx="2"/>'),
  view_facing: S('<rect x="3.5" y="5" width="8" height="14" rx="2"/><rect x="12.5" y="5" width="8" height="14" rx="2"/>'),
  view_facing_continuous: S('<rect x="3.5" y="3" width="8" height="8" rx="2"/><rect x="12.5" y="3" width="8" height="8" rx="2"/><rect x="3.5" y="13" width="8" height="8" rx="2"/><rect x="12.5" y="13" width="8" height="8" rx="2"/>'),
  sb_bookmark: S('<path d="' + BOOK + '"/>'),
  sb_pages: S('<rect x="8" y="3" width="12" height="15" rx="2"/><path d="M16 21H6a2 2 0 0 1-2-2V8"/><path d="M11.5 8h5M11.5 12h5"/>'),
  sb_comments: S('<path d="' + BUBBLE + '"/>' + C([8, 10.5, 1]) + C([12, 10.5, 1]) + C([16, 10.5, 1])),
  sb_layers: S('<path d="M12 3l9 4.5-9 4.5-9-4.5z"/><path d="M3 12l9 4.5 9-4.5"/><path d="M3 16.5l9 4.5 9-4.5"/>'),
  sb_attachments: S('<path d="' + CLIP + '"/>'),
  sb_security: S('<path d="M12 3l7.5 3v5.5c0 4.5-3.2 8-7.5 9.5-4.3-1.5-7.5-5-7.5-9.5V6z"/><rect x="9.3" y="11" width="5.4" height="4.6" rx="1"/><path d="M10.5 11V9.8a1.5 1.5 0 0 1 3 0V11"/>'),
  sb_signature: S('<path d="M3.5 15.5c2.2 0 3.3-6.6 4.8-9 .8-1.3 2.1-.5 1.8 1.6C9.8 10.5 8.8 15 10.3 15s2-3.2 3.5-3.2.5 3.2 2 3.2 2.2-2 3.2-2"/><path class="ac" d="M3.5 20.5h17"/>'),
  sb_collapse: S('<path d="M13 6l-6 6 6 6M19 6l-6 6 6 6"/>'),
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
  box.append(...[].concat(build(close)).filter(Boolean));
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
