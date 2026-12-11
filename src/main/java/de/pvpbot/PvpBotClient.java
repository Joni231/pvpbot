package de.pvpbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Einstiegspunkt: registriert die Taste (Standard G), den Tick-Handler und die kleine Statusanzeige.
 */
public class PvpBotClient implements ClientModInitializer {
	public static final String MOD_ID = "pvpbot";
	private static KeyMapping toggleKey;

	@Override
	public void onInitializeClient() {
		BotConfig.load();
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		toggleKey = V.key("key.pvpbot.toggle", 'G', category);
		ClientTickEvents.END_CLIENT_TICK.register(PvpBotClient::onEndTick);
		V.hud(Identifier.fromNamespaceAndPath(MOD_ID, "status"),
			graphics -> Bot.INSTANCE.drawHud(graphics));
	}

	private static void onEndTick(Minecraft mc) {
		Updater.tick();
		while (toggleKey.consumeClick()) {
			if (Bot.INSTANCE.isActive()) {
				Bot.INSTANCE.stop("Ausgeschaltet – du hast wieder die Kontrolle.");
			} else if (mc.player != null && V.screen() == null) {
				V.setScreen(new PlayerSelectScreen());
			}
		}
		Bot.INSTANCE.tick(mc);
	}
}
