package dev.donutdopamine;

import java.util.List;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

/** /dopamine ... - testing and tweaking without leaving the game. Client-side only, nothing is sent to the server. */
final class Commands {
	private Commands() {}

	static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(root()));
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> root() {
		return ClientCommands.literal("dopamine")
			.executes(ctx -> help(ctx.getSource()))
			.then(ClientCommands.literal("test")
				.then(ClientCommands.argument("what", StringArgumentType.word())
					.executes(ctx -> test(ctx.getSource(), StringArgumentType.getString(ctx, "what"), null))
					.then(ClientCommands.argument("amount", StringArgumentType.word())
						.executes(ctx -> test(ctx.getSource(), StringArgumentType.getString(ctx, "what"),
							StringArgumentType.getString(ctx, "amount"))))))
			.then(ClientCommands.literal("sim")
				.then(ClientCommands.argument("line", StringArgumentType.greedyString())
					.executes(ctx -> sim(ctx.getSource(), StringArgumentType.getString(ctx, "line")))))
			.then(ClientCommands.literal("toggle")
				.then(ClientCommands.argument("what", StringArgumentType.word())
					.executes(ctx -> toggle(ctx.getSource(), StringArgumentType.getString(ctx, "what")))))
			.then(ClientCommands.literal("intensity")
				.then(ClientCommands.argument("value", DoubleArgumentType.doubleArg(0.1, 3.0))
					.executes(ctx -> intensity(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "value")))))
			.then(ClientCommands.literal("recent").executes(ctx -> recent(ctx.getSource())))
			.then(ClientCommands.literal("reset").executes(ctx -> reset(ctx.getSource())))
			.then(ClientCommands.literal("reload").executes(ctx -> reload(ctx.getSource())));
	}

	private static void say(FabricClientCommandSource s, String text) {
		s.sendFeedback(Component.literal(text));
	}

	private static int help(FabricClientCommandSource s) {
		say(s, "Donut Dopamine");
		say(s, "/dopamine test <pay|tpa|tpahere|order|complete|alert> [amount]  - fire an effect");
		say(s, "/dopamine sim <chat line>   - run a line through the parser (checks your regexes)");
		say(s, "/dopamine recent            - the last chat lines the mod saw (copy real ones from here)");
		say(s, "/dopamine toggle <enabled|pay|tpa|orders|alerts|sounds|shake|flash|ticker|mention>");
		say(s, "/dopamine intensity <0.1-3.0>");
		say(s, "/dopamine reset | reload");
		return 1;
	}

	private static int test(FabricClientCommandSource s, String what, String amountText) {
		switch (what.toLowerCase()) {
			case "pay", "payment", "money" -> {
				double amt = amountText == null ? 1_000_000d : Util.parseAmountText(amountText);
				if (amt <= 0) {
					s.sendError(Component.literal("Couldn't read that amount. Try 25m, 500k or 1.5b."));
					return 0;
				}
				Fx.payment(amt, "from TestPlayer");
				say(s, "Fired payment: $" + Util.formatMoney(amt) + " - " + Fx.describeTier(amt));
			}
			case "tpa" -> Fx.tpa("TestPlayer", false);
			case "tpahere" -> Fx.tpa("TestPlayer", true);
			case "order", "delivery" -> Fx.orderDelivered("TestPlayer", "64", "Diamond Blocks");
			case "complete" -> Fx.orderComplete("Diamond Block");
			case "alert" -> Fx.alert("TestPlayer added $5M to your bounty.");
			default -> {
				s.sendError(Component.literal("Unknown effect. Use: pay, tpa, tpahere, order, complete, alert"));
				return 0;
			}
		}
		return 1;
	}

	private static int sim(FabricClientCommandSource s, String line) {
		boolean hit = Triggers.onMessage(line, Triggers.Source.TEST);
		if (hit) {
			say(s, "Matched - effect fired.");
		} else {
			s.sendError(Component.literal("No pattern matched that line. Use /dopamine recent to copy a real one."));
		}
		return hit ? 1 : 0;
	}

	private static int recent(FabricClientCommandSource s) {
		List<String> lines = Triggers.recentLines();
		if (lines.isEmpty()) {
			say(s, "Nothing recorded yet. Chat lines show up here as they arrive.");
			return 1;
		}
		int from = Math.max(0, lines.size() - 12);
		say(s, "Last " + (lines.size() - from) + " lines the mod saw:");
		for (int i = from; i < lines.size(); i++) {
			say(s, " > " + lines.get(i));
		}
		return 1;
	}

	private static int toggle(FabricClientCommandSource s, String what) {
		Config c = Config.get();
		boolean now;
		switch (what.toLowerCase()) {
			case "enabled", "on", "off" -> now = c.enabled = !c.enabled;
			case "pay", "payments" -> now = c.payments = !c.payments;
			case "tpa", "tp" -> now = c.tpRequests = !c.tpRequests;
			case "orders", "order" -> now = c.orders = !c.orders;
			case "alerts", "alert" -> now = c.alerts = !c.alerts;
			case "sounds", "sound" -> now = c.sounds = !c.sounds;
			case "shake" -> now = c.screenShake = !c.screenShake;
			case "flash", "flashes" -> now = c.flashes = !c.flashes;
			case "ticker" -> now = c.showSessionTicker = !c.showSessionTicker;
			case "mention" -> now = c.mentionAlert = !c.mentionAlert;
			default -> {
				s.sendError(Component.literal("Unknown option. See /dopamine"));
				return 0;
			}
		}
		Config.save();
		say(s, what + " is now " + (now ? "ON" : "OFF"));
		return 1;
	}

	private static int intensity(FabricClientCommandSource s, double v) {
		Config.get().intensity = v;
		Config.save();
		say(s, "Intensity set to " + v);
		return 1;
	}

	private static int reset(FabricClientCommandSource s) {
		Fx.resetAll();
		say(s, "Session counter and all effects cleared.");
		return 1;
	}

	private static int reload(FabricClientCommandSource s) {
		Config.load();
		say(s, "Config reloaded.");
		return 1;
	}
}
