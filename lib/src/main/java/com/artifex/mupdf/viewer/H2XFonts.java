package com.artifex.mupdf.viewer;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * H2X Reader typography: one family (Montserrat, bundled in assets/fonts, OFL licence) in four weights.
 * Covers every Vietnamese letter. If a font file is missing the system font is used instead.
 */
public final class H2XFonts {
	private static Typeface light, regular, medium, semiBold;

	private H2XFonts() {}

	private static synchronized void load(Context context) {
		if (regular != null) return;
		Context app = context.getApplicationContext();
		light = read(app, "Light", Typeface.DEFAULT);
		regular = read(app, "Regular", Typeface.DEFAULT);
		medium = read(app, "Medium", regular);
		semiBold = read(app, "SemiBold", Typeface.DEFAULT_BOLD);
	}

	private static Typeface read(Context app, String weight, Typeface fallback) {
		try {
			return Typeface.createFromAsset(app.getAssets(), "fonts/Montserrat-" + weight + ".ttf");
		} catch (Exception e) {
			return fallback;
		}
	}

	public static Typeface light(Context c) { load(c); return light; }
	public static Typeface regular(Context c) { load(c); return regular; }
	public static Typeface medium(Context c) { load(c); return medium; }
	public static Typeface semiBold(Context c) { load(c); return semiBold; }

	/** Gives every TextView under {@code root} the house font: bold text becomes SemiBold, the rest Regular. */
	public static void apply(View root) {
		if (root == null) return;
		load(root.getContext());
		if (root instanceof TextView) {
			TextView tv = (TextView) root;
			Typeface current = tv.getTypeface();
			boolean bold = current != null && current.isBold();
			tv.setTypeface(bold ? semiBold : regular);
		}
		if (root instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) root;
			for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i));
		}
	}

	/** Headline style: Light weight, capitals, wide letter spacing. */
	public static void headline(TextView tv, float letterSpacingEm) {
		tv.setTypeface(light(tv.getContext()));
		tv.setAllCaps(true);
		tv.setLetterSpacing(letterSpacingEm);
	}
}
