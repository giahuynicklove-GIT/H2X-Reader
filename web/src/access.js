// GHM login + 30-day offline "pass" (same design as the Android app, "Cách 1").
//   login  -> POST /api/v1/auth/login
//   access -> GET  /api/v1/me/apps/h2xReader/access   (Bearer)
//   allowed -> encrypted 30-day pass in this browser; re-verified silently at most once a day.
import { kv } from "./store.js";
import { getLang } from "./i18n.js";

// The browser cannot call GHM directly (GHM does not send CORS headers), so the web host forwards
// /ghm/* to GHM (see vercel.json and vite.config.js). Same origin => no CORS needed, tokens never
// touch a third-party proxy.
export const BASE_URL = "/ghm";
const APP_KEY = "h2xReader";
const PASS_MS = 30 * 24 * 60 * 60 * 1000;
const CLOCK_SLACK_MS = 24 * 60 * 60 * 1000;
const STALE_MS = 24 * 60 * 60 * 1000;
const RETRY_MS = 10 * 60 * 1000;

const MSG_NETWORK = "Không kết nối được tới GHM. Kiểm tra mạng rồi thử lại.";
const MSG_GOOGLE = "Đăng nhập Google không thành công. Thử lại, hoặc dùng email và mật khẩu GHM.";
const MSG_BAD_REPLY = "GHM trả về dữ liệu không hợp lệ. Thử lại sau.";

let cached = null; // decrypted pass
let loaded = false;
let lastAttempt = 0;
const listeners = new Set();

export function onAccessChange(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}
function emit() {
  for (const fn of listeners) fn(currentPass());
}

/* ---------------------------------------------------------- encrypted storage */

async function getKey() {
  let key = await kv.get("pass-key");
  if (!key) {
    key = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
    await kv.set("pass-key", key); // CryptoKey is structured-cloneable; not extractable
  }
  return key;
}

async function savePass(p) {
  const key = await getKey();
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, new TextEncoder().encode(JSON.stringify(p)));
  await kv.set("pass", { iv, ct });
  cached = p;
}

async function loadPass() {
  try {
    const rec = await kv.get("pass");
    if (!rec) return null;
    const key = await getKey();
    const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: rec.iv }, key, rec.ct);
    return JSON.parse(new TextDecoder().decode(pt));
  } catch (e) {
    return null;
  }
}

async function clearPass() {
  cached = null;
  await kv.del("pass");
  emit();
}

/** Call once at start-up. */
export async function initAccess() {
  cached = await loadPass();
  loaded = true;
  if (cached) {
    const now = Date.now();
    if (now < cached.lastSeen - CLOCK_SLACK_MS) {
      // clock rolled back: the pass is not trusted until it is re-verified online
      cached.suspect = true;
    } else {
      cached.lastSeen = Math.max(cached.lastSeen, now);
      savePass(cached).catch(() => {});
    }
  }
  emit();
  silentRefreshIfStale();
}

export function currentPass() {
  return cached;
}

export function hasValidPass() {
  const p = cached;
  if (!p || p.suspect) return false;
  const now = Date.now();
  if (now < p.lastSeen - CLOCK_SLACK_MS) return false;
  return now < p.expires;
}

export function lastEmail() {
  try {
    return localStorage.getItem("h2x_last_email") || "";
  } catch (e) {
    return "";
  }
}

/* ---------------------------------------------------------------------- http */

