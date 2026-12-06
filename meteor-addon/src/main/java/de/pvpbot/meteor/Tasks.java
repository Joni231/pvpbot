package de.pvpbot.meteor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Mehr-Tick-Aktionen. step() gibt true zurück, sobald die Aktion fertig ist.
 */
final class Tasks {
	private Tasks() {
	}

	abstract static class Task {
		String name;
		int age;

		Task(String name) {
			this.name = name;
		}

		abstract boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e);

		void end(Bot b, Minecraft mc, LocalPlayer p) {
			b.selectWeapon(p);
		}
	}

	/** Kurz warten (z. B. bis Wasser ein Netz weggespült hat). */
	static final class WaitTask extends Task {
		private final int ticks;

		WaitTask(String name, int ticks) {
			super(name);
			this.ticks = ticks;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			b.evade(p, e);
			return age >= ticks;
		}
	}

	/** Wird erst beim Start erzeugt (z. B. Wand erst nach der Landung der Perle). */
	static final class LazyTask extends Task {
		private final Supplier<Task> supplier;
		private Task inner;
		private boolean init;

		LazyTask(Supplier<Task> supplier) {
			super("...");
			this.supplier = supplier;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (!init) {
				init = true;
				inner = supplier.get();
				if (inner == null) return true;
				name = inner.name;
			}
			inner.age++;
			return inner.step(b, mc, p, e);
		}

		@Override
		void end(Bot b, Minecraft mc, LocalPlayer p) {
			if (inner != null) inner.end(b, mc, p);
			else super.end(b, mc, p);
		}
	}

	/** Essen oder Trank trinken (Rechtsklick halten). */
	static final class EatTask extends Task {
		private final Predicate<ItemStack> food;
		private final int times;
		private final boolean evade;
		private int eaten, startCount = -1, pause;

		EatTask(String name, Predicate<ItemStack> food, int times, boolean evade) {
			super(name);
			this.food = food;
			this.times = Math.max(1, times);
			this.evade = evade;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 50 * times + 20) return true;
			if (evade) b.evade(p, e);
			if (pause > 0) {
				pause--;
				return false;
			}
			int now = Inv.count(food);
			if (startCount < 0) startCount = now;
			if (now < startCount) { // ein Stück gegessen
				eaten++;
				startCount = now;
				if (eaten >= times || now == 0) return true;
				pause = 2 + b.rnd.nextInt(3);
				return false;
			}
			if (now == 0) return true;
			int slot = Inv.ensureHotbar(food);
			if (slot < 0) return true;
			Inv.select(slot);
			b.ctl.use = true;
			b.ctl.sprint = false;
			if (!p.isUsingItem() && age % 4 == 1) b.useItemSwing(mc, p, InteractionHand.MAIN_HAND);
			return false;
		}

		@Override
		void end(Bot b, Minecraft mc, LocalPlayer p) {
			b.ctl.use = false;
			b.lastEatTick = b.tick;
			super.end(b, mc, p);
		}
	}

	/** Splash-Tränke oder EXP-Flaschen an die eigenen Füße werfen. */
	static final class ThrowTask extends Task {
		private final Predicate<ItemStack> item;
		private final int max, interval;
		private final BooleanSupplier keepGoing;
		private int thrown, next, settled;

		ThrowTask(String name, Predicate<ItemStack> item, int max, int interval, BooleanSupplier keepGoing) {
			super(name);
			this.item = item;
			this.max = max;
			this.interval = interval;
			this.keepGoing = keepGoing;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 30 + max * (interval + 2)) return true;
			if (thrown >= max) return true;
			if (thrown > 0 && keepGoing != null && !keepGoing.getAsBoolean()) return true;
			int slot = Inv.ensureHotbar(item);
			if (slot < 0) return true;
			b.aim.turn(p, p.getYRot(), 88f, 40f, 0f);
			if (p.getXRot() < 80f) {
				settled = 0;
				return false;
			}
			// erst werfen, wenn die Blickrichtung schon einen Tick lang beim Server angekommen ist
			if (++settled < 2 || age < next) return false;
			Inv.select(slot);
			if (b.useItemSwing(mc, p, InteractionHand.MAIN_HAND)) thrown++;
			next = age + interval + b.rnd.nextInt(2);
			return false;
		}
	}

	/** Enderperle mit vorher berechnetem Winkel werfen und auf die Landung warten. */
	static final class PearlTask extends Task {
		private final PearlSim.Throw t;
		private Vec3 start;
		private int thrownAt = -1, settled;

		PearlTask(String name, PearlSim.Throw t) {
			super(name);
			this.t = t;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (thrownAt < 0) {
				if (age > 30) return true;
				b.aim.turn(p, t.yaw(), t.pitch(), 50f, 0f);
				if (Aim.angle(p.getYRot(), p.getXRot(), t.yaw(), t.pitch()) > 0.8f) {
					settled = 0;
					return false;
				}
				if (++settled < 2) return false; // Blickrichtung erst beim Server ankommen lassen
				if (p.getDeltaMovement().horizontalDistance() > 0.08 && age < 12) return false; // erst ausrollen
				int slot = Inv.ensureHotbar(Inv::isPearl);
				if (slot < 0) return true;
				Inv.select(slot);
				if (!b.useItemSwing(mc, p, InteractionHand.MAIN_HAND)) return true;
				b.lastPearlTick = b.tick;
				start = p.position();
				thrownAt = age;
				return false;
			}
			return p.position().distanceTo(start) > 3.0 || age - thrownAt > 60;
		}
	}

	/** Blöcke oder Netze an bestimmte Positionen setzen (eins nach dem anderen, schnell). */
	static final class PlaceTask extends Task {
		private final List<BlockPos> targets;
		private final Predicate<ItemStack> item;
		private final boolean allowPlayers;
		private final int max;
		private int idx, placed, wait;
		private boolean sneak, fast;

		PlaceTask(String name, List<BlockPos> targets, Predicate<ItemStack> item, boolean allowPlayers, int max) {
			super(name);
			this.targets = targets;
			this.item = item;
			this.allowPlayers = allowPlayers;
			this.max = max;
		}

		/** Schnell setzen (Notfall, z. B. Netz-Trick). */
		PlaceTask fast() {
			fast = true;
			return this;
		}

		/** Beim Bauen schleichen (nicht von der Kante fallen). */
		PlaceTask sneaking() {
			sneak = true;
			return this;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (sneak) b.ctl.sneak = true;
			if (age > 100 || idx >= targets.size() || placed >= max) return true;
			int z = BotConfig.C.zufall;
			if (age == 1) wait = fast ? b.rnd.nextInt(2) : 2 + b.rnd.nextInt(2 + z / 20); // Reaktionszeit vor dem ersten Block
			if (wait > 0) {
				wait--;
				return false;
			}
			BlockPos target = targets.get(idx);
			if (!WorldUtil.isReplaceable(target) || (!allowPlayers && WorldUtil.anyPlayerIn(target))) {
				idx++;
				return false;
			}
			WorldUtil.Placement pl = WorldUtil.findPlacement(target, p.getEyePosition(), p.blockInteractionRange() - 0.25);
			if (pl == null) {
				idx++;
				return false;
			}
			int slot = Inv.ensureHotbar(item);
			if (slot < 0) return true;
			float[] r = Aim.rotationsTo(p.getEyePosition(), pl.hitVec());
			b.aim.turn(p, r[0], r[1], fast ? 50f : 22f + (100 - z) * 0.12f, 0.6f);
			if (Aim.angle(p.getYRot(), p.getXRot(), r[0], r[1]) > (fast ? 12f : 6f)) return false;
			Inv.select(slot);
			if (b.useItemOnSwing(mc, p, pl.toHit())) placed++;
			idx++;
			wait = fast ? b.rnd.nextInt(2) : 2 + b.rnd.nextInt(3 + z / 20); // kleine, unterschiedlich lange Pause
			return false;
		}
	}

	/** Eimer benutzen: Lava/Wasser setzen oder wieder einsammeln. */
	static final class BucketTask extends Task {
		private final Predicate<ItemStack> bucket;
		private final Vec3 aimPoint;
		private final Predicate<BlockPos> expectHit;
		private final ClipContext.Fluid fluidMode;
		private final Runnable onDone;
		private int settled;

		BucketTask(String name, Predicate<ItemStack> bucket, Vec3 aimPoint, Predicate<BlockPos> expectHit,
				   ClipContext.Fluid fluidMode, Runnable onDone) {
			super(name);
			this.bucket = bucket;
			this.aimPoint = aimPoint;
			this.expectHit = expectHit;
			this.fluidMode = fluidMode;
			this.onDone = onDone;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 25) return true;
			int slot = Inv.ensureHotbar(bucket);
			if (slot < 0) return true;
			float[] r = Aim.rotationsTo(p.getEyePosition(), aimPoint);
			b.aim.turn(p, r[0], r[1], 55f, 0f);
			if (Aim.angle(p.getYRot(), p.getXRot(), r[0], r[1]) > 1.0f) {
				settled = 0;
				return false;
			}
			if (++settled < 2) return false; // Blickrichtung erst beim Server ankommen lassen
			Vec3 eye = p.getEyePosition();
			Vec3 end = eye.add(p.getViewVector(1.0f).scale(p.blockInteractionRange()));
			BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluidMode, p));
			if (hit.getType() != HitResult.Type.BLOCK || !expectHit.test(hit.getBlockPos())) return age > 15;
			Inv.select(slot);
			b.useItemSwing(mc, p, InteractionHand.MAIN_HAND);
			if (onDone != null) onDone.run();
			return true;
		}
	}

	/**
	 * Gegner blockt: Attribute Swapping. Schwert-Cooldown voll aufladen, im selben Tick auf die Axt wechseln und
	 * schlagen (voller Cooldown + "Schild deaktivieren" der Axt), danach sofort zurück aufs Schwert.
	 * In 1 % der Fälle ist das Timing "verpasst": dann normal auf die Axt wechseln und deren Cooldown abwarten.
	 */
	static final class AxeTask extends Task {
		private final boolean late;

		AxeTask(boolean late) {
			super("Schild brechen (Axt)");
			this.late = late;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 40 || e == null) return true;
			if (!e.isBlocking() && age > 5) return true; // er hat das Schild runtergenommen
			float[] r = Aim.rotationsTo(p.getEyePosition(), b.aimPoint(e));
			b.aim.turn(p, r[0], r[1], b.aimSpeed(), b.aimNoise());
			double d = WorldUtil.distEyeToBox(p, e.getBoundingBox());
			b.ctl.forward = d > 2.6;
			int axe = Inv.ensureHotbar(Inv::isAxe);
			if (axe < 0) return true;
			boolean hits = WorldUtil.lookHits(p, e, b.reach(p));
			if (late) {
				Inv.select(axe);
				if (age >= 2 && p.getAttackStrengthScale(0f) >= 0.9f && hits) {
					if (b.attack(mc, p, e, true)) b.enemy.shieldDisabledUntil = b.tick + 95;
					return true;
				}
				return false;
			}
			b.selectWeapon(p); // Schwert in der Hand lassen, bis der Cooldown voll ist
			if (p.getAttackStrengthScale(0f) >= 0.98f && hits) {
				Inv.select(axe); // Wechsel und Schlag im selben Tick
				if (b.attack(mc, p, e, true)) b.enemy.shieldDisabledUntil = b.tick + 95;
				return true; // end() wechselt sofort zurück aufs Schwert
			}
			return false;
		}
	}

	/** Wasser-MLG bei einem echten Sturz (nicht nach Perlen). */
	static final class MlgTask extends Task {
		private BlockPos placed;
		private int settled;

		MlgTask() {
			super("Wasser-MLG");
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 80) return true;
			if (placed == null) {
				if (p.onGround() || p.isInWater()) return true;
				int slot = Inv.ensureHotbar(Inv::isWaterBucket);
				if (slot < 0) return true;
				Inv.select(slot);
				p.setXRot(90f);
				settled++;
				BlockPos g = WorldUtil.groundBelow(p, 12);
				if (g == null) return false;
				Vec3 eye = p.getEyePosition();
				double reach = p.blockInteractionRange() - 0.2;
				if (eye.y - (g.getY() + 1) > reach || settled < 2) return false;
				BlockHitResult hit = mc.level.clip(new ClipContext(eye, eye.add(0, -reach, 0),
					ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
				if (hit.getType() != HitResult.Type.BLOCK) return false;
				if (b.useItemSwing(mc, p, InteractionHand.MAIN_HAND)) {
					placed = hit.getBlockPos().relative(hit.getDirection());
					b.fluids.add(new Bot.PlacedFluid(placed, false, b.tick));
				}
				return false;
			}
			return p.onGround() || p.isInWater() || age > 60;
		}
	}

	/** Ein paar Blöcke hochbauen (springen und Block unter sich setzen), z. B. gegen mehrere Mobs. */
	static final class PillarTask extends Task {
		private final int height;
		private BlockPos base;
		private int placed;

		PillarTask(int height) {
			super("Hochbauen");
			this.height = height;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (age > 90 || placed >= height) return true;
			if (base == null) base = p.blockPosition();
			int slot = Inv.ensureHotbar(Inv::isWallBlock);
			if (slot < 0) return true;
			b.aim.turn(p, p.getYRot(), 90f, 40f, 0f);
			if (p.getXRot() < 80f) return false;
			BlockPos target = base.above(placed);
			if (WorldUtil.isSupport(target.above(2))) return true; // Decke im Weg
			if (p.onGround()) {
				if (p.blockPosition().getY() == target.getY()) b.ctl.jump = true;
				return false;
			}
			if (p.getY() >= target.getY() + 1.0 && WorldUtil.isReplaceable(target) && WorldUtil.isSupport(target.below())) {
				Inv.select(slot);
				BlockHitResult hit = new BlockHitResult(new Vec3(target.getX() + 0.5, target.getY(), target.getZ() + 0.5),
					Direction.UP, target.below(), false);
				if (b.useItemOnSwing(mc, p, hit)) placed++;
			}
			return false;
		}
	}

	record Click(int slot, int button, ContainerInput type) {
	}

	/** Inventar-Klicks nacheinander (Rüstung tauschen/ausziehen). */
	static final class ClickTask extends Task {
		private final List<Click> clicks;
		private int i, wait;

		ClickTask(String name, List<Click> clicks) {
			super(name);
			this.clicks = clicks;
		}

		@Override
		boolean step(Bot b, Minecraft mc, LocalPlayer p, LivingEntity e) {
			if (i == 0 && !Inv.usable()) return age > 20;
			if (wait > 0) {
				wait--;
				return false;
			}
			if (i >= clicks.size()) return true;
			Click c = clicks.get(i++);
			Inv.click(c.slot(), c.button(), c.type());
			wait = 1 + b.rnd.nextInt(2);
			return false;
		}
	}
}
