package de.pvpbot.meteor;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Arena festlegen: in eine Ecke stellen -> "Ecke 1 = hier", in die gegenüberliegende -> "Ecke 2 = hier".
 */
public class ArenaScreen extends Screen {
	private final Screen parent;

	public ArenaScreen(Screen parent) {
		super(Component.literal("Arena"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		BotConfig c = BotConfig.C;
		int cx = this.width / 2;
		int y = 80;
		this.addRenderableWidget(Button.builder(Component.literal("Ecke 1 = hier"), b -> {
			BlockPos pos = this.minecraft.player.blockPosition();
			c.arenaX1 = pos.getX();
			c.arenaZ1 = pos.getZ();
			c.arenaEcke1 = true;
			if (c.arenaEcke2) c.arenaAn = true;
			BotConfig.save();
			this.rebuildWidgets();
		}).pos(cx - 126, y).size(124, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Ecke 2 = hier"), b -> {
			BlockPos pos = this.minecraft.player.blockPosition();
			c.arenaX2 = pos.getX();
			c.arenaZ2 = pos.getZ();
			c.arenaEcke2 = true;
			if (c.arenaEcke1) c.arenaAn = true;
			BotConfig.save();
			this.rebuildWidgets();
		}).pos(cx + 2, y).size(124, 20).build());
		y += 24;
		Button toggle = Button.builder(Component.literal("Arena: " + (c.arenaAn ? "AN" : "AUS")), b -> {
			c.arenaAn = !c.arenaAn;
			BotConfig.save();
			this.rebuildWidgets();
		}).pos(cx - 126, y).size(124, 20).build();
		toggle.active = c.arenaEcke1 && c.arenaEcke2;
		this.addRenderableWidget(toggle);
		this.addRenderableWidget(Button.builder(Component.literal("Arena löschen"), b -> {
			c.arenaAn = false;
			c.arenaEcke1 = false;
			c.arenaEcke2 = false;
			BotConfig.save();
			this.rebuildWidgets();
		}).pos(cx + 2, y).size(124, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Zurück"), b -> this.onClose())
			.pos(cx - 60, this.height - 28).size(120, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		BotConfig c = BotConfig.C;
		int cx = this.width / 2;
		graphics.centeredText(this.font, "PvP-Bot: Arena festlegen", cx, 12, 0xFFFFFFFF);
		graphics.centeredText(this.font, "In eine Ecke stellen -> Ecke 1, in die gegenüberliegende -> Ecke 2.", cx, 28, 0xFFAAAAAA);
		String e1 = c.arenaEcke1 ? "Ecke 1: X " + c.arenaX1 + ", Z " + c.arenaZ1 : "Ecke 1: noch nicht gesetzt";
		String e2 = c.arenaEcke2 ? "Ecke 2: X " + c.arenaX2 + ", Z " + c.arenaZ2 : "Ecke 2: noch nicht gesetzt";
		graphics.centeredText(this.font, e1 + "    " + e2, cx, 44, 0xFFFFFFFF);
		if (c.arenaEcke1 && c.arenaEcke2) {
			int w = Math.abs(c.arenaX1 - c.arenaX2) + 1;
			int l = Math.abs(c.arenaZ1 - c.arenaZ2) + 1;
			String status = "Größe: " + w + " x " + l + " Blöcke  |  " + (c.arenaAn ? "AKTIV" : "aus");
			graphics.centeredText(this.font, status, cx, 60, c.arenaAn ? 0xFF55FF55 : 0xFFAAAAAA);
		}
	}

	@Override
	public void onClose() {
		BotConfig.save();
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
