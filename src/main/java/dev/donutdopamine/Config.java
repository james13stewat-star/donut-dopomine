package dev.donutdopamine;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/**
 * All settings. Lives in  .minecraft/config/donut-dopamine.json  and is rewritten on every launch
 * so new options show up automatically. Edit it, then run /dopamine reload.
 */
public final class Config {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static Config instance = new Config();

	// ---------- master ----------
	public boolean enabled = true;
	/** Global effect strength. 0.5 = calmer, 2.0 = absolute chaos. */
	public double intensity = 1.0;

	// ---------- what triggers effects ----------
	public boolean payments = true;
	public boolean tpRequests = true;
	public boolean orders = true;
	public boolean alerts = true;

	// ---------- which kinds of money count as "getting paid" ----------
	/** "Steve paid you $25M" and "You were paid $60K by Steve". */
	public boolean payFromPlayers = true;
	/** "Steve bought your Mace for $7.7M" (auction house sales). */
	public boolean payFromSales = true;
	/** "You earned $345K from auction". */
	public boolean payFromAuction = true;
	/** "+$17.8M for killing Steve". */
	public boolean payFromKills = true;
	/** The bare "$ 63.7K" line you get from /sell. */
	public boolean payFromSell = true;
	/** /sell lines below this are ignored so selling a stack of dirt does not fire fireworks. */
	public double minSellPayout = 1000;
	public double minPayment = 0;

	// ---------- feel ----------
	public boolean sounds = true;
	/** Screen shake on big events. Turn off if it bothers you. */
	public boolean screenShake = true;
	/** Full-screen flashes and glitch bars. Turn off for a photosensitivity-safe mode. */
	public boolean flashes = true;
	/** The little "session earnings" counter in the top-left corner. */
	public boolean showSessionTicker = true;
	/** Payments closer together than this many seconds build a combo. */
	public double comboWindowSeconds = 8.0;
	/** 6 numbers: the $ amounts where a payment moves up a tier (small -> LEGENDARY). */
	public double[] tierThresholds = {10_000, 100_000, 1_000_000, 10_000_000, 100_000_000, 1_000_000_000};

	// ---------- pattern matching (regex, matched against the plain text of each chat line) ----------
	/** Group 1 must be the player's name. If your real TPA message looks different, add a pattern here. */
	public List<String> tpaPatterns = new ArrayList<>(List.of(
		"^\\W{0,4}?(\\.?[A-Za-z0-9_]{3,17}) (?:has )?requested (?:to teleport to you|that you teleport to them|you to teleport to them)",
		"^\\W{0,4}?(\\.?[A-Za-z0-9_]{3,17}) (?:is )?(?:requesting|wants) (?:to teleport to you|you to teleport to them|that you teleport to them)",
		"^\\W{0,4}?(\\.?[A-Za-z0-9_]{3,17}) (?:has )?sent you a (?:tpa|tpahere|teleport)(?: here)? request",
		"(?i)^\\W{0,4}?(?:tpa|tpahere|teleport) request from (\\.?[A-Za-z0-9_]{3,17})",
		"(?i)^\\W{0,4}?(\\.?[A-Za-z0-9_]{3,17})\\b.*\\btpaccept\\b"
	));
	/** Any line matching one of these fires the red ALERT effect (matched anywhere in the line). */
	public List<String> alertPatterns = new ArrayList<>(List.of(
		"(?i)added \\$\\s?[\\d,.]+\\s?[kmbt]? to your bounty"
	));
	/** Fire an ALERT when someone says your username in chat. Off by default (can be spammy). */
	public boolean mentionAlert = false;

	public static Config get() {
		return instance;
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("donut-dopamine.json");
	}

	public static void load() {
		Config loaded = null;
		Path p = path();
		if (Files.exists(p)) {
			try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
				loaded = GSON.fromJson(r, Config.class);
			} catch (Exception e) {
				DonutDopamineClient.LOGGER.warn("Could not read {} - using defaults. ({})", p, e.toString());
			}
		}
		instance = loaded != null ? loaded : new Config();
		instance.sanitize();
		save();
		Triggers.recompile();
	}

	public static void save() {
		Path p = path();
		try {
			Files.createDirectories(p.getParent());
			try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
				GSON.toJson(instance, w);
			}
		} catch (IOException e) {
			DonutDopamineClient.LOGGER.warn("Could not write {} ({})", p, e.toString());
		}
	}

	private void sanitize() {
		if (intensity < 0.1 || Double.isNaN(intensity)) {
			intensity = 0.1;
		}
		if (intensity > 3.0) {
			intensity = 3.0;
		}
		if (comboWindowSeconds < 1.0) {
			comboWindowSeconds = 1.0;
		}
		if (tierThresholds == null || tierThresholds.length != 6) {
			tierThresholds = new double[] {10_000, 100_000, 1_000_000, 10_000_000, 100_000_000, 1_000_000_000};
		}
		if (tpaPatterns == null) {
			tpaPatterns = new ArrayList<>();
		}
		if (alertPatterns == null) {
			alertPatterns = new ArrayList<>();
		}
	}
}
