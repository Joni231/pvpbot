package de.pvpbot.meteor;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Weiches, leicht unregelmäßiges Drehen der Blickrichtung.
 */
final class Aim {
	private final Random rnd;

	Aim(Random rnd) {
		this.rnd = rnd;
	}

	static float[] rotationsTo(Vec3 from, Vec3 to) {
		double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
		double h = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
		float pitch = (float) -Math.toDegrees(Math.atan2(dy, h));
		return new float[]{Mth.wrapDegrees(yaw), Mth.clamp(pitch, -90f, 90f)};
	}

	/** Blickvektor wie im Spiel (Entity#calculateViewVector). */
	static Vec3 dir(float yaw, float pitch) {
		float f = pitch * Mth.DEG_TO_RAD;
		float g = -yaw * Mth.DEG_TO_RAD;
		float h = Mth.cos(g), i = Mth.sin(g), j = Mth.cos(f), k = Mth.sin(f);
		return new Vec3(i * j, -k, h * j);
	}

	static float angle(float yaw1, float pitch1, float yaw2, float pitch2) {
		float dy = Mth.wrapDegrees(yaw1 - yaw2);
		float dp = pitch1 - pitch2;
		return (float) Math.sqrt(dy * dy + dp * dp);
	}

	void turn(LocalPlayer p, float yaw, float pitch, float maxSpeed, float noise) {
		float cy = p.getYRot(), cp = p.getXRot();
		float dy = Mth.wrapDegrees(yaw - cy);
		float dp = pitch - cp;
		float dist = (float) Math.sqrt(dy * dy + dp * dp);
		if (dist < 0.05f) return;
		float factor = 0.45f + rnd.nextFloat() * 0.35f;
		float step = Math.min(dist * factor + 1.2f, maxSpeed);
		if (step >= dist) step = dist;
		float sy = dy / dist * step;
		float sp = dp / dist * step;
		if (dist > 3f && noise > 0f) {
			sy += (rnd.nextFloat() - 0.5f) * noise;
			sp += (rnd.nextFloat() - 0.5f) * noise * 0.6f;
		}
		p.setYRot(cy + sy);
		p.setXRot(Mth.clamp(cp + sp, -90f, 90f));
	}
}
