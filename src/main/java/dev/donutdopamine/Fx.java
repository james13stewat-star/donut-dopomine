package dev.donutdopamine;

import static dev.donutdopamine.Util.TAU;
import static dev.donutdopamine.Util.clamp01;
import static dev.donutdopamine.Util.easeOutBack;
import static dev.donutdopamine.Util.easeOutCubic;
import static dev.donutdopamine.Util.lerpColor;
import static dev.donutdopamine.Util.withAlpha;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The dopamine engine. Everything is drawn with plain filled rectangles through the HUD graphics
 * extractor, so it has no dependency on any OpenGL / Vulkan specifics and works on either 26.2 backend.
 *
 * Public entry points (payment / tpa / orderDelivered / orderComplete / alert) only add things to the
 * lists below; {@link #render} advances the simulation and draws it once per frame.
 */
public final class Fx {
	private Fx() {}

	// ------------------------------------------------------------------------------------------
	// palettes
	// ------------------------------------------------------------------------------------------
	private static final int[] GOLD = {0xFFD700, 0xFFC107, 0xFFEB3B, 0xFFFFFF, 0xFF9800, 0xFFF59D};
	private static final int[] RAINBOW = {0xFF3B3B, 0xFF9F1C, 0xFFEB3B, 0x3BFF6B, 0x3BC9FF, 0x7B5CFF, 0xFF5CE1};
	private static final int[] PORTAL = {0x00E5FF, 0x7C4DFF, 0xE040FB, 0xFFFFFF, 0x18FFFF, 0x536DFE};
	private static final int[] EMERALD = {0x00E676, 0x69F0AE, 0xB9F6CA, 0xFFFFFF, 0x00C853, 0xFFEB3B};
	private static final int[] DANGER = {0xFF1744, 0xFF5252, 0xFF9100, 0xFFD740, 0xFFFFFF};
	private static final int[] BLOCKS = {0x8A8A8A, 0x8B5A2B, 0x17DD62, 0xFCEE4B, 0x4AEDD9, 0x5C7CFA, 0xD9D9D9, 0xC0392B};

	private static final int MODE_GOLD = 0;
	private static final int MODE_PORTAL = 1;
	private static final int MODE_EMERALD = 2;
	private static final int MODE_DANGER = 3;

	private static final String[] TIER_LABELS = {
		"NICE!", "PAYDAY!", "BIG PAYMENT!", "HUGE PAYMENT!!", "MASSIVE!!!", "INSANE!!!!", "LEGENDARY!!!!!"
	};

	// ------------------------------------------------------------------------------------------
	// particle model
	// ------------------------------------------------------------------------------------------
	private static final int CONFETTI = 0;
	private static final int COIN = 1;
	private static final int SPARK = 2;
	private static final int STAR = 3;
	private static final int BLOCK = 4;
	private static final int PORTAL_P = 5;
	private static final int EMBER = 6;

	private static final int MAX_PARTICLES = 700;

	private static final class P {
		int kind;
		float x;
		float y;
		float vx;
		float vy;
		float grav;
		float drag;
		float rot;
		float vrot;
		float w;
		float h;
		float life;
		float age;
		float delay;
		float seed;
		float floorY;
		int bounces;
		int color;
		// portal orbit
		float cx;
		float cy;
		float orbitR;
		float orbitA;
		float orbitV;
		float shrink;
	}

	private static final class Ring {
		float x;
		float y;
		float age;
		float life;
		float maxR;
		float thick;
		float alpha;
		float squash = 1f;
		float spin;
		int color;
		boolean dashed;
	}

	private static final class Beam {
		float x;
		float y;
		float age;
		float life;
		float rot;
		float spin;
		float len;
		float width;
		float alpha;
		int count;
		int color;
	}

	private static final class Banner {
		String main = "";
		String sub = "";
		String sub2 = "";
		int mode;
		boolean rainbow;
		boolean pay;
		float age;
		float life;
		float scale;
		double value;
		double shown;
		int tier;
	}

	// ------------------------------------------------------------------------------------------
	// state
	// ------------------------------------------------------------------------------------------
	private static final Random RNG = new Random();
	private static final List<P> PARTS = new ArrayList<>();
	private static final List<Ring> RINGS = new ArrayList<>();
	private static final List<Beam> BEAMS = new ArrayList<>();
	private static final List<Banner> BANNERS = new ArrayList<>();

	private static int lastW = 427;
	private static int lastH = 240;
	private static long lastNanos;
	private static float time;
	private static float lastDt = 0.016f;

	private static float glowLeft;
	private static float glowDur = 1f;
	private static float glowStrength;
	private static int glowColor = 0xFFC400;

	private static float flashA;
	private static int flashColor = 0xFFFFFF;
	private static long lastFlashNanos;

	private static float shakeAmp;
	private static float glitchLeft;
	private static float barsLeft;
	private static float barsDur = 1f;

	// session / combo
	private static double sessionTotal;
	private static double sessionDisplay;
	private static double sessionBest;
	private static int sessionCount;
	private static int combo;
	private static long lastPayNanos;
	private static float tickerPulse;

	// ------------------------------------------------------------------------------------------
	// public triggers
	// ------------------------------------------------------------------------------------------

	/** Money arrived. The bigger the number, the bigger the show. */
	public static synchronized void payment(double amount, String label) {
		Config c = Config.get();
		float inten = (float) c.intensity;
		int tier = tierOf(amount, c);

		long now = System.nanoTime();
		if (lastPayNanos != 0L && (now - lastPayNanos) < (long) (c.comboWindowSeconds * 1.0e9)) {
			combo++;
		} else {
			combo = 1;
		}
		lastPayNanos = now;
		float boost = inten * (1f + Math.min(combo - 1, 10) * 0.08f);

		sessionTotal += amount;
		sessionCount++;
		tickerPulse = 1f;
		boolean record = sessionCount > 1 && amount > sessionBest;
		if (amount > sessionBest) {
			sessionBest = amount;
		}

		float w = lastW;
		float h = lastH;
		float bx = w / 2f;
		float by = h * 0.22f;
		int[] pal = tier >= 4 ? RAINBOW : GOLD;

		glow(0xFFC400, 0.30f + tier * 0.07f, 1.3f + tier * 0.45f);
		if (tier >= 2) {
			shake((1.5f + tier * 1.4f) * boost);
		}
		if (tier >= 3) {
			flash(0xFFF2B0, Math.min(0.55f, 0.18f + (tier - 3) * 0.09f));
		}

		// party poppers from both bottom corners
		int pops = (int) ((10 + tier * 14) * boost);
		cannon(0f, h, -1.05f, pops, pal);
		cannon(w, h, -2.09f, pops, pal);
		if (tier >= 2) {
			confettiRain((int) ((14 + tier * 12) * boost), pal);
		}
		coinRain((int) ((6 + tier * 12) * boost));
		sparkBurst(bx, by, (int) ((16 + tier * 14) * boost), 90f, 260f + tier * 30f, pal, 0f);
		stars((int) ((3 + tier * 3) * boost), pal);

		int rings = 1 + tier / 2;
		for (int k = 0; k < rings; k++) {
			ring(bx, by, k * 0.12f, (0.22f + 0.07f * k) * Math.min(w, h) * (1f + tier * 0.12f),
				2f + tier / 3f, 0.9f, k % 2 == 0 ? 0xFFD700 : 0xFFFFFF, false, 1f, 0f);
		}
		if (tier >= 2) {
			beam(bx, by, 10 + tier * 2, 0.6f * Math.max(w, h), 1.4f + tier * 0.2f, 0.5f, 0xFFD54F);
		}
		if (tier >= 4) {
			int shows = tier - 3;
			for (int i = 0; i < shows; i++) {
				firework(rnd(w * 0.15f, w * 0.85f), rnd(h * 0.15f, h * 0.5f), 0.15f + i * 0.35f,
					RAINBOW[RNG.nextInt(RAINBOW.length)]);
			}
		}

		// banner (merges into the running one while payments keep coming = a live counter)
		Banner b = null;
		for (Banner it : BANNERS) {
			if (it.pay && it.age < it.life * 0.7f) {
				b = it;
			}
		}
		if (b == null) {
			b = new Banner();
			b.pay = true;
			b.mode = MODE_GOLD;
			b.life = 3.2f + tier * 0.35f;
			BANNERS.add(b);
			trimBanners();
		}
		b.value += amount;
		b.tier = tierOf(b.value, c);
		b.rainbow = b.tier >= 4;
		b.scale = Math.min(5.2f, 3.1f + b.tier * 0.3f);
		b.age = Math.min(b.age, 0.18f);
		b.life = Math.max(b.life, 3.0f + b.tier * 0.35f);
		b.sub = (record ? "NEW RECORD!  " : "") + TIER_LABELS[b.tier];
		b.sub2 = (combo > 1 ? "COMBO x" + combo + "   " : "") + label;

		paySounds(tier, combo);
	}

	/** Someone wants to teleport to you (or wants you to come to them). */
	public static synchronized void tpa(String who, boolean here) {
		Config c = Config.get();
		float boost = (float) c.intensity;
		float w = lastW;
		float h = lastH;
		float cx = w / 2f;
		float cy = h / 2f;

		glow(0x7C4DFF, 0.55f, 1.8f);
		if (c.flashes) {
			flash(0x80F0FF, 0.16f);
			glitchLeft = 0.5f;
		}
		shake(2.5f * boost);

		// vortex: particles spiral inward toward the middle of the screen
		int n = (int) (70 * boost);
		for (int i = 0; i < n; i++) {
			P p = add(PORTAL_P);
			p.cx = cx;
			p.cy = cy;
			p.orbitR = rnd(0.25f, 0.55f) * Math.min(w, h) + RNG.nextInt(30);
			p.orbitA = rnd(0f, TAU);
			p.orbitV = rnd(2.2f, 4.2f);
			p.shrink = rnd(60f, 140f);
			p.life = rnd(1.2f, 2.0f);
			p.delay = rnd(0f, 0.7f);
			p.color = pick(PORTAL);
			p.w = rnd(2f, 4f);
			p.seed = rnd(0f, TAU);
		}
		for (int k = 0; k < 3; k++) {
			Ring r = ring(cx, cy, k * 0.18f, (0.5f - k * 0.1f) * Math.min(w, h), 2f, 0.8f,
				k == 1 ? 0xE040FB : 0x00E5FF, true, 0.62f, k % 2 == 0 ? 1.6f : -2.1f);
			r.life = 1.6f;
		}
		beam(cx, cy, 14, 0.55f * Math.max(w, h), 1.5f, 0.28f, 0x7C4DFF);
		sparkBurst(cx, cy, (int) (40 * boost), 120f, 330f, PORTAL, 0.1f);

		Banner b = new Banner();
		b.mode = MODE_PORTAL;
		b.life = 3.6f;
		b.scale = 3.4f;
		b.main = "TELEPORT REQUEST";
		b.sub = here ? who + " wants YOU to come to them" : who + " wants to teleport to you";
		b.sub2 = "/tpaccept to accept";
		BANNERS.add(b);
		trimBanners();

		Sfx.play("entity.enderman.teleport", 1.0f, 0);
		Sfx.play("block.amethyst_block.chime", 1.6f, 90);
		Sfx.play("block.note_block.pling", 1.5f, 200);
		Sfx.play("block.note_block.pling", 2.0f, 320);
	}

	/** Items from one of your /orders were delivered. */
	public static synchronized void orderDelivered(String who, String qty, String item) {
		Config c = Config.get();
		float boost = (float) c.intensity;
		float w = lastW;
		float h = lastH;

		glow(0x00E676, 0.38f, 1.2f);
		shake(1.2f * boost);

		double q = Util.parseAmountText(qty);
		int blocks = (int) Math.min(34d, (9d + 4d * Math.log10(Math.max(1d, q))) * boost);
		for (int i = 0; i < blocks; i++) {
			P p = add(BLOCK);
			p.w = rnd(13f, 22f);
			p.h = p.w;
			p.x = rnd(w * 0.1f, w * 0.9f);
			p.y = -rnd(10f, 120f);
			p.vx = rnd(-30f, 30f);
			p.vy = rnd(60f, 160f);
			p.grav = 620f;
			p.floorY = h - rnd(10f, 38f);
			p.life = 3.2f;
			p.delay = rnd(0f, 0.9f);
			p.color = BLOCKS[RNG.nextInt(BLOCKS.length)];
			p.rot = rnd(-0.2f, 0.2f);
		}
		sparkBurst(w / 2f, h * 0.22f, (int) (30 * boost), 80f, 240f, EMERALD, 0f);
		ring(w / 2f, h * 0.22f, 0f, 0.3f * Math.min(w, h), 3f, 0.9f, 0x00E676, false, 1f, 0f);
		ring(w / 2f, h * 0.22f, 0.14f, 0.2f * Math.min(w, h), 2f, 0.8f, 0xB9F6CA, false, 1f, 0f);

		Banner b = new Banner();
		b.mode = MODE_EMERALD;
		b.life = 3.0f;
		b.scale = 3.3f;
		b.main = "ORDER DELIVERED";
		String what = (qty + " " + Util.shorten(item, 26)).trim();
		b.sub = "+" + what;
		b.sub2 = "from " + who;
		BANNERS.add(b);
		trimBanners();

		Sfx.play("entity.item.pickup", 1.0f, 0);
		Sfx.play("block.note_block.chime", 1.6f, 70);
		Sfx.play("entity.experience_orb.pickup", 1.3f, 150);
	}

	/** One of your orders is fully filled. */
	public static synchronized void orderComplete(String item) {
		Config c = Config.get();
		float boost = (float) c.intensity;
		float w = lastW;
		float h = lastH;
		float bx = w / 2f;
		float by = h * 0.22f;

		glow(0x00E676, 0.55f, 2.4f);
		shake(5f * boost);
		if (c.flashes) {
			flash(0xCFFFE0, 0.3f);
		}

		for (int i = 0; i < 5; i++) {
			firework(rnd(w * 0.12f, w * 0.88f), rnd(h * 0.12f, h * 0.55f), i * 0.22f,
				EMERALD[RNG.nextInt(EMERALD.length)]);
		}
		cannon(0f, h, -1.05f, (int) (50 * boost), EMERALD);
		cannon(w, h, -2.09f, (int) (50 * boost), EMERALD);
		confettiRain((int) (50 * boost), EMERALD);
		beam(bx, by, 16, 0.65f * Math.max(w, h), 2.0f, 0.5f, 0x69F0AE);
		for (int k = 0; k < 3; k++) {
			ring(bx, by, k * 0.14f, (0.28f + 0.08f * k) * Math.min(w, h), 3f, 0.9f,
				k % 2 == 0 ? 0x00E676 : 0xFFFFFF, false, 1f, 0f);
		}
		stars((int) (20 * boost), EMERALD);

		Banner b = new Banner();
		b.mode = MODE_EMERALD;
		b.life = 4.2f;
		b.scale = 4.2f;
		b.main = "ORDER COMPLETE!";
		b.sub = Util.shorten(item, 40);
		b.sub2 = "ready to collect in /orders";
		BANNERS.add(b);
		trimBanners();

		Sfx.play("ui.toast.challenge_complete", 1.0f, 0);
		Sfx.play("entity.firework_rocket.blast", 1.0f, 120);
		Sfx.play("entity.firework_rocket.twinkle", 1.0f, 260);
		Sfx.play("entity.player.levelup", 1.4f, 380);
	}

	/** Something important happened - red siren treatment. */
	public static synchronized void alert(String text) {
		Config c = Config.get();
		float boost = (float) c.intensity;
		float w = lastW;
		float h = lastH;

		glow(0xFF1744, 0.75f, 2.4f);
		shake(6f * boost);
		if (c.flashes) {
			flash(0xFF3030, 0.28f);
			glitchLeft = 0.4f;
		}
		barsLeft = 2.4f;
		barsDur = 2.4f;

		int n = (int) (60 * boost);
		for (int i = 0; i < n; i++) {
			P p = add(EMBER);
			p.x = rnd(0f, w);
			p.y = h + rnd(0f, 30f);
			p.vx = rnd(-20f, 20f);
			p.vy = -rnd(60f, 200f);
			p.life = rnd(1.4f, 2.6f);
			p.delay = rnd(0f, 0.8f);
			p.color = pick(DANGER);
			p.w = rnd(2f, 4f);
			p.seed = rnd(0f, TAU);
		}
		for (int k = 0; k < 3; k++) {
			ring(w / 2f, h * 0.22f, k * 0.2f, (0.3f + 0.08f * k) * Math.min(w, h), 3f, 0.9f, 0xFF1744, false, 1f, 0f);
		}
		sparkBurst(w / 2f, h * 0.22f, (int) (30 * boost), 100f, 280f, DANGER, 0f);

		Banner b = new Banner();
		b.mode = MODE_DANGER;
		b.life = 3.6f;
		b.scale = 4.2f;
		b.main = "!! ALERT !!";
		b.sub = Util.shorten(text, 64);
		BANNERS.add(b);
		trimBanners();

		Sfx.play("block.bell.use", 1.0f, 0);
		Sfx.play("block.bell.use", 0.8f, 260);
		Sfx.play("block.note_block.bell", 0.7f, 120);
		Sfx.play("block.anvil.land", 0.6f, 40);
		Sfx.play("block.bell.use", 1.0f, 520);
	}

	/** Zero the session counter and wipe everything on screen. */
	public static synchronized void resetAll() {
		PARTS.clear();
		RINGS.clear();
		BEAMS.clear();
		BANNERS.clear();
		glowLeft = 0f;
		flashA = 0f;
		shakeAmp = 0f;
		glitchLeft = 0f;
		barsLeft = 0f;
		sessionTotal = 0d;
		sessionDisplay = 0d;
		sessionBest = 0d;
		sessionCount = 0;
		combo = 0;
		lastPayNanos = 0L;
		Sfx.clear();
	}

	// ------------------------------------------------------------------------------------------
	// sounds
	// ------------------------------------------------------------------------------------------

	private static void paySounds(int tier, int combo) {
		switch (tier) {
			case 0 -> Sfx.play("entity.experience_orb.pickup", 1.5f, 0);
			case 1 -> {
				Sfx.play("entity.experience_orb.pickup", 1.3f, 0);
				Sfx.play("block.amethyst_block.chime", 1.6f, 70);
			}
			case 2 -> {
				Sfx.play("entity.player.levelup", 1.1f, 0);
				Sfx.play("block.amethyst_block.chime", 1.4f, 110);
				Sfx.play("entity.experience_orb.pickup", 1.8f, 160);
			}
			case 3 -> {
				Sfx.play("entity.player.levelup", 1.3f, 0);
				Sfx.play("ui.toast.challenge_complete", 1.1f, 120);
				Sfx.play("block.amethyst_block.chime", 1.8f, 200);
			}
			case 4 -> {
				Sfx.play("ui.toast.challenge_complete", 1.0f, 0);
				Sfx.play("entity.firework_rocket.blast", 1.0f, 90);
				Sfx.play("entity.firework_rocket.twinkle", 1.0f, 200);
				Sfx.play("entity.player.levelup", 1.5f, 300);
			}
			case 5 -> {
				Sfx.play("item.totem.use", 1.0f, 0);
				Sfx.play("entity.firework_rocket.blast", 1.0f, 100);
				Sfx.play("entity.firework_rocket.large_blast", 1.0f, 250);
				Sfx.play("entity.firework_rocket.twinkle", 1.0f, 350);
				Sfx.play("entity.player.levelup", 1.7f, 450);
			}
			default -> {
				Sfx.play("item.totem.use", 0.9f, 0);
				Sfx.play("block.beacon.activate", 1.5f, 40);
				Sfx.play("entity.firework_rocket.large_blast", 1.0f, 120);
				Sfx.play("ui.toast.challenge_complete", 1.0f, 250);
				Sfx.play("entity.firework_rocket.large_blast", 1.1f, 300);
				Sfx.play("entity.firework_rocket.large_blast", 1.2f, 480);
				Sfx.play("entity.player.levelup", 1.9f, 600);
			}
		}
		if (combo >= 2) {
			Sfx.play("block.note_block.pling", Math.min(2.0f, 0.7f + 0.12f * combo), 40);
		}
	}

	// ------------------------------------------------------------------------------------------
	// spawn helpers
	// ------------------------------------------------------------------------------------------

	private static float rnd(float a, float b) {
		return a + RNG.nextFloat() * (b - a);
	}

	private static int pick(int[] pal) {
		return pal[RNG.nextInt(pal.length)];
	}

	private static P add(int kind) {
		P p = new P();
		p.kind = kind;
		if (PARTS.size() < MAX_PARTICLES) {
			PARTS.add(p);
		}
		return p;
	}

	private static void trimBanners() {
		while (BANNERS.size() > 3) {
			BANNERS.remove(0);
		}
	}

	private static int tierOf(double amount, Config c) {
		int t = 0;
		for (double th : c.tierThresholds) {
			if (amount >= th) {
				t++;
			}
		}
		return Math.min(t, 6);
	}

	private static void glow(int color, float strength, float seconds) {
		glowColor = color;
		glowStrength = Math.max(glowStrength * (glowLeft > 0f ? 1f : 0f), strength);
		glowLeft = Math.max(glowLeft, seconds);
		glowDur = Math.max(glowLeft, 0.1f);
	}

	private static void shake(float amp) {
		if (!Config.get().screenShake) {
			return;
		}
		shakeAmp = Math.max(shakeAmp, Math.min(amp, 14f));
	}

	/** Full-screen flash, rate limited to ~3 per second so rapid events can never strobe. */
	private static void flash(int color, float alpha) {
		if (!Config.get().flashes) {
			return;
		}
		long now = System.nanoTime();
		if (now - lastFlashNanos < 350_000_000L) {
			return;
		}
		lastFlashNanos = now;
		flashColor = color;
		flashA = Math.max(flashA, alpha);
	}

	private static Ring ring(float x, float y, float delay, float maxR, float thick, float alpha, int color,
		boolean dashed, float squash, float spin) {
		Ring r = new Ring();
		r.x = x;
		r.y = y;
		r.age = -delay;
		r.life = 1.1f;
		r.maxR = maxR;
		r.thick = thick;
		r.alpha = alpha;
		r.color = color;
		r.dashed = dashed;
		r.squash = squash;
		r.spin = spin;
		RINGS.add(r);
		return r;
	}

	private static void beam(float x, float y, int count, float len, float life, float alpha, int color) {
		Beam b = new Beam();
		b.x = x;
		b.y = y;
		b.count = count;
		b.len = len;
		b.life = life;
		b.alpha = alpha;
		b.color = color;
		b.width = 9f;
		b.rot = rnd(0f, TAU);
		b.spin = rnd(0.25f, 0.45f);
		BEAMS.add(b);
	}

	private static void cannon(float x, float y, float angle, int n, int[] pal) {
		for (int i = 0; i < n; i++) {
			P p = add(CONFETTI);
			float a = angle + rnd(-0.45f, 0.45f);
			float sp = rnd(260f, 620f);
			p.x = x;
			p.y = y;
			p.vx = (float) Math.cos(a) * sp;
			p.vy = (float) Math.sin(a) * sp;
			p.grav = 380f;
			p.drag = 1.1f;
			p.w = rnd(3f, 6f);
			p.h = rnd(5f, 9f);
			p.vrot = rnd(-9f, 9f);
			p.rot = rnd(0f, TAU);
			p.life = rnd(2.2f, 3.8f);
			p.delay = rnd(0f, 0.25f);
			p.color = pick(pal);
			p.seed = rnd(0f, TAU);
		}
	}

	private static void confettiRain(int n, int[] pal) {
		for (int i = 0; i < n; i++) {
			P p = add(CONFETTI);
			p.x = rnd(0f, lastW);
			p.y = -rnd(5f, 50f);
			p.vx = rnd(-25f, 25f);
			p.vy = rnd(30f, 90f);
			p.grav = 60f;
			p.drag = 0.5f;
			p.w = rnd(3f, 6f);
			p.h = rnd(5f, 9f);
			p.vrot = rnd(-6f, 6f);
			p.rot = rnd(0f, TAU);
			p.life = rnd(3.5f, 5.2f);
			p.delay = rnd(0f, 1.2f);
			p.color = pick(pal);
			p.seed = rnd(0f, TAU);
		}
	}

	private static void coinRain(int n) {
		for (int i = 0; i < n; i++) {
			P p = add(COIN);
			p.x = rnd(8f, lastW - 8f);
			p.y = -rnd(8f, 60f);
			p.vx = rnd(-18f, 18f);
			p.vy = rnd(120f, 260f);
			p.grav = 520f;
			p.w = rnd(8f, 13f);
			p.h = p.w;
			p.floorY = lastH - rnd(6f, 26f);
			p.life = 3.6f;
			p.delay = rnd(0f, 1.3f);
			p.seed = rnd(0f, TAU);
		}
	}

	private static void sparkBurst(float x, float y, int n, float spMin, float spMax, int[] pal, float delay) {
		for (int i = 0; i < n; i++) {
			P p = add(SPARK);
			float a = rnd(0f, TAU);
			float sp = rnd(spMin, spMax);
			p.x = x;
			p.y = y;
			p.vx = (float) Math.cos(a) * sp;
			p.vy = (float) Math.sin(a) * sp;
			p.drag = 2.2f;
			p.grav = 160f;
			p.life = rnd(0.6f, 1.2f);
			p.delay = delay;
			p.color = pick(pal);
			p.w = rnd(2f, 3.5f);
		}
	}

	private static void stars(int n, int[] pal) {
		for (int i = 0; i < n; i++) {
			P p = add(STAR);
			p.x = rnd(lastW * 0.15f, lastW * 0.85f);
			p.y = rnd(lastH * 0.08f, lastH * 0.5f);
			p.w = rnd(5f, 14f);
			p.life = rnd(0.5f, 0.95f);
			p.delay = rnd(0f, 0.9f);
			p.color = pick(pal);
			p.seed = rnd(0f, TAU);
		}
	}

	private static void firework(float x, float y, float delay, int color) {
		int n = 40;
		for (int i = 0; i < n; i++) {
			P p = add(SPARK);
			float a = (float) i / n * TAU + rnd(-0.1f, 0.1f);
			float sp = rnd(110f, 230f);
			p.x = x;
			p.y = y;
			p.vx = (float) Math.cos(a) * sp;
			p.vy = (float) Math.sin(a) * sp;
			p.drag = 1.6f;
			p.grav = 90f;
			p.life = rnd(0.9f, 1.5f);
			p.delay = delay;
			p.color = RNG.nextInt(4) == 0 ? 0xFFFFFF : color;
			p.w = rnd(2f, 3.5f);
		}
		P flare = add(STAR);
		flare.x = x;
		flare.y = y;
		flare.w = 22f;
		flare.life = 0.5f;
		flare.delay = delay;
		flare.color = 0xFFFFFF;
	}

	// ------------------------------------------------------------------------------------------
	// per-frame update
	// ------------------------------------------------------------------------------------------

	private static void update(float dt) {
		time += dt;
		lastDt = dt;
		float w = lastW;
		float h = lastH;

		for (int i = PARTS.size() - 1; i >= 0; i--) {
			P p = PARTS.get(i);
			if (p.delay > 0f) {
				p.delay -= dt;
				continue;
			}
			p.age += dt;
			if (p.age >= p.life) {
				PARTS.remove(i);
				continue;
			}
			switch (p.kind) {
				case CONFETTI -> {
					float dr = (float) Math.exp(-p.drag * dt);
					p.vx *= dr;
					p.vy = p.vy * dr + p.grav * dt;
					if (p.vy > 170f) {
						p.vy = 170f;
					}
					p.vx += (float) Math.sin(p.age * 7f + p.seed) * 50f * dt;
					p.x += p.vx * dt;
					p.y += p.vy * dt;
					p.rot += p.vrot * dt;
				}
				case COIN, BLOCK -> {
					p.vy += p.grav * dt;
					p.x += p.vx * dt;
					p.y += p.vy * dt;
					if (p.y > p.floorY && p.vy > 0f) {
						p.y = p.floorY;
						p.vy *= p.kind == BLOCK ? -0.35f : -0.45f;
						p.vx *= 0.6f;
						p.bounces++;
						if (p.bounces > 2 || Math.abs(p.vy) < 25f) {
							p.vy = 0f;
							p.vx = 0f;
							p.grav = 0f;
						}
					}
				}
				case SPARK -> {
					float dr = (float) Math.exp(-p.drag * dt);
					p.vx *= dr;
					p.vy = p.vy * dr + p.grav * dt;
					p.x += p.vx * dt;
					p.y += p.vy * dt;
				}
				case PORTAL_P -> {
					p.orbitR = Math.max(6f, p.orbitR - p.shrink * dt);
					p.orbitA += p.orbitV * dt;
					p.x = p.cx + (float) Math.cos(p.orbitA) * p.orbitR;
					p.y = p.cy + (float) Math.sin(p.orbitA) * p.orbitR * 0.62f;
				}
				case EMBER -> {
					p.x += (p.vx + (float) Math.sin(p.age * 3f + p.seed) * 25f) * dt;
					p.y += p.vy * dt;
				}
				default -> { }
			}
		}

		for (int i = RINGS.size() - 1; i >= 0; i--) {
			Ring r = RINGS.get(i);
			r.age += dt;
			if (r.age >= r.life) {
				RINGS.remove(i);
			}
		}
		for (int i = BEAMS.size() - 1; i >= 0; i--) {
			Beam b = BEAMS.get(i);
			b.age += dt;
			if (b.age >= b.life) {
				BEAMS.remove(i);
			}
		}
		for (int i = BANNERS.size() - 1; i >= 0; i--) {
			Banner b = BANNERS.get(i);
			b.age += dt;
			if (b.pay) {
				b.shown += (b.value - b.shown) * Math.min(1f, dt * 7f);
				if (Math.abs(b.value - b.shown) < 0.5d) {
					b.shown = b.value;
				}
			}
			if (b.age >= b.life) {
				BANNERS.remove(i);
			}
		}

		glowLeft = Math.max(0f, glowLeft - dt);
		if (glowLeft <= 0f) {
			glowStrength = 0f;
		}
		flashA = Math.max(0f, flashA - dt * 2.6f);
		glitchLeft = Math.max(0f, glitchLeft - dt);
		barsLeft = Math.max(0f, barsLeft - dt);
		shakeAmp *= (float) Math.exp(-dt * 4.5f);
		if (shakeAmp < 0.05f) {
			shakeAmp = 0f;
		}
		tickerPulse = Math.max(0f, tickerPulse - dt * 3.5f);
		sessionDisplay += (sessionTotal - sessionDisplay) * Math.min(1f, dt * 6f);
		if (Math.abs(sessionTotal - sessionDisplay) < 0.5d) {
			sessionDisplay = sessionTotal;
		}
		if (combo > 0 && lastPayNanos != 0L
			&& (System.nanoTime() - lastPayNanos) > (long) (Config.get().comboWindowSeconds * 1.0e9)) {
			combo = 0;
		}
		// keep floors correct if the window was resized mid-effect
		if (w <= 0 || h <= 0) {
			lastW = 427;
			lastH = 240;
		}
	}

	private static boolean active() {
		return !PARTS.isEmpty() || !RINGS.isEmpty() || !BEAMS.isEmpty() || !BANNERS.isEmpty()
			|| glowLeft > 0f || flashA > 0.01f || glitchLeft > 0f || barsLeft > 0f
			|| (sessionCount > 0 && Config.get().showSessionTicker);
	}

	// ------------------------------------------------------------------------------------------
	// rendering
	// ------------------------------------------------------------------------------------------

	/** Called once per frame (from the HUD, or from the open screen). Updates, then draws. */
	public static synchronized void render(GuiGraphicsExtractor g) {
		int w = g.guiWidth();
		int h = g.guiHeight();
		lastW = w;
		lastH = h;

		long now = System.nanoTime();
		float dt = lastNanos == 0L ? 0f : (now - lastNanos) / 1.0e9f;
		lastNanos = now;
		if (dt > 0.05f) {
			dt = 0.05f;
		}
		if (dt < 0f) {
			dt = 0f;
		}
		update(dt);
		Sfx.update();

		if (!Config.get().enabled || !active()) {
			return;
		}

		Font font = Minecraft.getInstance().font;
		Matrix3x2fStack pose = g.pose();

		drawGlow(g, w, h);

		float ox = 0f;
		float oy = 0f;
		if (shakeAmp > 0.1f) {
			ox = (float) Math.sin(time * 71f) * shakeAmp;
			oy = (float) Math.cos(time * 83f) * shakeAmp;
		}
		pose.pushMatrix();
		pose.translate(ox, oy);
		drawBeams(g, pose);
		drawRings(g);
		drawParticles(g, pose);
		drawBars(g, w);
		drawBanners(g, font, w, h);
		pose.popMatrix();

		drawGlitch(g, w, h);
		drawTicker(g, font);
		if (flashA > 0.01f) {
			g.fill(0, 0, w, h, withAlpha(flashColor, flashA));
		}
	}

	private static void drawGlow(GuiGraphicsExtractor g, int w, int h) {
		if (glowLeft <= 0f) {
			return;
		}
		float k = glowLeft / glowDur;
		float a = glowStrength * k * (0.8f + 0.2f * (float) Math.sin(time * 12f));
		int depth = (int) (Math.min(w, h) * 0.16f);
		int steps = 14;
		int stepPx = Math.max(1, depth / steps);
		for (int i = 0; i < steps; i++) {
			float f = 1f - i / (float) steps;
			int col = withAlpha(glowColor, a * f * f * 0.85f);
			int o = i * stepPx;
			g.fill(0, o, w, o + stepPx, col);
			g.fill(0, h - o - stepPx, w, h - o, col);
			g.fill(o, 0, o + stepPx, h, col);
			g.fill(w - o - stepPx, 0, w - o, h, col);
		}
	}

	private static void drawBeams(GuiGraphicsExtractor g, Matrix3x2fStack pose) {
		for (Beam b : BEAMS) {
			float t = b.age / b.life;
			float a = (1f - t) * (1f - t) * b.alpha * clamp01(b.age * 8f);
			if (a < 0.01f) {
				continue;
			}
			for (int i = 0; i < b.count; i++) {
				float ang = b.rot + b.age * b.spin + i * (TAU / b.count);
				float wd = b.width * (0.6f + 0.4f * (float) Math.sin(time * 6f + i * 1.7f));
				pose.pushMatrix();
				pose.translate(b.x, b.y);
				pose.rotate(ang);
				int steps = 6;
				for (int s = 0; s < steps; s++) {
					float f = 1f - s / (float) steps;
					int x0 = (int) (b.len * s / steps);
					int x1 = (int) (b.len * (s + 1) / steps);
					int hw = Math.max(1, (int) (wd * 0.5f * f));
					g.fill(x0, -hw, x1, hw, withAlpha(b.color, a * f * 0.55f));
				}
				pose.popMatrix();
			}
		}
	}

	private static void drawRings(GuiGraphicsExtractor g) {
		for (Ring r : RINGS) {
			if (r.age < 0f) {
				continue;
			}
			float t = r.age / r.life;
			float rad = r.maxR * easeOutCubic(t);
			float a = (1f - t) * (1f - t) * r.alpha;
			if (a < 0.01f) {
				continue;
			}
			int col = withAlpha(r.color, a);
			int n = Math.min(220, Math.max(28, (int) (rad * 0.7f)));
			int th = Math.max(1, Math.round(r.thick * (1f - t * 0.6f)));
			for (int i = 0; i < n; i++) {
				if (r.dashed && (i % 4) < 2) {
					continue;
				}
				double ang = i * (double) TAU / n + r.spin * r.age;
				int px = (int) (r.x + Math.cos(ang) * rad);
				int py = (int) (r.y + Math.sin(ang) * rad * r.squash);
				g.fill(px, py, px + th, py + th, col);
			}
		}
	}

	private static void drawParticles(GuiGraphicsExtractor g, Matrix3x2fStack pose) {
		for (P p : PARTS) {
			if (p.delay > 0f) {
				continue;
			}
			float fade = clamp01(Math.min((p.life - p.age) / 0.5f, 1f));
			switch (p.kind) {
				case CONFETTI -> drawConfetti(g, pose, p, fade);
				case COIN -> drawCoin(g, p, fade);
				case SPARK -> drawSpark(g, p, fade);
				case STAR -> drawStar(g, pose, p);
				case BLOCK -> drawBlock(g, pose, p, fade);
				case PORTAL_P -> drawPortalDot(g, p, fade);
				case EMBER -> drawEmber(g, p, fade);
				default -> { }
			}
		}
	}

	private static void drawConfetti(GuiGraphicsExtractor g, Matrix3x2fStack pose, P p, float fade) {
		float hh = p.h * Math.abs((float) Math.cos(p.age * 9f + p.seed));
		if (hh < 0.8f) {
			hh = 0.8f;
		}
		int hw = Math.max(1, Math.round(p.w / 2f));
		int hy = Math.max(1, Math.round(hh / 2f));
		pose.pushMatrix();
		pose.translate(p.x, p.y);
		pose.rotate(p.rot);
		g.fill(-hw, -hy, hw, hy, withAlpha(p.color, fade));
		pose.popMatrix();
	}

	private static void drawCoin(GuiGraphicsExtractor g, P p, float fade) {
		float cw = Math.max(1.5f, p.w * Math.abs((float) Math.cos(p.age * 10f + p.seed)));
		int x0 = Math.round(p.x - cw / 2f);
		int x1 = Math.round(p.x + cw / 2f);
		int y0 = Math.round(p.y - p.h / 2f);
		int y1 = Math.round(p.y + p.h / 2f);
		g.fill(x0, y0, x1, y1, withAlpha(0xB8860B, fade));
		if (x1 - x0 > 3) {
			g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, withAlpha(0xFFD700, fade));
			g.fill(x0 + 1, y0 + 1, x0 + 1 + Math.max(1, (x1 - x0) / 3), y0 + 1 + Math.max(1, (y1 - y0) / 3),
				withAlpha(0xFFF59D, fade));
		}
	}

	private static void drawSpark(GuiGraphicsExtractor g, P p, float fade) {
		int s = Math.max(1, Math.round(p.w));
		int gl = s + 3;
		g.fill(Math.round(p.x - gl / 2f), Math.round(p.y - gl / 2f), Math.round(p.x + gl / 2f),
			Math.round(p.y + gl / 2f), withAlpha(p.color, fade * 0.18f));
		for (int k = 2; k >= 1; k--) {
			float tx = p.x - p.vx * 0.012f * k;
			float ty = p.y - p.vy * 0.012f * k;
			g.fill(Math.round(tx), Math.round(ty), Math.round(tx) + s, Math.round(ty) + s,
				withAlpha(p.color, fade * (0.5f - k * 0.15f)));
		}
		g.fill(Math.round(p.x), Math.round(p.y), Math.round(p.x) + s, Math.round(p.y) + s, withAlpha(p.color, fade));
	}

	private static void drawStar(GuiGraphicsExtractor g, Matrix3x2fStack pose, P p) {
		float t = p.age / p.life;
		float s = p.w * (float) Math.sin(Math.PI * t);
		if (s < 1f) {
			return;
		}
		float a = clamp01((float) Math.sin(Math.PI * t) * 1.3f);
		int arm = Math.max(1, Math.round(s));
		pose.pushMatrix();
		pose.translate(p.x, p.y);
		pose.rotate(p.age * 1.5f + p.seed);
		g.fill(-arm, -1, arm, 1, withAlpha(p.color, a));
		g.fill(-1, -arm, 1, arm, withAlpha(p.color, a));
		int half = Math.max(1, arm / 3);
		g.fill(-half, -half, half, half, withAlpha(0xFFFFFF, a));
		pose.popMatrix();
	}

	private static void drawBlock(GuiGraphicsExtractor g, Matrix3x2fStack pose, P p, float fade) {
		int s = Math.round(p.w);
		int half = s / 2;
		pose.pushMatrix();
		pose.translate(p.x, p.y);
		pose.rotate(p.rot);
		g.fill(-half, -half, half, half, withAlpha(0x151515, fade));
		g.fill(-half + 1, -half + 1, half - 1, half - 1, withAlpha(p.color, fade));
		g.fill(-half + 1, -half + 1, half - 1, -half + 1 + Math.max(1, s / 4),
			withAlpha(lerpColor(p.color, 0xFFFFFF, 0.35f), fade));
		g.fill(half - 1 - Math.max(1, s / 5), -half + 1, half - 1, half - 1,
			withAlpha(lerpColor(p.color, 0x000000, 0.3f), fade));
		pose.popMatrix();
	}

	private static void drawPortalDot(GuiGraphicsExtractor g, P p, float fade) {
		int s = Math.max(1, Math.round(p.w));
		g.fill(Math.round(p.x) - 2, Math.round(p.y) - 2, Math.round(p.x) + s + 2, Math.round(p.y) + s + 2,
			withAlpha(p.color, fade * 0.18f));
		float tx = p.cx + (float) Math.cos(p.orbitA - 0.25f) * (p.orbitR + 5f);
		float ty = p.cy + (float) Math.sin(p.orbitA - 0.25f) * (p.orbitR + 5f) * 0.62f;
		g.fill(Math.round(tx), Math.round(ty), Math.round(tx) + s, Math.round(ty) + s, withAlpha(p.color, fade * 0.45f));
		g.fill(Math.round(p.x), Math.round(p.y), Math.round(p.x) + s, Math.round(p.y) + s, withAlpha(p.color, fade));
	}

	private static void drawEmber(GuiGraphicsExtractor g, P p, float fade) {
		int s = Math.max(1, Math.round(p.w * (0.6f + 0.4f * (float) Math.sin(p.age * 12f + p.seed))));
		g.fill(Math.round(p.x) - 1, Math.round(p.y) - 1, Math.round(p.x) + s + 1, Math.round(p.y) + s + 1,
			withAlpha(p.color, fade * 0.2f));
		g.fill(Math.round(p.x), Math.round(p.y), Math.round(p.x) + s, Math.round(p.y) + s, withAlpha(p.color, fade));
	}

	/** Yellow / black hazard tape sliding along the top and bottom edges during alerts. */
	private static void drawBars(GuiGraphicsExtractor g, int w) {
		if (barsLeft <= 0f) {
			return;
		}
		float k = barsLeft / barsDur;
		float a = Math.min(1f, k * 3f) * clamp01((barsDur - barsLeft) * 6f);
		int stripe = 12;
		int bar = 9;
		int off = (int) ((time * 70f) % (stripe * 2));
		int h = lastH;
		for (int x = -stripe * 2 + off; x < w + stripe; x += stripe * 2) {
			g.fill(x, 0, x + stripe, bar, withAlpha(0xFFD600, a * 0.9f));
			g.fill(x + stripe, 0, x + stripe * 2, bar, withAlpha(0x101010, a * 0.9f));
			int xb = w - x - stripe * 2;
			g.fill(xb, h - bar, xb + stripe, h, withAlpha(0xFFD600, a * 0.9f));
			g.fill(xb + stripe, h - bar, xb + stripe * 2, h, withAlpha(0x101010, a * 0.9f));
		}
	}

	/** A short burst of horizontal glitch slices. Deliberately 10 Hz and low alpha (not a strobe). */
	private static void drawGlitch(GuiGraphicsExtractor g, int w, int h) {
		if (glitchLeft <= 0f || !Config.get().flashes) {
			return;
		}
		Random r = new Random((long) (time * 10f));
		float a = clamp01(glitchLeft / 0.4f) * 0.22f;
		for (int i = 0; i < 9; i++) {
			int y = r.nextInt(Math.max(1, h));
			int bh = 2 + r.nextInt(9);
			int shift = r.nextInt(25) - 12;
			g.fill(shift, y, w + shift, y + bh, withAlpha(i % 2 == 0 ? 0x00E5FF : 0xFF2BD6, a));
		}
	}

	// ---------- banners ----------

	private static void drawBanners(GuiGraphicsExtractor g, Font font, int w, int h) {
		int idx = 0;
		for (Banner b : BANNERS) {
			float t = b.age;
			float pop = easeOutBack(t / 0.35f);
			float outro = clamp01((b.life - t) / 0.55f);
			float alpha = outro * clamp01(t / 0.08f);
			float slide = (1f - outro) * -18f;
			float wob = (float) (Math.sin(t * 16f) * 0.05f * Math.exp(-t * 4.0f));
			float cx = w / 2f;
			float cy = h * 0.22f + idx * 62f + slide;

			String main = b.pay ? "+$" + Util.formatMoney(b.shown) : b.main;
			float s = b.scale * pop;
			float maxS = (w * 0.9f) / Math.max(1, font.width(main));
			if (s > maxS) {
				s = maxS;
			}
			if (s > 0.2f) {
				bigText(g, font, main, cx, cy, s, wob, alpha, b.mode, b.rainbow, time);
				shine(g, font, main, cx, cy, s, b.age, alpha);
			}
			float y1 = cy + 4f * s + 10f;
			if (!b.sub.isEmpty()) {
				float ss = Math.min(1.6f, (w * 0.92f) / Math.max(1, font.width(b.sub)));
				bigText(g, font, b.sub, cx, y1, ss * clamp01(pop), 0f, alpha, b.mode, false, time);
			}
			if (!b.sub2.isEmpty()) {
				float ss = Math.min(1.1f, (w * 0.92f) / Math.max(1, font.width(b.sub2)));
				bigText(g, font, b.sub2, cx, y1 + 14f, ss * clamp01(pop), 0f, alpha * 0.85f, MODE_GOLD, false, time * 0.5f);
			}
			idx++;
		}
	}

	private static void bigText(GuiGraphicsExtractor g, Font font, String s, float cx, float cy, float scale, float rot,
		float alpha, int mode, boolean rainbow, float phase) {
		// Text with (near) zero alpha is drawn fully opaque by the game, so never draw faint text.
		if (alpha < 0.06f || s.isEmpty()) {
			return;
		}
		Matrix3x2fStack pose = g.pose();
		int tw = font.width(s);
		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.rotate(rot);
		pose.scale(scale, scale);
		int x = -tw / 2;
		int y = -4;
		int dark = withAlpha(0x000000, alpha * 0.85f);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				if (dx != 0 || dy != 0) {
					g.text(font, s, x + dx, y + dy, dark, false);
				}
			}
		}
		int px = x;
		int n = s.length();
		for (int i = 0; i < n; i++) {
			String ch = s.substring(i, i + 1);
			g.text(font, ch, px, y, withAlpha(themeColor(mode, rainbow, phase, i), alpha), true);
			px += font.width(ch);
		}
		pose.popMatrix();
	}

	private static int themeColor(int mode, boolean rainbow, float phase, int i) {
		if (rainbow) {
			return Util.hsv(phase * 0.35f + i * 0.06f, 0.75f, 1f);
		}
		float k = 0.5f + 0.5f * (float) Math.sin(phase * 4f - i * 0.5f);
		return switch (mode) {
			case MODE_PORTAL -> lerpColor(0x00E5FF, 0xE040FB, k);
			case MODE_EMERALD -> lerpColor(0x00E676, 0xB9F6CA, k);
			case MODE_DANGER -> lerpColor(0xFF1744, 0xFFAB40, k);
			default -> lerpColor(0xFFB300, 0xFFF59D, k);
		};
	}

	/** A diagonal white glint that sweeps across the headline. */
	private static void shine(GuiGraphicsExtractor g, Font font, String s, float cx, float cy, float scale, float age,
		float alpha) {
		float sweep = (age * 1.1f) % 2.2f;
		if (sweep > 1f || age > 2.6f || alpha < 0.1f) {
			return;
		}
		float half = font.width(s) * scale / 2f;
		float tx = cx - half + sweep * half * 2f;
		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(tx, cy);
		pose.rotate(0.35f);
		int hh = Math.max(4, (int) (6f * scale));
		g.fill(-3, -hh, 3, hh, withAlpha(0xFFFFFF, 0.3f * alpha));
		g.fill(-1, -hh, 1, hh, withAlpha(0xFFFFFF, 0.45f * alpha));
		pose.popMatrix();
	}

	// ---------- session ticker ----------

	private static void drawTicker(GuiGraphicsExtractor g, Font font) {
		if (!Config.get().showSessionTicker || sessionCount == 0) {
			return;
		}
		String value = "+$" + Util.formatMoney(sessionDisplay);
		float vs = 1.35f + 0.3f * tickerPulse;
		String meta = sessionCount + (sessionCount == 1 ? " payment" : " payments")
			+ (combo > 1 ? "  |  COMBO x" + combo : "");
		int panelW = Math.max(112, (int) (font.width(value) * 1.65f) + 16);
		panelW = Math.max(panelW, font.width(meta) + 14);
		int panelH = 36;
		int x = 6;
		int y = 6;
		float pulse = 0.55f + 0.45f * (float) Math.sin(time * 5f);
		g.fill(x, y, x + panelW, y + panelH, 0xB0101014);
		int border = withAlpha(combo > 1 ? 0xFF6D00 : 0xFFC400, 0.55f + 0.35f * pulse + tickerPulse * 0.3f);
		g.fill(x, y, x + panelW, y + 1, border);
		g.fill(x, y + panelH - 1, x + panelW, y + panelH, border);
		g.fill(x, y + 1, x + 1, y + panelH - 1, border);
		g.fill(x + panelW - 1, y + 1, x + panelW, y + panelH - 1, border);
		g.text(font, "SESSION EARNINGS", x + 6, y + 4, 0xFFAAAAAA, false);

		Matrix3x2fStack pose = g.pose();
		pose.pushMatrix();
		pose.translate(x + 6, y + 14);
		pose.scale(vs, vs);
		g.text(font, value, 0, 0, lerpColor(0xFFC400, 0xFFFFFF, tickerPulse) | 0xFF000000, true);
		pose.popMatrix();

		g.text(font, meta, x + 6, y + panelH - 11, combo > 1 ? 0xFFFFAB40 : 0xFFBBBBBB, false);
	}

	/** Used by /dopamine test and the README. */
	public static String describeTier(double amount) {
		int t = tierOf(amount, Config.get());
		return String.format(Locale.ROOT, "tier %d (%s)", t, TIER_LABELS[t]);
	}
}
