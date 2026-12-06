package de.pvpbot.meteor;

import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.client.gui.screens.Screen;

/**
 * Meteor-Modul: Einschalten oeffnet das Menue des Bots, Ausschalten stoppt ihn.
 * Bricht der Bot von selbst ab (oder du schliesst das Menue ohne Start), schaltet sich das Modul aus.
 */
public class PvpBotModule extends Module {
	private int grace = 0;

	public PvpBotModule() {
		super(Addon.CATEGORY, "pvp-bot", "Nahkampf-Bot. Einschalten: Spielerliste oeffnet sich, Gegner anklicken. Ausschalten: Bot aus, du hast die Kontrolle.");
	}

	@Override
	public void onActivate() {
		grace = 5;
		if (mc.player != null && !Bot.INSTANCE.isActive() && mc.gui.screen() == null) mc.gui.setScreen(new PlayerSelectScreen());
	}

	@Override
	public void onDeactivate() {
		if (Bot.INSTANCE.isActive()) Bot.INSTANCE.stop("Ausgeschaltet – du hast wieder die Kontrolle.");
	}

	/** Jeden Tick: Modul aus, wenn weder der Bot laeuft noch sein Menue offen ist. */
	public void sync() {
		if (!isActive()) return;
		if (grace > 0) {
			grace--;
			return;
		}
		if (Bot.INSTANCE.isActive()) return;
		Screen s = mc.gui.screen();
		if (s instanceof PlayerSelectScreen || s instanceof ArenaScreen) return;
		toggle();
	}
}
