package de.pvpbot.meteor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Simuliert die Flugbahn einer Enderperle (1,5 Blöcke/Tick, Schwerkraft 0,03, Luftwiderstand 0,99)
 * und sucht passende Wurfwinkel.
 */
final class PearlSim {
	record Throw(float yaw, float pitch, Vec3 landing) {
	}

	private PearlSim() {
	}

	static Vec3 simulate(LocalPlayer p, float yaw, float pitch) {
		ClientLevel level = Minecraft.getInstance().level;
		Vec3 pos = new Vec3(p.getX(), p.getEyeY() - 0.1, p.getZ());
		Vec3 vel = Aim.dir(yaw, pitch).scale(1.5);
		// Der Bot bleibt beim Werfen stehen, deshalb zählt nur eine eventuelle Fallbewegung.
		if (!p.onGround()) vel = vel.add(0.0, p.getDeltaMovement().y, 0.0);
		for (int i = 0; i < 160; i++) {
			Vec3 next = pos.add(vel);
			BlockHitResult hit = level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
			if (hit.getType() != HitResult.Type.MISS) return hit.getLocation();
			pos = next;
			vel = vel.scale(0.99).add(0.0, -0.03, 0.0);
			if (pos.y < p.getY() - 60) return null;
		}
		return null;
	}

	static Throw search(LocalPlayer p, Vec3 goal, double tolerance, Vec3 avoid, double minAvoid) {
		float baseYaw = Aim.rotationsTo(p.getEyePosition(), goal)[0];
		Throw best = null;
		double bestErr = tolerance;
		for (int yi = -2; yi <= 2; yi++) {
			float yaw = baseYaw + yi * 2.0f;
			for (int pitch = -40; pitch <= 30; pitch += 2) {
				Vec3 land = simulate(p, yaw, pitch);
				if (land == null) continue;
				double dx = land.x - goal.x, dz = land.z - goal.z;
				double err = Math.sqrt(dx * dx + dz * dz) + Math.abs(land.y - goal.y) * 0.5;
				if (err >= bestErr) continue;
				if (avoid != null && land.distanceTo(avoid) < minAvoid) continue;
				if (!Arena.inside(land.x, land.z, 0.6)) continue;
				if (!WorldUtil.safeLanding(land)) continue;
				bestErr = err;
				best = new Throw(yaw, pitch, land);
			}
		}
		return best;
	}

	/** Perle zum Gegner: vor ihn, oder bei einer Wand daneben bzw. dahinter. */
	static Throw toward(LocalPlayer p, Entity target, boolean blocked) {
		Vec3 tp = target.position();
		Vec3 toUs = p.position().subtract(tp);
		Vec3 n = new Vec3(toUs.x, 0, toUs.z);
		double len = n.length();
		if (len < 0.01) return null;
		n = n.scale(1.0 / len);
		Vec3 perp = new Vec3(-n.z, 0, n.x);
		List<Vec3> goals = new ArrayList<>();
		if (!blocked) {
			goals.add(tp.add(n.scale(2.0)));
		} else {
			goals.add(tp.add(perp.scale(2.2)));
			goals.add(tp.subtract(perp.scale(2.2)));
			goals.add(tp.subtract(n.scale(1.8)));
		}
		for (Vec3 g : goals) {
			Throw t = search(p, g, 2.0, tp, 1.0);
			if (t != null) return t;
		}
		return null;
	}

	/** Perle weg vom Gegner, abwechselnd schräg links und schräg rechts. */
	static Throw away(LocalPlayer p, Entity enemy, boolean leftFirst, double desired) {
		float awayYaw = Aim.rotationsTo(enemy.position(), p.position())[0];
		float[] offsets = leftFirst
			? new float[]{-30, -45, -15, 30, 45, 15, 0}
			: new float[]{30, 45, 15, -30, -45, -15, 0};
		Throw best = null;
		double bestScore = 0;
		for (float o : offsets) {
			for (int pitch = -35; pitch <= -5; pitch += 3) {
				float yaw = awayYaw + o;
				Vec3 land = simulate(p, yaw, pitch);
				if (land == null) continue;
				double de = land.distanceTo(enemy.position());
				double du = land.distanceTo(p.position());
				if (de < 7 || du < 5) continue;
				if (!Arena.inside(land.x, land.z, 0.6)) continue;
				if (!WorldUtil.safeLanding(land)) continue;
				// nicht immer maximal weit, sondern ungefähr die gewünschte Entfernung (mit etwas Zufall)
				double score = 100 - Math.abs(de - desired) - Math.abs(o) * 0.03 + java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 0.8;
				if (score > bestScore) {
					bestScore = score;
					best = new Throw(yaw, pitch, land);
				}
			}
		}
		return best;
	}
}
