package de.pvpbot.meteor;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Arena als Rechteck aus zwei Ecken (beide Eckblöcke gehören dazu). Höhe spielt keine Rolle.
 */
final class Arena {
	private Arena() {
	}

	static boolean active() {
		BotConfig c = BotConfig.C;
		return c.arenaAn && c.arenaEcke1 && c.arenaEcke2;
	}

	static double minX() { return Math.min(BotConfig.C.arenaX1, BotConfig.C.arenaX2); }
	static double maxX() { return Math.max(BotConfig.C.arenaX1, BotConfig.C.arenaX2) + 1; }
	static double minZ() { return Math.min(BotConfig.C.arenaZ1, BotConfig.C.arenaZ2); }
	static double maxZ() { return Math.max(BotConfig.C.arenaZ1, BotConfig.C.arenaZ2) + 1; }

	/** Liegt (x, z) mindestens {@code margin} Blöcke innerhalb? Ohne aktive Arena immer true. */
	static boolean inside(double x, double z, double margin) {
		if (!active()) return true;
		return x >= minX() + margin && x <= maxX() - margin && z >= minZ() + margin && z <= maxZ() - margin;
	}

	static Vec3 center(double y) {
		return new Vec3((minX() + maxX()) / 2, y, (minZ() + maxZ()) / 2);
	}

	/** Würde die geplante Bewegung aus der Arena hinausführen? */
	static boolean leaves(LocalPlayer p, boolean fw, boolean bw, boolean left, boolean right) {
		if (!active()) return false;
		double f = (fw ? 1 : 0) - (bw ? 1 : 0);
		double s = (left ? 1 : 0) - (right ? 1 : 0);
		if (f == 0 && s == 0) return false;
		float yaw = p.getYRot() * Mth.DEG_TO_RAD;
		double mx = -Mth.sin(yaw) * f + Mth.cos(yaw) * s;
		double mz = Mth.cos(yaw) * f + Mth.sin(yaw) * s;
		double len = Math.sqrt(mx * mx + mz * mz);
		double nx = p.getX() + mx / len * 0.9;
		double nz = p.getZ() + mz / len * 0.9;
		// Nur blockieren, wenn wir dadurch rausgehen würden (zurück rein ist immer erlaubt)
		return !inside(nx, nz, 0.4) && inside(p.getX(), p.getZ(), 0.4);
	}
}
