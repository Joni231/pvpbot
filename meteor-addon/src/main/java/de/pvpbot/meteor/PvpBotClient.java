package de.pvpbot.meteor;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
		V.hud(Identifier.fromNamespaceAndPath(MOD_ID, "status"),
			graphics -> Bot.INSTANCE.drawHud(graphics));
	}

	private static void onEndTick(Minecraft mc) {
		Updater.tick();
		Bot.INSTANCE.tick(mc);
		if (Addon.MODULE != null) Addon.MODULE.sync();
	}
}
