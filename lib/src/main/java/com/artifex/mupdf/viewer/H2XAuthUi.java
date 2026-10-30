package com.artifex.mupdf.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Dialogs for the GHM login. Reading stays free; anything "advanced" goes through
 * {@link #requireAdvanced(Activity, Runnable)}.
 */
public final class H2XAuthUi {
	private static final int ORANGE = Color.rgb(255, 106, 0);
	private static final int PANEL = Color.rgb(35, 35, 37);

	private H2XAuthUi() {}

	/** Runs {@code onAllowed} now if the user has a valid pass, otherwise asks them to sign in first. */
	static void requireAdvanced(final Activity activity, final Runnable onAllowed) {
		if (H2XAccess.get(activity).hasValidPass()) {
			onAllowed.run();
			return;
		}
		showLogin(activity, onAllowed, "Đây là chức năng của bản nâng cao (chú thích, chỉnh sửa, OCR, tách trang...). Hãy đăng nhập bằng tài khoản GHM đã được cấp quyền H2X Reader.");
	}

	/** The "Tài khoản GHM" menu entry. */
	public static void showAccount(final Activity activity) {
		final H2XAccess access = H2XAccess.get(activity);
		if (!access.hasValidPass()) {
			showLogin(activity, null, "Đăng nhập để dùng các chức năng nâng cao. Đọc PDF vẫn miễn phí, không cần đăng nhập.");
			return;
		}
		H2XAccess.Pass pass = access.currentPass();
		if (pass == null) {
			showLogin(activity, null, null);
			return;
		}
		SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault());
		StringBuilder sb = new StringBuilder();
		if (!pass.displayName.isEmpty()) sb.append(pass.displayName).append("\n");
		sb.append(pass.email).append("\n\n");
		sb.append("Quyền nâng cao dùng được tới: ").append(fmt.format(new Date(pass.expiresAtMs))).append("\n");
		sb.append("Kiểm tra lần cuối: ").append(fmt.format(new Date(pass.verifiedAtMs))).append("\n\n");
		sb.append("Khi có mạng, ứng dụng tự xác nhận lại mỗi ngày và gia hạn thêm 30 ngày.");

		new AlertDialog.Builder(activity)
				.setTitle("Tài khoản GHM")
				.setMessage(sb.toString())
				.setNegativeButton("Đóng", null)
				.setNeutralButton("Đăng xuất", (d, w) -> {
					access.logout();
					Toast.makeText(activity, "Đã đăng xuất", Toast.LENGTH_SHORT).show();
				})
				.setPositiveButton("Làm mới quyền", (d, w) -> refreshNow(activity))
				.show();
	}

	private static void refreshNow(final Activity activity) {
		Toast.makeText(activity, "Đang kiểm tra quyền...", Toast.LENGTH_SHORT).show();
		H2XAccess.get(activity).refresh(new H2XAccess.Callback() {
			@Override public void onAllowed(H2XAccess.Pass pass) {
				if (!activity.isFinishing()) Toast.makeText(activity, "Quyền hợp lệ thêm 30 ngày", Toast.LENGTH_SHORT).show();
			}
			@Override public void onDenied(String message) {
				if (!activity.isFinishing()) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
			}
			@Override public void onError(String message) {
				if (!activity.isFinishing()) Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
			}
		});
	}

	private static void showLogin(final Activity activity, final Runnable onAllowed, String intro) {
		final H2XAccess access = H2XAccess.get(activity);
		final float density = activity.getResources().getDisplayMetrics().density;
		final int p = Math.round(8 * density);

		LinearLayout box = new LinearLayout(activity);
		box.setOrientation(LinearLayout.VERTICAL);
		box.setBackgroundColor(PANEL);
		box.setPadding(p * 2, p, p * 2, Math.round(4 * density));

		if (intro != null) {
			TextView tip = new TextView(activity);
			tip.setText(intro);
			tip.setTextColor(Color.LTGRAY);
			tip.setPadding(0, 0, 0, p);
			box.addView(tip);
		}

		final EditText email = new EditText(activity);
		email.setHint("Email GHM");
		email.setHintTextColor(Color.GRAY);
		email.setTextColor(Color.WHITE);
		email.setSingleLine(true);
		email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
		String last = access.lastEmail();
		if (last != null) email.setText(last);
		box.addView(email);

		final EditText password = new EditText(activity);
		password.setHint("Mật khẩu");
		password.setHintTextColor(Color.GRAY);
		password.setTextColor(Color.WHITE);
		password.setSingleLine(true);
		password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		password.setTransformationMethod(PasswordTransformationMethod.getInstance());
		box.addView(password);

		final TextView status = new TextView(activity);
		status.setTextColor(Color.rgb(255, 130, 110));
		status.setPadding(0, p, 0, 0);
		status.setVisibility(View.GONE);
		box.addView(status);

		final AlertDialog dialog = new AlertDialog.Builder(activity)
				.setTitle("Đăng nhập GHM")
				.setView(box)
				.setNegativeButton("Để sau", null)
				.setPositiveButton("Đăng nhập", null) // real handler below, so errors keep the dialog open
				.create();

		dialog.setOnShowListener(new DialogInterface.OnShowListener() {
			@Override public void onShow(DialogInterface d) {
				final Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
				ok.setTextColor(ORANGE);
				dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.LTGRAY);
				ok.setOnClickListener(new View.OnClickListener() {
					@Override public void onClick(View v) {
						String mail = email.getText().toString().trim();
						String pass = password.getText().toString();
						if (mail.isEmpty() || pass.isEmpty()) {
							showStatus(status, "Vui lòng nhập email và mật khẩu.");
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
							@Override public void onDenied(String message) {
								reset(message);
							}
							@Override public void onError(String message) {
								reset(message);
							}
							private void reset(String message) {
								if (!dialog.isShowing()) return;
								ok.setEnabled(true);
								ok.setText("Đăng nhập");
								showStatus(status, message);
							}
						});
					}
				});
			}
		});
		dialog.show();
	}

	private static void showStatus(TextView status, String message) {
		status.setText(message);
		status.setVisibility(View.VISIBLE);
	}
}
