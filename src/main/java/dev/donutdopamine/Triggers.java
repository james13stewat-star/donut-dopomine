package dev.donutdopamine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import net.minecraft.client.Minecraft;

/**
 * Turns incoming chat lines into effects.
 *
 * The built-in money / order patterns are based on DonutSMP chat lines other players have logged, e.g.
 *   Steve paid you $ 25M            You were paid $ 60K by Steve        Steve bought your Mace for $7.7M
 *   You earned $345K from auction   +$17.8M for killing Steve           $ 63.7K   (from /sell)
 *   Steve delivered you 2 Diamond Boots        Your Emerald order is complete!
 * Every pattern is anchored to the START of the line, so another player typing "x paid you $1B" in public
 * chat (which always starts with their rank / name) cannot fake an effect.
 */
public final class Triggers {
	private Triggers() {}

	public enum Source { GAME, OVERLAY, CHAT, TITLE, TEST }

	// ---------- building blocks ----------
	/** Up to 4 junk characters at the start of the line (notification glyphs etc.). */
	private static final String LEAD = "^\\W{0,4}?";
	private static final String NAME = "(\\.?[A-Za-z0-9_]{3,17})";
	/** "$25M", "$ 25M", "$ 1,500", "$7.7M" -> groups: number, suffix. */
	private static final String AMT = "\\$\\s?([\\d,]+(?:\\.\\d+)?)\\s?([kKmMbBtT]?)(?![A-Za-z0-9])";

	// ---------- money ----------
	private static final Pattern P_PAID_YOU = Pattern.compile(LEAD + NAME + " paid you " + AMT);
	private static final Pattern P_WAS_PAID = Pattern.compile(LEAD + "You were paid " + AMT + " by " + NAME);
	private static final Pattern P_SOLD = Pattern.compile(LEAD + NAME + " bought your (.+?) for " + AMT);
	private static final Pattern P_AUCTION = Pattern.compile(LEAD + "You earned " + AMT + " from auction");
	private static final Pattern P_KILL = Pattern.compile(LEAD + "\\+" + AMT + " for killing " + NAME);
	private static final Pattern P_SELL = Pattern.compile(LEAD + "\\$ ([\\d,]+(?:\\.\\d+)?)\\s?([kKmMbBtT]?)\\s*$");

	// ---------- orders ----------
	private static final Pattern P_DELIVERED = Pattern.compile(
		LEAD + "(\\.?[A-Za-z0-9_]{3,17}|Players) delivered you ([\\d,.]+[kKmMbB]?)(?: (.+?))?(?: while you were away)?\\s*$");
	private static final Pattern P_COMPLETE = Pattern.compile(LEAD + "Your (.+?) order is complete!?");

	// ---------- teleport ----------
	/** Lines about requests YOU sent are not incoming requests. */
	private static final Pattern TPA_IGNORE = Pattern.compile("(?i)^\\W{0,4}?(?:You |Teleport request sent|Request sent)");
	private static final Pattern TPA_HERE = Pattern.compile("(?i)(teleport to them|you to teleport|tpahere)");

	// ---------- runtime state ----------
	private static List<Pattern> tpa = new ArrayList<>();
	private static List<Pattern> alert = new ArrayList<>();
	private static final Map<String, Long> SEEN = new HashMap<>();
	private static final ArrayDeque<String> RECENT = new ArrayDeque<>();
	private static final int RECENT_MAX = 60;

	/** Re-reads the regex lists from the config. Bad patterns are skipped (and logged), never fatal. */
	public static synchronized void recompile() {
		tpa = compile(Config.get().tpaPatterns, "tpaPatterns");
		alert = compile(Config.get().alertPatterns, "alertPatterns");
	}

	private static List<Pattern> compile(List<String> src, String label) {
		List<Pattern> out = new ArrayList<>();
		if (src == null) {
			return out;
		}
		for (String s : src) {
			try {
				out.add(Pattern.compile(s));
			} catch (PatternSyntaxException e) {
				DonutDopamineClient.LOGGER.warn("Ignoring bad regex in {}: {} ({})", label, s, e.getDescription());
			}
		}
		return out;
	}

	public static synchronized List<String> recentLines() {
		return new ArrayList<>(RECENT);
	}

	/**
	 * Feed one line of text in. Returns true if it triggered (or was recognised as) an effect.
	 */
	public static synchronized boolean onMessage(String raw, Source src) {
		Config c = Config.get();
		if (!c.enabled || raw == null) {
			return false;
		}
		String line = raw.replace('\u00A0', ' ').trim();
		if (line.isEmpty()) {
			return false;
		}

		if (src != Source.TEST) {
			long now = System.currentTimeMillis();
			Long prev = SEEN.get(line);
			// The same line arriving twice (chat + action bar copy) should only fire once. Action-bar
			// text that is re-sent every tick keeps refreshing its own timer, so it also fires once.
			long window = src == Source.OVERLAY ? 4000L : 600L;
			if (prev != null && now - prev < window) {
				if (src == Source.OVERLAY) {
					SEEN.put(line, now);
				}
				return false;
			}
			SEEN.put(line, now);
			if (SEEN.size() > 300) {
				SEEN.values().removeIf(t -> now - t > 8000L);
			}
			RECENT.addLast(line);
			while (RECENT.size() > RECENT_MAX) {
				RECENT.removeFirst();
			}
		}

		// Player chat can be typed by anyone, so it may only ever cause the generic alert effect.
		if (src == Source.CHAT) {
			return tryAlert(line, c) || tryMention(line, c);
		}
		if (src != Source.TITLE && tryPayments(line, c)) {
			return true;
		}
		return tryTpa(line, c) || tryOrders(line, c) || tryAlert(line, c) || tryMention(line, c);
	}

