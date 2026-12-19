package dev.donutdopamine;

import java.util.Locale;

/** Small math / colour / money helpers shared by the effect engine. */
final class Util {
	private Util() {}

	static final float TAU = (float) (Math.PI * 2.0);

	// ---------- math ----------

	static float clamp01(float v) {
		return v < 0f ? 0f : Math.min(v, 1f);
	}

	static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	static float easeOutCubic(float t) {
		float k = 1f - clamp01(t);
		return 1f - k * k * k;
	}

	/** Overshoots slightly past 1 and settles - the classic "pop". */
	static float easeOutBack(float t) {
		float c1 = 1.9f;
		float c3 = c1 + 1f;
		float k = clamp01(t) - 1f;
		return 1f + c3 * k * k * k + c1 * k * k;
	}

	// ---------- colour ----------

	/** rgb (0xRRGGBB, any alpha bits ignored) + alpha 0..1 -> ARGB int. */
	static int withAlpha(int rgb, float alpha01) {
		int a = (int) (clamp01(alpha01) * 255f);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	static int lerpColor(int a, int b, float t) {
		t = clamp01(t);
		int r = (int) lerp((a >> 16) & 0xFF, (b >> 16) & 0xFF, t);
		int g = (int) lerp((a >> 8) & 0xFF, (b >> 8) & 0xFF, t);
		int bl = (int) lerp(a & 0xFF, b & 0xFF, t);
		return (r << 16) | (g << 8) | bl;
	}

	/** h, s, v all 0..1 -> 0xRRGGBB. */
	static int hsv(float h, float s, float v) {
		h = h - (float) Math.floor(h);
		float c = v * s;
		float x = c * (1f - Math.abs((h * 6f) % 2f - 1f));
		float m = v - c;
		float r;
		float g;
		float b;
		int sector = (int) (h * 6f);
		switch (sector) {
			case 0 -> { r = c; g = x; b = 0; }
			case 1 -> { r = x; g = c; b = 0; }
			case 2 -> { r = 0; g = c; b = x; }
			case 3 -> { r = 0; g = x; b = c; }
			case 4 -> { r = x; g = 0; b = c; }
			default -> { r = c; g = 0; b = x; }
		}
		int ri = (int) ((r + m) * 255f);
		int gi = (int) ((g + m) * 255f);
		int bi = (int) ((b + m) * 255f);
		return (ri << 16) | (gi << 8) | bi;
	}

	// ---------- money ----------

	/** "25", "1,500", "7.8" + suffix k/m/b/t -> a plain number. Returns -1 if unreadable. */
	static double parseAmount(String number, String suffix) {
		try {
			double v = Double.parseDouble(number.replace(",", ""));
			String s = suffix == null ? "" : suffix.toLowerCase(Locale.ROOT);
			switch (s) {
				case "k" -> v *= 1e3;
				case "m" -> v *= 1e6;
				case "b" -> v *= 1e9;
				case "t" -> v *= 1e12;
				default -> { }
			}
			return v;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** Parses user input such as "$25m", "500k", "1.5B", "2,000,000". Returns -1 if unreadable. */
	static double parseAmountText(String text) {
		if (text == null) {
			return -1;
		}
		String t = text.trim().replace("$", "").replace(" ", "");
		if (t.isEmpty()) {
			return -1;
		}
		char last = t.charAt(t.length() - 1);
		if (Character.isLetter(last)) {
			return parseAmount(t.substring(0, t.length() - 1), String.valueOf(last));
		}
		return parseAmount(t, "");
	}

	/** 12345678 -> "12.35M". */
	static String formatMoney(double v) {
		double a = Math.abs(v);
		if (a >= 1e12) {
			return trim(v / 1e12) + "T";
		}
		if (a >= 1e9) {
			return trim(v / 1e9) + "B";
		}
		if (a >= 1e6) {
			return trim(v / 1e6) + "M";
		}
		if (a >= 1e3) {
			return trim(v / 1e3) + "K";
		}
		return String.valueOf(Math.round(v));
	}

	private static String trim(double v) {
		String s = String.format(Locale.ROOT, "%.2f", v);
		if (s.contains(".")) {
			s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
		}
		return s;
	}

	static String shorten(String s, int max) {
		if (s == null) {
			return "";
		}
		return s.length() <= max ? s : s.substring(0, Math.max(0, max - 3)) + "...";
	}
}