async function http(method, path, body, bearer) {
  const headers = { Accept: "application/json" };
  if (body) headers["Content-Type"] = "application/json";
  if (bearer) headers.Authorization = "Bearer " + bearer;
  const r = await fetch(BASE_URL + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
  let text = "";
  try {
    text = await r.text();
  } catch (e) {}
  return { code: r.status, body: text };
}

function loginErrorMessage(code) {
  if (code === 400 || code === 401) return "Email hoặc mật khẩu không đúng, hoặc tài khoản này chưa có mật khẩu (đăng ký bằng Google).";
  if (code === 403) return "Tài khoản bị khóa hoặc chưa được cấp quyền.";
  if (code === 429) return "Thử quá nhiều lần. Đợi một lát rồi thử lại.";
  return "GHM đang bận (mã " + code + "). Thử lại sau.";
}

async function checkAccess(accessToken) {
  const r = await http("GET", "/api/v1/me/apps/" + APP_KEY + "/access", null, accessToken);
  if (r.code !== 200) throw new Error("access-" + r.code);
  const o = JSON.parse(r.body);
  return "isAllowed" in o ? !!o.isAllowed : !!o.IsAllowed;
}

/* ------------------------------------------------------------------- actions */

/** Turns a successful GHM auth reply into the encrypted 30-day pass (or a refusal). */
async function finishLogin(o, fallbackEmail, avatar) {
  if (!o || !o.accessToken) return { ok: false, message: MSG_BAD_REPLY };
  const email = (o.user && o.user.email) || fallbackEmail || "";
  try {
    localStorage.setItem("h2x_last_email", email);
  } catch (e) {}
  const allowed = await checkAccess(o.accessToken);
  if (!allowed) {
    if (o.refreshToken) revokeQuietly(o.refreshToken);
    return { ok: false, message: "Tài khoản này chưa được cấp quyền dùng bản nâng cao của H2X Reader. Liên hệ quản trị GHM." };
  }
  const now = Date.now();
  const pass = {
    email,
    name: (o.user && o.user.displayName) || "",
    avatar: avatar || "",
    refresh: o.refreshToken || "",
    issued: now,
    expires: now + PASS_MS,
    lastCheck: now,
    lastSeen: now,
  };
  await savePass(pass);
  emit();
  return { ok: true, pass };
}

function parseJson(text) {
  try {
    return JSON.parse(text);
  } catch (e) {
    return null;
  }
}

/** Resolves { ok:true, pass } | { ok:false, message }. */
export async function login(email, password) {
  email = (email || "").trim();
  if (!email || !password) return { ok: false, message: "Nhập email và mật khẩu." };
  try {
    const r = await http("POST", "/api/v1/auth/login", { email, password });
    if (r.code !== 200) return { ok: false, message: loginErrorMessage(r.code) };
    const o = parseJson(r.body);
    if (!o) return { ok: false, message: MSG_BAD_REPLY };
    return await finishLogin(o, email);
  } catch (e) {
    return { ok: false, message: MSG_NETWORK };
  }
}

/** The profile photo Google puts inside the ID token (JWT payload "picture"). */
function pictureFromIdToken(idToken) {
  try {
    const part = idToken.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    const json = decodeURIComponent(
      atob(part + "=".repeat((4 - (part.length % 4)) % 4))
        .split("")
        .map((c) => "%" + c.charCodeAt(0).toString(16).padStart(2, "0"))
        .join("")
    );
    const url = JSON.parse(json).picture;
    return typeof url === "string" && /^https:\/\//.test(url) ? url : "";
  } catch (e) {
    return "";
  }
}

/** Sign in with a Google ID token (same GHM account that was registered with Google). */
export async function loginWithGoogle(idToken) {
  if (!idToken) return { ok: false, message: MSG_GOOGLE };
  try {
    const r = await http("POST", "/api/v1/auth/google", {
      idToken,
      device: { installationId: null, platform: "web", appVersion: "web-0.3", deviceName: (navigator.platform || "browser").slice(0, 60) },
    });
    if (r.code === 403) return { ok: false, message: "Tài khoản bị khóa hoặc chưa được cấp quyền." };
    if (r.code === 429) return { ok: false, message: "Thử quá nhiều lần. Đợi một lát rồi thử lại." };
    if (r.code !== 200) return { ok: false, message: r.code === 400 || r.code === 401 ? MSG_GOOGLE : "GHM đang bận (mã " + r.code + "). Thử lại sau." };
    const o = parseJson(r.body);
    if (!o) return { ok: false, message: MSG_BAD_REPLY };
    return await finishLogin(o, "", pictureFromIdToken(idToken));
  } catch (e) {
    return { ok: false, message: MSG_NETWORK };
  }
}

/* ------------------------------------------------- sign-in on the GHM page */
// The GHM page signs the person in (password, Google, fingerprint...) and sends back a one-time code.
// state = SHA-256(verifier): only the app that started the sign-in can redeem that code.

const GHM_PAGE = "https://account.ghmplatform.com/ghm/login";
const PENDING = "h2x_ghm_pending";
const PENDING_MS = 30 * 60 * 1000;
const MSG_EXPIRED = "Lượt đăng nhập đã hết hạn. Bấm đăng nhập lại.";

const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

export async function startGhmLogin(inApp) {
  const verifier = b64url(crypto.getRandomValues(new Uint8Array(32)));
  const state = b64url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
  localStorage.setItem(PENDING, JSON.stringify({ verifier, state, at: Date.now() }));
  const back = location.origin + "/ghm-return.html" + (inApp ? "?app=1" : "");
  const q = new URLSearchParams({ client: APP_KEY, returnUrl: back, state, lang: getLang() });
  location.assign(GHM_PAGE + "?" + q); // the Android shell opens this in the browser
}

/** Resolves like login(). */
export async function completeGhmLogin(code, state) {
  const pending = parseJson(localStorage.getItem(PENDING) || "null");
  if (!code || !pending || pending.state !== state || Date.now() - pending.at > PENDING_MS) return { ok: false, message: MSG_EXPIRED };
  try {
    const r = await http("POST", "/api/v1/integrations/auth/exchange-public", { code, codeVerifier: pending.verifier });
    if (r.code !== 200) return { ok: false, message: r.code === 400 || r.code === 401 ? MSG_EXPIRED : "GHM đang bận (mã " + r.code + "). Thử lại sau." };
    localStorage.removeItem(PENDING);
    const o = parseJson(r.body);
    if (!o) return { ok: false, message: MSG_BAD_REPLY };
    return await finishLogin(o, "");
  } catch (e) {
    return { ok: false, message: MSG_NETWORK };
  }
}

/** Re-check with GHM now (button "Làm mới quyền"). */
export async function refreshNow() {
  const p = cached;
  if (!p || !p.refresh) return { ok: false, message: "Chưa đăng nhập." };
  try {
    const r = await http("POST", "/api/v1/auth/refresh", { refreshToken: p.refresh });
    if (r.code === 400 || r.code === 401 || r.code === 403) {
      await clearPass();
      return { ok: false, denied: true, message: "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại." };
    }
    if (r.code !== 200) return { ok: false, message: "GHM đang bận (mã " + r.code + "). Thử lại sau." };
    const o = JSON.parse(r.body);
    const allowed = await checkAccess(o.accessToken);
    if (!allowed) {
      await clearPass();
      return { ok: false, denied: true, message: "Quyền Nâng cao của tài khoản này đã bị thu hồi." };
    }
    const now = Date.now();
    const next = { ...p, refresh: o.refreshToken || p.refresh, expires: now + PASS_MS, lastCheck: now, lastSeen: now, suspect: false };
    await savePass(next);
    emit();
    return { ok: true, pass: next };
  } catch (e) {
    return { ok: false, message: MSG_NETWORK };
  }
}

export async function silentRefreshIfStale() {
  const p = cached;
  if (!loaded || !p || !p.refresh) return;
  const now = Date.now();
  if (!p.suspect && now - p.lastCheck < STALE_MS) return;
  if (now - lastAttempt < RETRY_MS) return;
  lastAttempt = now;
  await refreshNow();
}

export async function logout() {
  const p = cached;
  await clearPass();
  if (p && p.refresh) revokeQuietly(p.refresh);
}

function revokeQuietly(refreshToken) {
  http("POST", "/api/v1/auth/revoke", { refreshToken }).catch(() => {});
}

export const PASS_DAYS = 30;
