package dev.donutdopamine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

/**
 * Donut Dopamine - client-side only. It reads the chat lines your client already receives and draws
 * effects on top of the HUD. It never sends anything to the server and never touches game packets.
 */
public final class DonutDopamineClient implements ClientModInitializer {
	public static final String MOD_ID = "donutdopamine";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		Config.load();

		// Server -> client text. GAME = system messages (where plugin messages like "X paid you" arrive),
		// CHAT = signed player chat (only allowed to trigger the generic alert), TITLE/SUBTITLE = big on-screen text.
		ClientReceiveMessageEvents.GAME.register((message, overlay) ->
			Triggers.onMessage(message.getString(), overlay ? Triggers.Source.OVERLAY : Triggers.Source.GAME));
		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, timestamp) ->
			Triggers.onMessage(message.getString(), Triggers.Source.CHAT));
		ClientReceiveMessageEvents.TITLE.register(title -> Triggers.onMessage(title.getString(), Triggers.Source.TITLE));
		ClientReceiveMessageEvents.SUBTITLE.register(sub -> Triggers.onMessage(sub.getString(), Triggers.Source.TITLE));

		// Draw on the HUD while you are in the world...
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "fx"), (graphics, deltaTracker) -> {
			if (Minecraft.getInstance().gui.screen() != null) {
				return; // a screen is open: the screen hook below draws instead (never both, or it would double up)
			}
			Fx.render(graphics);
		});
		// ...and on top of any open screen (inventory, /orders menu, chat, pause menu), so you never miss a payment.
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) ->
			ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, tickProgress) -> Fx.render(graphics)));

		Commands.register();
		LOGGER.info("Donut Dopamine loaded. Type /dopamine in game for the test commands.");
	}
}
