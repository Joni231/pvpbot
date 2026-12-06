package de.pvpbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.sdl.SDLScancode;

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
		toggleKey = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.pvpbot.toggle", SDLScancode.SDL_SCANCODE_G, category));
		ClientTickEvents.END_CLIENT_TICK.register(PvpBotClient::onEndTick);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "status"),
			(graphics, deltaTracker) -> Bot.INSTANCE.drawHud(graphics));
	}

	private static void onEndTick(Minecraft mc) {
		while (toggleKey.consumeClick()) {
			if (Bot.INSTANCE.isActive()) {
				Bot.INSTANCE.stop("Ausgeschaltet – du hast wieder die Kontrolle.");
			} else if (mc.player != null && mc.gui.screen() == null) {
				mc.gui.setScreen(new PlayerSelectScreen());
			}
		}
		Bot.INSTANCE.tick(mc);
	}
}
