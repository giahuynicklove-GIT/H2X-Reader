package com.artifex.mupdf.viewer;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Tiny storage helper for the H2X Reader GHM login.
 *
 * Secrets (the 30-day pass and the GHM refresh token) are encrypted with an AES-GCM key that
 * lives in the Android Keystore, so the values written to SharedPreferences are not readable
 * text. If anything goes wrong (old Android, key lost after a restore, corrupted value) the
 * secret simply reads back as null, which the app treats as "not logged in" and asks the user
 * to sign in again. It never throws.
 */
final class H2XSecureStore {
	private static final String PREFS = "h2x_reader_auth";
	private static final String PROVIDER = "AndroidKeyStore";
	private static final String KEY_ALIAS = "h2x_reader_pass_key_v1";
	private static final String TRANSFORM = "AES/GCM/NoPadding";
	private static final String SECRET_PREFIX = "s_";
	private static final String PLAIN_PREFIX = "p_";

	private final SharedPreferences prefs;

	H2XSecureStore(Context context) {
		prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
	}

	/* Non-secret values (for example the last email typed, to prefill the login box). */
	String getPlain(String name) {
		return prefs.getString(PLAIN_PREFIX + name, null);
	}

	void putPlain(String name, String value) {
		prefs.edit().putString(PLAIN_PREFIX + name, value).apply();
	}

	/* Encrypted values. */
	boolean putSecret(String name, String plain) {
		try {
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || plain == null) return false;
			Cipher cipher = Cipher.getInstance(TRANSFORM);
			cipher.init(Cipher.ENCRYPT_MODE, key());
			byte[] iv = cipher.getIV();
			byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			String packed = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP);
			return prefs.edit().putString(SECRET_PREFIX + name, packed).commit();
		} catch (Exception e) {
			return false;
		}
	}

	String getSecret(String name) {
		try {
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null;
			String packed = prefs.getString(SECRET_PREFIX + name, null);
			if (packed == null) return null;
			int sep = packed.indexOf(':');
			if (sep <= 0) return null;
			byte[] iv = Base64.decode(packed.substring(0, sep), Base64.NO_WRAP);
			byte[] encrypted = Base64.decode(packed.substring(sep + 1), Base64.NO_WRAP);
			Cipher cipher = Cipher.getInstance(TRANSFORM);
			cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
			return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
		} catch (Exception e) {
			return null;
		}
	}

	void removeSecret(String name) {
		prefs.edit().remove(SECRET_PREFIX + name).commit();
	}

	@TargetApi(Build.VERSION_CODES.M)
	private static SecretKey key() throws Exception {
		KeyStore keyStore = KeyStore.getInstance(PROVIDER);
		keyStore.load(null);
		if (keyStore.containsAlias(KEY_ALIAS)) {
			return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
		}
		KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
		generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
				KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
				.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
				.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
				.setKeySize(256)
				.build());
		return generator.generateKey();
	}
}