	// ---------- payments ----------

	private static boolean tryPayments(String line, Config c) {
		if (!c.payments) {
			return false;
		}
		Matcher m;
		if (c.payFromPlayers) {
			m = P_PAID_YOU.matcher(line);
			if (m.find()) {
				return pay(Util.parseAmount(m.group(2), m.group(3)), "from " + m.group(1), c.minPayment);
			}
			m = P_WAS_PAID.matcher(line);
			if (m.find()) {
				return pay(Util.parseAmount(m.group(1), m.group(2)), "from " + m.group(3), c.minPayment);
			}
		}
		if (c.payFromSales) {
			m = P_SOLD.matcher(line);
			if (m.find()) {
				String label = "sold " + Util.shorten(m.group(2), 22) + " to " + m.group(1);
				return pay(Util.parseAmount(m.group(3), m.group(4)), label, c.minPayment);
			}
		}
		if (c.payFromAuction) {
			m = P_AUCTION.matcher(line);
			if (m.find()) {
				return pay(Util.parseAmount(m.group(1), m.group(2)), "auction earnings", c.minPayment);
			}
		}
		if (c.payFromKills) {
			m = P_KILL.matcher(line);
			if (m.find()) {
				return pay(Util.parseAmount(m.group(1), m.group(2)), "kill reward: " + m.group(3), c.minPayment);
			}
		}
		if (c.payFromSell) {
			m = P_SELL.matcher(line);
			if (m.find()) {
				return pay(Util.parseAmount(m.group(1), m.group(2)), "/sell", Math.max(c.minPayment, c.minSellPayout));
			}
		}
		return false;
	}

	private static boolean pay(double amount, String label, double minimum) {
		if (amount <= 0) {
			return false;
		}
		if (amount < minimum) {
			return true; // recognised, just too small to celebrate
		}
		Fx.payment(amount, label);
		return true;
	}

	// ---------- teleport requests ----------

	private static boolean tryTpa(String line, Config c) {
		if (!c.tpRequests || TPA_IGNORE.matcher(line).find()) {
			return false;
		}
		for (Pattern p : tpa) {
			Matcher m = p.matcher(line);
			if (m.find()) {
				String who = m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : "Someone";
				Fx.tpa(who, TPA_HERE.matcher(line).find());
				return true;
			}
		}
		return false;
	}

	// ---------- orders ----------

	private static boolean tryOrders(String line, Config c) {
		if (!c.orders) {
			return false;
		}
		Matcher m = P_COMPLETE.matcher(line);
		if (m.find()) {
			Fx.orderComplete(m.group(1));
			return true;
		}
		m = P_DELIVERED.matcher(line);
		if (m.find()) {
			String item = m.group(3) == null ? "" : m.group(3);
			Fx.orderDelivered(m.group(1), m.group(2), item);
			return true;
		}
		return false;
	}

	// ---------- alerts ----------

	private static boolean tryAlert(String line, Config c) {
		if (!c.alerts) {
			return false;
		}
		for (Pattern p : alert) {
			if (p.matcher(line).find()) {
				Fx.alert(line);
				return true;
			}
		}
		return false;
	}

	/** Optional: somebody else said your name. Looks only at the part of the line after the sender prefix. */
	private static boolean tryMention(String line, Config c) {
		if (!c.alerts || !c.mentionAlert) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return false;
		}
		String me = mc.player.getName().getString();
		if (me == null || me.isEmpty()) {
			return false;
		}
		int sep = -1;
		int sepLen = 0;
		String[] seps = {": ", " \u00BB ", "\u00BB ", "> "};
		int limit = Math.min(line.length(), 48);
		for (String s : seps) {
			int i = line.indexOf(s);
			if (i >= 0 && i < limit && (sep < 0 || i < sep)) {
				sep = i;
				sepLen = s.length();
			}
		}
		if (sep < 0) {
			return false;
		}
		String sender = line.substring(0, sep).toLowerCase(Locale.ROOT);
		if (sender.contains(me.toLowerCase(Locale.ROOT))) {
			return false; // that is you talking
		}
		String body = line.substring(sep + sepLen);
		if (Pattern.compile("(?i)\\b" + Pattern.quote(me) + "\\b").matcher(body).find()) {
			Fx.alert("Mentioned: " + line);
			return true;
		}
		return false;
	}
}
