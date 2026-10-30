package com.artifex.mupdf.viewer;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * GHM account screens, drawn as bottom sheets. Reading stays free; anything "advanced" goes through
 * {@link #requireAdvanced(Activity, Runnable)}.
 */
public final class H2XAuthUi {
	private static final int ACCENT = Color.rgb(255, 106, 0);
	private static final int ACCENT_TEXT = Color.rgb(255, 138, 61);
	private static final int ACCENT_SOFT = Color.rgb(42, 26, 14);
	private static final int SHEET = Color.rgb(20, 21, 24);
	private static final int SHEET_STROKE = Color.rgb(42, 44, 49);
	private static final int FIELD = Color.rgb(28, 29, 33);
	private static final int TEXT = Color.rgb(245, 245, 245);
	private static final int TEXT_SOFT = Color.rgb(180, 182, 188);
	private static final int MUTED = Color.rgb(155, 157, 163);
	private static final int GOOD = Color.rgb(95, 227, 161);
	private static final int GOOD_BG = Color.rgb(16, 38, 26);
	private static final int ERROR = Color.rgb(255, 138, 128);
	private static final int ON_ACCENT = Color.rgb(11, 11, 12);
	private static final long DAY_MS = 24L * 60 * 60 * 1000;

	private H2XAuthUi() {}

	/** Runs {@code onAllowed} now if the user has a valid pass, otherwise asks them to sign in first. */
	static void requireAdvanced(final Activity activity, final Runnable onAllowed) {
		if (H2XAccess.get(activity).hasValidPass()) {
			onAllowed.run();
			return;
		}
		showLogin(activity, onAllowed, "Chức năng này thuộc bản nâng cao (chú thích, chỉnh sửa, OCR, tách trang...). Đọc PDF vẫn miễn phí.");
	}

	/** The account screen: signed-in details, or the login sheet when nobody is signed in. */
	public static void showAccount(final Activity activity) {
		final H2XAccess access = H2XAccess.get(activity);
		final H2XAccess.Pass pass = access.currentPass();
		if (!access.hasValidPass() || pass == null) {
			showLogin(activity, null, "Đăng nhập để dùng các chức năng nâng cao. Đọc PDF vẫn miễn phí, không cần đăng nhập.");
			return;
		}

		LinearLayout sheet = newSheet(activity);

		LinearLayout header = row(activity);
		String shown = pass.displayName.isEmpty() ? pass.email : pass.displayName;
		TextView avatar = text(activity, initials(shown), 20, ACCENT_TEXT, Weight.SEMIBOLD);
		avatar.setGravity(Gravity.CENTER);
		GradientDrawable avatarBg = new GradientDrawable();
		avatarBg.setShape(GradientDrawable.OVAL);
		avatarBg.setColor(ACCENT_SOFT);
		avatarBg.setStroke(dp(activity, 2), ACCENT);
		avatar.setBackground(avatarBg);
		header.addView(avatar, new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 64)));

		LinearLayout who = new LinearLayout(activity);
		who.setOrientation(LinearLayout.VERTICAL);
		LinearLayout.LayoutParams whoLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
		whoLp.leftMargin = dp(activity, 14);
		who.addView(text(activity, shown, 19, TEXT, Weight.MEDIUM));
		TextView email = text(activity, pass.email, 13, TEXT_SOFT, Weight.REGULAR);
		email.setSingleLine(true);
		email.setEllipsize(android.text.TextUtils.TruncateAt.END);
		who.addView(email);
		TextView badge = text(activity, "●  Bản nâng cao", 12, GOOD, Weight.SEMIBOLD);
		badge.setPadding(dp(activity, 10), dp(activity, 3), dp(activity, 12), dp(activity, 3));
		badge.setBackground(rounded(GOOD_BG, 12, 0, 0, activity));
		LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		badgeLp.topMargin = dp(activity, 6);
		who.addView(badge, badgeLp);
		header.addView(who, whoLp);
		sheet.addView(header, gap(activity, 18, 0));

		long now = System.currentTimeMillis();
		long daysLeft = Math.max(0L, (pass.expiresAtMs - now + DAY_MS - 1) / DAY_MS);
		LinearLayout tiles = row(activity);
		tiles.addView(tile(activity, "Dùng được tới", new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date(pass.expiresAtMs)),
				"Còn " + daysLeft + " ngày", GOOD), weightLp(activity, 0, 5));
		tiles.addView(tile(activity, "Kiểm tra lần cuối", whenLabel(pass.verifiedAtMs), "Tự gia hạn khi có mạng", MUTED), weightLp(activity, 5, 0));
		sheet.addView(tiles, gap(activity, 18, 0));

		final Dialog dialog = sheetDialog(activity, sheet);

		final Button refresh = pillButton(activity, "Làm mới quyền", true);
		refresh.setOnClickListener(v -> {
			refresh.setEnabled(false);
			refresh.setText("Đang kiểm tra...");
			access.refresh(new H2XAccess.Callback() {
				@Override public void onAllowed(H2XAccess.Pass p) {
					if (activity.isFinishing()) return;
					dialog.dismiss();
					Toast.makeText(activity, "Quyền hợp lệ thêm 30 ngày", Toast.LENGTH_SHORT).show();
					showAccount(activity);
				}
				@Override public void onDenied(String message) {
					if (activity.isFinishing()) return;
					dialog.dismiss();
					Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
				}
				@Override public void onError(String message) {
					if (activity.isFinishing()) return;
					refresh.setEnabled(true);
					refresh.setText("Làm mới quyền");
					Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
				}
			});
		});
		sheet.addView(refresh, gap(activity, 18, 0));

		Button logout = pillButton(activity, "Đăng xuất", false);
		logout.setTextColor(ERROR);
		logout.setOnClickListener(v -> {
			access.logout();
			dialog.dismiss();
			Toast.makeText(activity, "Đã đăng xuất", Toast.LENGTH_SHORT).show();
		});
		sheet.addView(logout, gap(activity, 10, 0));

		dialog.show();
	}

	private static void showLogin(final Activity activity, final Runnable onAllowed, String intro) {
		final H2XAccess access = H2XAccess.get(activity);
		LinearLayout sheet = newSheet(activity);

		LinearLayout header = row(activity);
		ImageView lock = new ImageView(activity);
		lock.setImageResource(R.drawable.ic_lock_h2x);
		lock.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		lock.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
		lock.setBackground(rounded(ACCENT_SOFT, 14, 0, 0, activity));
		header.addView(lock, new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));

		LinearLayout titles = new LinearLayout(activity);
		titles.setOrientation(LinearLayout.VERTICAL);
		LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
		titlesLp.leftMargin = dp(activity, 14);
		TextView title = text(activity, "Đăng nhập GHM", 18, TEXT, Weight.LIGHT);
		title.setAllCaps(true);
		title.setLetterSpacing(0.1f);
		titles.addView(title);
		TextView sub = text(activity, intro == null ? "" : intro, 12, TEXT_SOFT, Weight.REGULAR);
		sub.setLineSpacing(0f, 1.15f);
		LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		subLp.topMargin = dp(activity, 4);
		titles.addView(sub, subLp);
		header.addView(titles, titlesLp);
		sheet.addView(header, gap(activity, 18, 0));

		sheet.addView(text(activity, "Email GHM", 12, MUTED, Weight.MEDIUM), gap(activity, 18, 0));
		final EditText email = field(activity, "email@h2xstudio.com", false);
		String last = access.lastEmail();
		if (last != null) email.setText(last);
		sheet.addView(email, gap(activity, 6, 0));

		sheet.addView(text(activity, "Mật khẩu", 12, MUTED, Weight.MEDIUM), gap(activity, 14, 0));
		final EditText password = field(activity, "Mật khẩu", true);
		sheet.addView(password, gap(activity, 6, 0));

		final TextView status = text(activity, "", 13, ERROR, Weight.REGULAR);
		status.setVisibility(View.GONE);
		sheet.addView(status, gap(activity, 8, 0));

		final Dialog dialog = sheetDialog(activity, sheet);

		final Button ok = pillButton(activity, "Đăng nhập", true);
		sheet.addView(ok, gap(activity, 18, 0));
		Button later = new Button(activity);
		later.setText("Để sau");
		later.setAllCaps(false);
		later.setTextSize(14);
		later.setTextColor(TEXT_SOFT);
		later.setTypeface(H2XFonts.medium(activity));
		later.setBackground(null);
		later.setOnClickListener(v -> dialog.dismiss());
		sheet.addView(later, gap(activity, 4, 0));

		ok.setOnClickListener(v -> {
			String mail = email.getText().toString().trim();
			String pass = password.getText().toString();
			if (mail.isEmpty() || pass.isEmpty()) {
				showError(activity, status, password, "Vui lòng nhập email và mật khẩu.");
				return;
			}
			ok.setEnabled(false);
			ok.setText("Đang đăng nhập...");
			status.setVisibility(View.GONE);
			access.login(mail, pass, new H2XAccess.Callback() {
				@Override public void onAllowed(H2XAccess.Pass result) {
					password.setText("");
					if (activity.isFinishing()) return;
					try { dialog.dismiss(); } catch (RuntimeException ignored) { }
					Toast.makeText(activity, "Xin chào " + (result.displayName.isEmpty() ? result.email : result.displayName), Toast.LENGTH_SHORT).show();
					if (onAllowed != null) onAllowed.run();
				}
				@Override public void onDenied(String message) { reset(message); }
				@Override public void onError(String message) { reset(message); }
				private void reset(String message) {
					if (!dialog.isShowing()) return;
					ok.setEnabled(true);
					ok.setText("Đăng nhập");
					showError(activity, status, password, message);
				}
			});
		});

		dialog.show();
	}

	/* ------------------------------------------------------------------ building blocks */

	private enum Weight { LIGHT, REGULAR, MEDIUM, SEMIBOLD }

	private static Typeface face(Activity a, Weight w) {
		switch (w) {
			case LIGHT: return H2XFonts.light(a);
			case MEDIUM: return H2XFonts.medium(a);
			case SEMIBOLD: return H2XFonts.semiBold(a);
			default: return H2XFonts.regular(a);
		}
	}

	private static TextView text(Activity a, String value, float sp, int color, Weight w) {
		TextView t = new TextView(a);
		t.setText(value);
		t.setTextSize(sp);
		t.setTextColor(color);
		t.setTypeface(face(a, w));
		return t;
	}

	private static LinearLayout row(Activity a) {
		LinearLayout r = new LinearLayout(a);
		r.setOrientation(LinearLayout.HORIZONTAL);
		r.setGravity(Gravity.CENTER_VERTICAL);
		return r;
	}

	private static LinearLayout newSheet(Activity a) {
		LinearLayout sheet = new LinearLayout(a);
		sheet.setOrientation(LinearLayout.VERTICAL);
		float r = dp(a, 28);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(SHEET);
		bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
		bg.setStroke(dp(a, 1), SHEET_STROKE);
		sheet.setBackground(bg);
		sheet.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 28));

		View handle = new View(a);
		handle.setBackground(rounded(Color.rgb(58, 60, 66), 2, 0, 0, a));
		LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(a, 40), dp(a, 4));
		hp.gravity = Gravity.CENTER_HORIZONTAL;
		sheet.addView(handle, hp);
		return sheet;
	}

	private static Dialog sheetDialog(Activity a, View content) {
		Dialog d = new Dialog(a);
		d.requestWindowFeature(Window.FEATURE_NO_TITLE);
		d.setContentView(content);
		d.setCanceledOnTouchOutside(true);
		Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
			w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
			w.setGravity(Gravity.BOTTOM);
			w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			w.setDimAmount(0.65f);
			w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		return d;
	}

	private static GradientDrawable rounded(int fill, int radiusDp, int stroke, int strokeDp, Activity a) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(a, radiusDp));
		if (strokeDp > 0) g.setStroke(dp(a, strokeDp), stroke);
		return g;
	}

	private static Button pillButton(Activity a, String label, boolean primary) {
		Button b = new Button(a);
		b.setText(label);
		b.setAllCaps(false);
		b.setTextSize(15);
		b.setTypeface(H2XFonts.semiBold(a));
		b.setStateListAnimator(null);
		b.setMinHeight(0);
		b.setMinimumHeight(0);
		b.setPadding(dp(a, 16), 0, dp(a, 16), 0);
		if (primary) {
			b.setTextColor(ON_ACCENT);
			b.setBackground(rounded(ACCENT, 26, 0, 0, a));
		} else {
			b.setTextColor(TEXT_SOFT);
			b.setBackground(rounded(Color.TRANSPARENT, 26, Color.rgb(58, 60, 66), 1, a));
		}
		return b;
	}

	private static EditText field(Activity a, String hint, boolean password) {
		EditText e = new EditText(a);
		e.setHint(hint);
		e.setHintTextColor(Color.rgb(110, 112, 118));
		e.setTextColor(TEXT);
		e.setTextSize(15);
		e.setTypeface(H2XFonts.regular(a));
		e.setSingleLine(true);
		e.setPadding(dp(a, 16), 0, dp(a, 16), 0);
		e.setBackground(rounded(FIELD, 14, SHEET_STROKE, 1, a));
		if (password) {
			e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
			e.setTransformationMethod(PasswordTransformationMethod.getInstance());
		} else {
			e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
		}
		e.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 52)));
		return e;
	}

	private static View tile(Activity a, String label, String value, String note, int noteColor) {
		LinearLayout t = new LinearLayout(a);
		t.setOrientation(LinearLayout.VERTICAL);
		t.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
		t.setBackground(rounded(FIELD, 16, SHEET_STROKE, 1, a));
		t.addView(text(a, label, 12, MUTED, Weight.REGULAR));
		LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		vp.topMargin = dp(a, 4);
		TextView v = text(a, value, 15, TEXT, Weight.MEDIUM);
		v.setSingleLine(true);
		t.addView(v, vp);
		LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		np.topMargin = dp(a, 3);
		t.addView(text(a, note, 11, noteColor, Weight.REGULAR), np);
		return t;
	}

	private static void showError(Activity a, TextView status, EditText password, String message) {
		status.setText(message);
		status.setVisibility(View.VISIBLE);
		password.setBackground(rounded(FIELD, 14, ACCENT, 2, a));
	}

	private static LinearLayout.LayoutParams gap(Activity a, int topDp, int bottomDp) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		lp.topMargin = dp(a, topDp);
		lp.bottomMargin = dp(a, bottomDp);
		return lp;
	}

	private static LinearLayout.LayoutParams weightLp(Activity a, int leftDp, int rightDp) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
		lp.leftMargin = dp(a, leftDp);
		lp.rightMargin = dp(a, rightDp);
		return lp;
	}

	private static int dp(Activity a, int value) {
		return Math.round(value * a.getResources().getDisplayMetrics().density);
	}

	private static String initials(String name) {
		String n = name == null ? "" : name.trim();
		if (n.isEmpty()) return "?";
		int at = n.indexOf('@');
		if (at > 0) n = n.substring(0, at);
		String[] parts = n.split("[\\s._-]+");
		StringBuilder sb = new StringBuilder();
		for (String p : parts) {
			if (p.isEmpty()) continue;
			sb.append(Character.toUpperCase(p.charAt(0)));
			if (sb.length() >= 2) break;
		}
		return sb.length() == 0 ? "?" : sb.toString();
	}

	private static String whenLabel(long millis) {
		Calendar now = Calendar.getInstance();
		Calendar then = Calendar.getInstance();
		then.setTimeInMillis(millis);
		boolean today = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
		String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(millis));
		if (today) return "Hôm nay " + time;
		return new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(new Date(millis));
	}
}
