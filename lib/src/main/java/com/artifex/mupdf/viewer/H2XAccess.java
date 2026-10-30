package com.artifex.mupdf.viewer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * H2X Reader access control, backed by GHM Platform.
 *
 * Free tier (reading) never touches this class. The advanced tier (annotations, editing, OCR,
 * page tools) needs a GHM account that an admin ticked "H2X Reader" for in the GHM Admin console.
 *
 * Flow:
 *  1. login(email, password)  -> POST /api/v1/auth/login
 *  2. check access            -> GET  /api/v1/me/apps/h2xReader/access   (Bearer access token)
 *  3. allowed -> store a 30-day "pass" (encrypted). Offline use works while the pass is valid.
 *  4. When online, the pass is silently re-verified at most once a day (refresh token), so a
 *     revoked user loses access the next time their phone is online, not only after 30 days.
 *
 * The pass is not cryptographically signed by the server (internal-use design, "Cach 1"). It is
 * encrypted at rest and guarded against a clock rolled back, but a rooted device could tamper
 * with it. Upgrade path: have GHM issue a signed offline lease.
 */
final class H2XAccess {
	static final String BASE_URL = "https://ghmplatform-production.up.railway.app";
	static final String APP_KEY = "h2xReader";

	static final long PASS_MS = 30L * 24 * 60 * 60 * 1000;
	private static final long CLOCK_SLACK_MS = 24L * 60 * 60 * 1000;
	private static final long STALE_MS = 24L * 60 * 60 * 1000;
	private static final long RETRY_MS = 10L * 60 * 1000;
	private static final long SEEN_WRITE_MS = 60L * 1000;

	private static final String SECRET_PASS = "pass";
	private static final String PLAIN_LAST_EMAIL = "last_email";

	private static final String MSG_NETWORK = "Không kết nối được tới GHM. Kiểm tra mạng rồi thử lại.";
	private static final String MSG_BAD_REPLY = "GHM trả về dữ liệu không hợp lệ. Thử lại sau.";

	interface Callback {
		void onAllowed(Pass pass);
		void onDenied(String message);
		void onError(String message);
	}

	/** The locally stored result of a successful online check. */
	static final class Pass {
		final String email;
		final String displayName;
		final String refreshToken;
		final long verifiedAtMs;
		final long expiresAtMs;
		final long lastSeenMs;

		Pass(String email, String displayName, String refreshToken, long verifiedAtMs, long expiresAtMs, long lastSeenMs) {
			this.email = email == null ? "" : email;
			this.displayName = displayName == null ? "" : displayName;
			this.refreshToken = refreshToken == null ? "" : refreshToken;
			this.verifiedAtMs = verifiedAtMs;
			this.expiresAtMs = expiresAtMs;
			this.lastSeenMs = lastSeenMs;
		}

		Pass withLastSeen(long seen) {
			return new Pass(email, displayName, refreshToken, verifiedAtMs, expiresAtMs, seen);
		}

		Pass withRefreshToken(String token) {
			return new Pass(email, displayName, token, verifiedAtMs, expiresAtMs, lastSeenMs);
		}

		Pass verifiedNow(long now) {
			return new Pass(email, displayName, refreshToken, now, now + PASS_MS, now);
		}

		String toJsonString() {
			try {
				JSONObject o = new JSONObject();
				o.put("email", email);
				o.put("name", displayName);
				o.put("refresh", refreshToken);
				o.put("verified", verifiedAtMs);
				o.put("expires", expiresAtMs);
				o.put("seen", lastSeenMs);
				return o.toString();
			} catch (JSONException e) {
				return "{}";
			}
		}

		static Pass fromJsonString(String raw) {
			try {
				JSONObject o = new JSONObject(raw);
				String email = o.optString("email", "");
				long expires = o.optLong("expires", 0L);
				if (email.isEmpty() || expires <= 0L) return null;
				return new Pass(email, o.optString("name", ""), o.optString("refresh", ""),
						o.optLong("verified", 0L), expires, o.optLong("seen", 0L));
			} catch (JSONException e) {
				return null;
			}
		}
	}

	private static final class Http {
		final int code;
		final String body;

		Http(int code, String body) {
			this.code = code;
			this.body = body;
		}
	}

	private static H2XAccess instance;

	static synchronized H2XAccess get(Context context) {
		if (instance == null) instance = new H2XAccess(context.getApplicationContext());
		return instance;
	}

