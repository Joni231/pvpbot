package de.pvpbot.meteor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Optional;

/**
 * Blöcke prüfen, Platzierungen berechnen, Sichtlinien und Gefahren erkennen.
 */
final class WorldUtil {
	private WorldUtil() {
	}

	static ClientLevel level() {
		return Minecraft.getInstance().level;
	}

	static BlockState state(BlockPos pos) {
		return level().getBlockState(pos);
	}

	static boolean isLava(BlockPos pos) {
		return level().getFluidState(pos).is(FluidTags.LAVA);
	}

	static boolean isFireOrLava(BlockPos pos) {
		BlockState s = state(pos);
		return isLava(pos) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.MAGMA_BLOCK);
	}

	static boolean isWater(BlockPos pos) {
		return level().getFluidState(pos).is(FluidTags.WATER);
	}

	static boolean isWebAt(BlockPos pos) {
		return state(pos).is(Blocks.COBWEB);
	}

	/** Fester Block, auf dem man stehen bzw. gegen den man etwas setzen kann. */
	static boolean isSupport(BlockPos pos) {
		BlockState s = state(pos);
		if (s.isAir() || s.canBeReplaced() || !level().getFluidState(pos).isEmpty()) return false;
		return !s.getShape(level(), pos).isEmpty();
	}

	/** Hier darf ein Block (oder ein Netz) hin. */
	static boolean isReplaceable(BlockPos pos) {
		BlockState s = state(pos);
		return (s.isAir() || s.canBeReplaced()) && level().getFluidState(pos).isEmpty() && !s.is(Blocks.COBWEB);
	}

	static boolean interactive(BlockState s) {
		Block b = s.getBlock();
		return s.hasBlockEntity() || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock
			|| b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof BedBlock || b instanceof CraftingTableBlock;
	}

	record Placement(BlockPos neighbor, Direction face, Vec3 hitVec) {
		BlockHitResult toHit() {
			return new BlockHitResult(hitVec, face, neighbor, false);
		}
	}

	/** Sucht einen Nachbarblock, gegen den man klicken kann, um an {@code target} etwas zu setzen. */
	static Placement findPlacement(BlockPos target, Vec3 eye, double range) {
		Placement best = null;
		double bestDist = Double.MAX_VALUE;
		for (Direction d : Direction.values()) {
			BlockPos n = target.relative(d);
			BlockState s = state(n);
			if (s.isAir() || s.canBeReplaced() || interactive(s)) continue;
			VoxelShape shape = s.getShape(level(), n);
			if (shape.isEmpty()) continue;
			AABB box = shape.bounds();
			Vec3 center = Vec3.atLowerCornerOf(n).add(box.getCenter());
			Vec3i v = d.getOpposite().getUnitVec3i();
			Vec3 hit = center.add((box.maxX - box.minX) * 0.5 * v.getX(), (box.maxY - box.minY) * 0.5 * v.getY(),
				(box.maxZ - box.minZ) * 0.5 * v.getZ());
			double dist = eye.distanceTo(hit);
			if (dist > range || dist >= bestDist) continue;
			bestDist = dist;
			best = new Placement(n, d.getOpposite(), hit);
		}
		return best;
	}

	static boolean anyPlayerIn(BlockPos pos) {
		AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
		for (Player pl : level().players()) {
			if (!pl.isSpectator() && pl.getBoundingBox().intersects(box)) return true;
		}
		return false;
	}

	static boolean inWeb(Entity e) {
		AABB b = e.getBoundingBox().deflate(0.001);
		BlockPos min = BlockPos.containing(b.minX, b.minY, b.minZ);
		BlockPos max = BlockPos.containing(b.maxX, b.maxY, b.maxZ);
		for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
			if (isWebAt(pos)) return true;
		}
		return false;
	}

	static boolean hasLOS(Vec3 from, Vec3 to) {
		return level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
			Minecraft.getInstance().player)).getType() == HitResult.Type.MISS;
	}

	static double distEyeToBox(LocalPlayer p, AABB b) {
		Vec3 e = p.getEyePosition();
		double x = Mth.clamp(e.x, b.minX, b.maxX);
		double y = Mth.clamp(e.y, b.minY, b.maxY);
		double z = Mth.clamp(e.z, b.minZ, b.maxZ);
		return e.distanceTo(new Vec3(x, y, z));
	}

	/** Trifft der aktuelle Blick das Ziel innerhalb der Reichweite, ohne dass ein Block (auch kein Netz) im Weg ist? */
	static boolean lookHits(LocalPlayer p, Entity t, double reach) {
		Vec3 eye = p.getEyePosition();
		Vec3 end = eye.add(p.getViewVector(1.0f).scale(reach));
		AABB box = t.getBoundingBox();
		Vec3 hit;
		if (box.contains(eye)) {
			hit = eye;
		} else {
			Optional<Vec3> o = box.clip(eye, end);
			if (o.isEmpty()) return false;
			hit = o.get();
		}
		return level().clip(new ClipContext(eye, hit, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p))
			.getType() == HitResult.Type.MISS;
	}

	static BlockPos groundBelow(Entity e, int max) {
		BlockPos start = e.blockPosition();
		for (int i = 1; i <= max; i++) {
			BlockPos q = start.below(i);
			if (isSupport(q)) return q;
		}
		return null;
	}

	/** Landeplatz einer Perle: keine Lava/kein Feuer, Boden höchstens 4 Blöcke tiefer. */
	static boolean safeLanding(Vec3 land) {
		BlockPos feet = BlockPos.containing(land.x, land.y + 0.01, land.z);
		if (isSupport(feet)) feet = feet.above();
		if (isFireOrLava(feet) || isFireOrLava(feet.above())) return false;
		for (int i = 1; i <= 4; i++) {
			BlockPos g = feet.below(i);
			if (isFireOrLava(g)) return false;
			if (isSupport(g)) return true;
		}
		return false;
	}

	/** Würde die geplante Bewegung in Lava, Feuer oder einen Abgrund (3+ Blöcke) führen? */
	static boolean dangerAhead(LocalPlayer p, boolean fw, boolean bw, boolean left, boolean right) {
		double f = (fw ? 1 : 0) - (bw ? 1 : 0);
		double s = (left ? 1 : 0) - (right ? 1 : 0);
		if (f == 0 && s == 0) return false;
		float yaw = p.getYRot() * Mth.DEG_TO_RAD;
		double fx = -Mth.sin(yaw), fz = Mth.cos(yaw);
		double lx = Mth.cos(yaw), lz = Mth.sin(yaw);
		double mx = fx * f + lx * s, mz = fz * f + lz * s;
		double len = Math.sqrt(mx * mx + mz * mz);
		mx /= len;
		mz /= len;
		BlockPos feet = BlockPos.containing(p.getX() + mx * 0.9, p.getY() + 0.01, p.getZ() + mz * 0.9);
		if (isFireOrLava(feet) || isFireOrLava(feet.below())) return true;
		if (isSupport(feet) || isWater(feet)) return false; // Wasser: hinterherschwimmen ist erlaubt
		for (int i = 1; i <= 3; i++) {
			if (isSupport(feet.below(i)) || isWater(feet.below(i))) return false;
		}
		return true;
	}
}
