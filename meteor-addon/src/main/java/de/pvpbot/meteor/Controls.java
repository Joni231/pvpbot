package de.pvpbot.meteor;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.ToggleKeyMapping;

/**
 * Gewünschter Tastenzustand für den aktuellen Tick. Wird jeden Tick neu gesetzt und dann angewendet.
 */
final class Controls {
	boolean forward, back, left, right, jump, sprint, use, sneak;

	void clear() {
		forward = back = left = right = jump = sprint = use = sneak = false;
	}

	void apply(Minecraft mc) {
		Options o = mc.options;
		setKey(o.keyUp, forward);
		setKey(o.keyDown, back);
		setKey(o.keyLeft, left);
		setKey(o.keyRight, right);
		setKey(o.keyJump, jump);
		setKey(o.keySprint, sprint);
		setKey(o.keyUse, use);
		setKey(o.keyShift, sneak);
		if (!sprint && mc.player != null && mc.player.isSprinting()) mc.player.setSprinting(false);
	}

	void releaseAll(Minecraft mc) {
		clear();
		apply(mc);
	}

	/** Funktioniert auch, wenn der Spieler "Sprinten/Schleichen umschalten" aktiviert hat. */
	static void setKey(KeyMapping k, boolean want) {
		if (k.isDown() == want) return;
		if (k instanceof ToggleKeyMapping) {
			k.setDown(true);
			if (k.isDown() != want) k.setDown(want);
		} else {
			k.setDown(want);
		}
	}
}
