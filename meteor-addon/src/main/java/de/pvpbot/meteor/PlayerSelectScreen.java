package de.pvpbot.meteor;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Liste aller Spieler auf dem Server mit Suchfeld. Spieler in Sichtweite stehen oben (nach Entfernung sortiert).
 */
public class PlayerSelectScreen extends Screen {
	private final List<String> names = new ArrayList<>();
	private final List<String> shown = new ArrayList<>();
	private final Map<String, Double> dist = new HashMap<>();
	private final List<Button> playerButtons = new ArrayList<>();
	private String filter = "";
	private EditBox search;
	private Button prev, next;
	private int page;
	private int pages = 1;

	public PlayerSelectScreen() {
		super(Component.literal("PvP-Bot"));
	}

	private void collect() {
		names.clear();
		dist.clear();
		LocalPlayer me = this.minecraft.player;
		if (me == null) return;
		String myName = me.getGameProfile().name();
		if (this.minecraft.level != null) {
			for (Player pl : this.minecraft.level.players()) {
				if (pl == me) continue;
				dist.put(pl.getGameProfile().name(), (double) pl.distanceTo(me));
			}
		}
		Set<String> all = new HashSet<>(dist.keySet());
		for (PlayerInfo info : me.connection.getOnlinePlayers()) {
			String n = info.getProfile().name();
			if (n != null && !n.equalsIgnoreCase(myName)) all.add(n);
		}
		names.addAll(all);
		names.sort((a, b) -> {
			Double da = dist.get(a), db = dist.get(b);
			if (da != null && db != null) return Double.compare(da, db);
			if (da != null) return -1;
			if (db != null) return 1;
			return a.compareToIgnoreCase(b);
		});
	}

	private int perPage() {
		return Math.max(3, (this.height - 136) / 24);
	}

	@Override
	protected void init() {
		collect();
		int cx = this.width / 2;
		int x = cx - 110;

		// Suchfeld: sofort lostippen
		search = new EditBox(this.font, x, 28, 220, 20, Component.literal("Suche"));
		search.setValue(filter);
		search.setResponder(s -> {
			filter = s;
			page = 0;
			refreshList();
		});
		this.addRenderableWidget(search);
		this.setFocused(search);
		search.setFocused(true);

		// Testmodus: was der Spieler gerade anschaut (z. B. Schaufensterpuppe oder Mob)
		final LivingEntity looked = this.minecraft.player == null ? null : Bot.findLookedAt(this.minecraft.player, 30);
		String testLabel = looked != null
			? "Test: " + looked.getName().getString() + " (angeschaut)"
			: "Test: nichts im Blick";
		Button test = Button.builder(Component.literal(testLabel), b -> {
			if (looked != null) {
				this.onClose();
				Bot.INSTANCE.startEntity(looked);
			}
		}).pos(x, 54).size(220, 20).build();
		test.active = looked != null;
		this.addRenderableWidget(test);

		// Untere Leiste
		int by = this.height - 28;
		prev = Button.builder(Component.literal("<"), b -> {
			page--;
			refreshList();
		}).pos(cx - 128, by).size(30, 20).build();
		this.addRenderableWidget(prev);
		this.addRenderableWidget(Button.builder(Component.literal("Arena"),
			b -> this.minecraft.gui.setScreen(new ArenaScreen(this))).pos(cx - 94, by).size(90, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Abbrechen"), b -> this.onClose())
			.pos(cx + 4, by).size(90, 20).build());
		next = Button.builder(Component.literal(">"), b -> {
			page++;
			refreshList();
		}).pos(cx + 98, by).size(30, 20).build();
		this.addRenderableWidget(next);

		refreshList();
	}

	/** Spielerknöpfe passend zu Suchtext und Seite neu aufbauen (Suchfeld bleibt dabei erhalten). */
	private void refreshList() {
		for (Button b : playerButtons) this.removeWidget(b);
		playerButtons.clear();
		shown.clear();
		String f = filter.trim().toLowerCase(Locale.ROOT);
		for (String n : names) {
			if (f.isEmpty() || n.toLowerCase(Locale.ROOT).contains(f)) shown.add(n);
		}
		int per = perPage();
		pages = Math.max(1, (shown.size() + per - 1) / per);
		page = Math.max(0, Math.min(page, pages - 1));
		int x = this.width / 2 - 110;
		int y = 82;
		for (int i = page * per; i < Math.min(shown.size(), (page + 1) * per); i++) {
			String n = shown.get(i);
			Double d = dist.get(n);
			String label = d != null ? n + "  (" + Math.round(d) + " m)" : n + "  (nicht in Sicht)";
			Button b = Button.builder(Component.literal(label), btn -> pick(n)).pos(x, y).size(220, 20).build();
			playerButtons.add(b);
			this.addRenderableWidget(b);
			y += 24;
		}
		if (prev != null) prev.active = page > 0;
		if (next != null) next.active = page < pages - 1;
	}

	private void pick(String name) {
		this.onClose();
		Bot.INSTANCE.start(name);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// Enter im Suchfeld: ersten Treffer nehmen
		if ((event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) && !shown.isEmpty()) {
			pick(shown.get(0));
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.centeredText(this.font, "PvP-Bot: Namen eintippen oder auswählen  (Seite " + (page + 1) + "/" + pages + ")",
			this.width / 2, 12, 0xFFFFFFFF);
		if (shown.isEmpty()) {
			graphics.centeredText(this.font, filter.isEmpty() ? "Keine anderen Spieler gefunden." : "Kein Spieler passt zu \"" + filter + "\".",
				this.width / 2, 90, 0xFFAAAAAA);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
