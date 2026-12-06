package de.pvpbot.meteor;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Einstiegspunkt: registriert den Tick-Handler und die kleine Statusanzeige.
 */
public class PvpBotClient {
	public static final String MOD_ID = "pvpbot";

	public static void init() {
		BotConfig.load();
		ClientTickEvents.END_CLIENT_TICK.register(PvpBotClient::onEndTick);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "status"),
			(graphics, deltaTracker) -> Bot.INSTANCE.drawHud(graphics));
	}

	private static void onEndTick(Minecraft mc) {
		Bot.INSTANCE.tick(mc);
		if (Addon.MODULE != null) Addon.MODULE.sync();
	}
}