	private final H2XSecureStore store;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "h2x-auth");
		t.setDaemon(true);
		return t;
	});
	private final AtomicBoolean refreshing = new AtomicBoolean(false);
	private Pass memory;
	private volatile long lastAttemptMs = 0L;

	private H2XAccess(Context appContext) {
		store = new H2XSecureStore(appContext);
	}

	/* ------------------------------------------------------------------ pass state */

	private synchronized Pass load() {
		if (memory != null) return memory;
		String raw = store.getSecret(SECRET_PASS);
		if (raw == null) return null;
		memory = Pass.fromJsonString(raw);
		return memory;
	}

	private synchronized void save(Pass pass) {
		memory = pass;
		store.putSecret(SECRET_PASS, pass.toJsonString());
	}

	private synchronized void clearPass() {
		memory = null;
		store.removeSecret(SECRET_PASS);
	}

	/** A pass is usable while it has not expired and the device clock was not rolled back. */
	private static boolean isUsable(Pass p, long now) {
		return now >= p.lastSeenMs - CLOCK_SLACK_MS && now < p.expiresAtMs;
	}

	/** The stored pass, even if it already expired (for showing account info). Null if none. */
	synchronized Pass currentPass() {
		return load();
	}

	/** True when the advanced tier may be used right now (works offline). */
	synchronized boolean hasValidPass() {
		Pass p = load();
		if (p == null) return false;
		long now = System.currentTimeMillis();
		if (!isUsable(p, now)) return false;
		if (now - p.lastSeenMs > SEEN_WRITE_MS) save(p.withLastSeen(now));
		return true;
	}

	String lastEmail() {
		return store.getPlain(PLAIN_LAST_EMAIL);
	}

	/* ------------------------------------------------------------------ actions */

	void login(final String email, final String password, final Callback cb) {
		io.execute(() -> doLogin(email == null ? "" : email.trim(), password == null ? "" : password, cb));
	}

	/** Re-verifies the account online. cb may be null (silent). */
	void refresh(final Callback cb) {
		if (!refreshing.compareAndSet(false, true)) {
			postError(cb, "Đang làm mới quyền, vui lòng đợi giây lát.");
			return;
		}
		io.execute(() -> {
			try {
				doRefresh(cb);
			} finally {
				refreshing.set(false);
			}
		});
	}

	/** Called when the reader opens: keeps the pass honest without bothering the user. */
	void silentRefreshIfStale() {
		Pass p = currentPass();
		long now = System.currentTimeMillis();
		if (p == null || p.refreshToken.isEmpty() || !isUsable(p, now)) return;
		if (now - p.verifiedAtMs < STALE_MS) return;
		if (now - lastAttemptMs < RETRY_MS) return;
		lastAttemptMs = now;
		refresh(null);
	}

	void logout() {
		final Pass p;
		synchronized (this) {
			p = load();
			clearPass();
		}
		if (p != null && !p.refreshToken.isEmpty()) {
			final String token = p.refreshToken;
			io.execute(() -> revokeQuietly(token));
		}
	}

	/* ------------------------------------------------------------------ workers */

	private void doLogin(String email, String password, Callback cb) {
		try {
			JSONObject body = new JSONObject();
			body.put("email", email);
			body.put("password", password);
			Http r = http("POST", "/api/v1/auth/login", body.toString(), null);
			if (r.code != 200) {
				postError(cb, loginErrorMessage(r.code));
				return;
			}
			store.putPlain(PLAIN_LAST_EMAIL, email);
			JSONObject o = new JSONObject(r.body);
			String accessToken = o.getString("accessToken");
			String refreshToken = o.optString("refreshToken", "");
			JSONObject user = o.optJSONObject("user");
			String mail = user != null ? user.optString("email", email) : email;
			String name = user != null ? user.optString("displayName", "") : "";

			if (checkAllowed(accessToken)) {
				long now = System.currentTimeMillis();
				Pass pass = new Pass(mail, name, refreshToken, now, now + PASS_MS, now);
				save(pass);
				postAllowed(cb, pass);
			} else {
				revokeQuietly(refreshToken);
				postDenied(cb, "Tài khoản " + mail + " chưa được cấp quyền H2X Reader.\nHãy liên hệ admin để được cấp quyền.");
			}
		} catch (IOException e) {
			postError(cb, MSG_NETWORK);
		} catch (JSONException e) {
			postError(cb, MSG_BAD_REPLY);
		}
	}

	private void doRefresh(Callback cb) {
		Pass p = load();
		if (p == null || p.refreshToken.isEmpty()) {
			postDenied(cb, "Cần đăng nhập lại để xác nhận quyền.");
			return;
		}
		try {
			JSONObject body = new JSONObject();
			body.put("refreshToken", p.refreshToken);
			Http r = http("POST", "/api/v1/auth/refresh", body.toString(), null);
			if (r.code == 400 || r.code == 401 || r.code == 403) {
				// GHM says this session is no longer valid: require a fresh login (which re-checks access).
				clearPass();
				postDenied(cb, "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
				return;
			}
			if (r.code != 200) {
				postError(cb, serverBusyMessage(r.code));
				return;
			}
			JSONObject o = new JSONObject(r.body);
			String accessToken = o.getString("accessToken");
			String newRefresh = o.optString("refreshToken", p.refreshToken);

			// Refresh tokens rotate: store the new one immediately, before anything else can fail.
			Pass rotated = p.withRefreshToken(newRefresh);
			save(rotated);

			if (checkAllowed(accessToken)) {
				Pass fresh = rotated.verifiedNow(System.currentTimeMillis());
				save(fresh);
				postAllowed(cb, fresh);
			} else {
				clearPass();
				revokeQuietly(newRefresh);
				postDenied(cb, "Tài khoản " + p.email + " không còn được cấp quyền H2X Reader.");
			}
		} catch (IOException e) {
			postError(cb, MSG_NETWORK);
		} catch (JSONException e) {
			postError(cb, MSG_BAD_REPLY);
		}
	}

	/** True/false = GHM answered. Throws IOException when the answer is unknown (network, 5xx). */
	private boolean checkAllowed(String accessToken) throws IOException, JSONException {
		Http r = http("GET", "/api/v1/me/apps/" + APP_KEY + "/access", null, accessToken);
		if (r.code != 200) throw new IOException("access check http " + r.code);
		JSONObject o = new JSONObject(r.body);
		return o.has("isAllowed") ? o.optBoolean("isAllowed", false) : o.optBoolean("IsAllowed", false);
	}

	private void revokeQuietly(String refreshToken) {
		if (refreshToken == null || refreshToken.isEmpty()) return;
		try {
			JSONObject body = new JSONObject();
			body.put("refreshToken", refreshToken);
			http("POST", "/api/v1/auth/revoke", body.toString(), null);
		} catch (Exception ignored) {
			// Best effort only.
		}
	}

	/* ------------------------------------------------------------------ messages */

	private static String loginErrorMessage(int code) {
		if (code == 400) return "Vui lòng nhập email và mật khẩu hợp lệ.";
		if (code == 401) return "Email hoặc mật khẩu không đúng.";
		if (code == 403) return "Tài khoản đang bị khoá hoặc chưa kích hoạt. Liên hệ admin.";
		if (code == 429) return "Thử quá nhiều lần. Vui lòng đợi vài phút rồi thử lại.";
		return serverBusyMessage(code);
	}

	private static String serverBusyMessage(int code) {
		return "Máy chủ GHM đang bận (mã " + code + "). Thử lại sau.";
	}

	/* ------------------------------------------------------------------ callbacks on the UI thread */

	private void postAllowed(final Callback cb, final Pass pass) {
		if (cb != null) main.post(() -> cb.onAllowed(pass));
	}

	private void postDenied(final Callback cb, final String message) {
		if (cb != null) main.post(() -> cb.onDenied(message));
	}

	private void postError(final Callback cb, final String message) {
		if (cb != null) main.post(() -> cb.onError(message));
	}

	/* ------------------------------------------------------------------ http */

	private static Http http(String method, String path, String json, String bearer) throws IOException {
		HttpURLConnection c = (HttpURLConnection) new URL(BASE_URL + path).openConnection();
		try {
			c.setRequestMethod(method);
			c.setConnectTimeout(15000);
			c.setReadTimeout(20000);
			c.setRequestProperty("Accept", "application/json");
			c.setRequestProperty("User-Agent", "H2XReader-Android");
			if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
			if (json != null) {
				byte[] data = json.getBytes(StandardCharsets.UTF_8);
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
				c.setFixedLengthStreamingMode(data.length);
				OutputStream os = c.getOutputStream();
				try {
					os.write(data);
				} finally {
					os.close();
				}
			}
			int code = c.getResponseCode();
			InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
			return new Http(code, is == null ? "" : readAll(is));
		} finally {
			c.disconnect();
		}
	}

	private static String readAll(InputStream is) throws IOException {
		BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
		try {
			StringBuilder sb = new StringBuilder();
			char[] buf = new char[2048];
			int n;
			while ((n = reader.read(buf)) > 0 && sb.length() < 1000000) sb.append(buf, 0, n);
			return sb.toString();
		} finally {
			reader.close();
		}
	}
}
