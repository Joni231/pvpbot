package de.pvpbot.meteor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Alle Einstellungen stehen fest im Code. In .minecraft/config/pvpbot.json landen nur Arena und Freunde.
 * Lebenswerte sind in Lebenspunkten (2 = 1 Herz), inklusive Absorption.
 */
public final class BotConfig {
	public static BotConfig C = new BotConfig();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public int zufall = 35;                 // 0 = sehr präzise, 100 = sehr menschlich
	public int rueckzugLeben = 8;           // darunter: wegpearlen + heilen (wenn der Gegner nicht niedriger ist)
	public int gappleLeben = 13;            // darunter: Gapple essen, sobald es halbwegs sicher ist
	public int perlenReserve = 16;          // diese Perlen rührt der Bot nie an
	public int essenReserve = 16;           // so viel Essen (inkl. Gapples) bleibt immer für dich übrig
	public int perleAbstand = 12;           // ab diesem Abstand perlt der Bot hinterher
	public int reparierenProzent = 25;      // darunter wird mit EXP repariert
	public int ruestungMinHaltbarkeit = 12; // bei so wenig Haltbarkeit wird das Teil ausgezogen/getauscht
	public int tauschSlot = 9;              // Hotbar-Platz für Items, die nur im Inventar liegen

	public boolean krits = true;
	public boolean schild = true;
	public boolean netze = true;
	public boolean lava = true;
	public boolean wasser = true;
	public boolean perlen = true;
	public boolean wand = true;
	public boolean traenke = true;
	public boolean reparieren = true;
	public boolean nachfuellen = true;
	public boolean zweitgegner = true;

	// Arena: Rechteck aus zwei Ecken (Blockkoordinaten). Der Bot verlässt es nie.
	public boolean arenaAn = false;
	public boolean arenaEcke1 = false;
	public boolean arenaEcke2 = false;
	public int arenaX1, arenaZ1, arenaX2, arenaZ2;

	/** Diese Spieler werden nie angegriffen (Namen direkt in der Datei eintragen). */
	public List<String> freunde = new ArrayList<>();

	/** Nur das wird in der Datei gespeichert. Alle anderen Werte stehen fest im Code. */
	private static final class Saved {
		boolean arenaAn, arenaEcke1, arenaEcke2;
		int arenaX1, arenaZ1, arenaX2, arenaZ2;
		List<String> freunde = new ArrayList<>();
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("pvpbot.json");
	}

	public static void load() {
		C = new BotConfig();
		try {
			Path f = file();
			if (Files.exists(f)) {
				try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
					Saved sv = GSON.fromJson(r, Saved.class);
					if (sv != null) {
						C.arenaAn = sv.arenaAn;
						C.arenaEcke1 = sv.arenaEcke1;
						C.arenaEcke2 = sv.arenaEcke2;
						C.arenaX1 = sv.arenaX1;
						C.arenaZ1 = sv.arenaZ1;
						C.arenaX2 = sv.arenaX2;
						C.arenaZ2 = sv.arenaZ2;
						if (sv.freunde != null) C.freunde = sv.freunde;
					}
				}
			}
		} catch (Exception ignored) {
		}
		save();
	}

	public static void save() {
		try {
			Saved sv = new Saved();
			sv.arenaAn = C.arenaAn;
			sv.arenaEcke1 = C.arenaEcke1;
			sv.arenaEcke2 = C.arenaEcke2;
			sv.arenaX1 = C.arenaX1;
			sv.arenaZ1 = C.arenaZ1;
			sv.arenaX2 = C.arenaX2;
			sv.arenaZ2 = C.arenaZ2;
			sv.freunde = C.freunde;
			Path f = file();
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				GSON.toJson(sv, w);
			}
		} catch (Exception ignored) {
		}
	}
}
