package de.pvpbot.meteor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Das "Gehirn": entscheidet jeden Tick, was als Nächstes passiert.
 */
public final class Bot {
	public static final Bot INSTANCE = new Bot();

	record PlacedFluid(BlockPos pos, boolean lava, int placedAt) {
	}

	final Random rnd = new Random();
	final Controls ctl = new Controls();
	final Aim aim = new Aim(rnd);
	final Deque<Tasks.Task> queue = new ArrayDeque<>();
	final List<PlacedFluid> fluids = new ArrayList<>();
	final Item[] snapshot = new Item[9];
	private final Map<String, Integer> holdCount = new HashMap<>();
	private final Map<String, Integer> holdNeed = new HashMap<>();

	boolean active;
	Enemy enemy;
	Tasks.Task task;
	LivingEntity secondary;
	String mode = "";
	int tick, waitTicks;
	int lastPearlTick, lastWebTick, lastLavaTick, lastWaterTick, lastWallTick, lastRestockTick, lastEatTick,
		lastHurtTick, lastAxeTick, lastPotTick, lastAttackTick, lastRetreatTick;
	int prevOurHurt, strafeDir, strafeTimer, extraDelay, useHeldTicks, ourShieldDisabledUntil, aimOffsetTimer, hpJitter;
	int potJitter = 60;
	int stuckTicks, lastBridgeTick = -1000, prefTimer, hesitate;
	double prefDist = 2.2, awayDist = 7, evadeDist = 3.5;
	int awayTimer, evadeTimer, noChaseUntil;
	// Nach dem Kill: 0 = normal, 1 = Verteidigungsmodus (Spieler nur zurückschlagen), 3 = Mobs aufräumen
	static final int AFTER_NONE = 0, AFTER_DEFEND = 1, AFTER_MOBS = 3;
	boolean defendNow;
	int lateTicks, lastWebTrapTick = -1000;
	int afterMode, afterUntil;
	boolean pillared;
	private static final java.util.Set<String> PEACEFUL_MOBS = java.util.Set.of("creeper", "enderman", "zombified_piglin", "piglin");
	boolean armed, armedCrit, awayLeft;
	float lastCharge, chargeRate = 0.08f, nextThr = 0.95f;
	Vec3 aimOffset = Vec3.ZERO;
	Vec3 lastTargetPos;
	Vec3 targetVel = Vec3.ZERO;

	private Bot() {
	}

	// =====================================================================
	// Start / Stop
	// =====================================================================

	public boolean isActive() {
		return active;
	}

	public void start(String name) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer p = mc.player;
		if (p == null) return;
		if (active) {
			active = false;
			ctl.releaseAll(mc);
		}
		enemy = new Enemy(name);
		task = null;
		queue.clear();
		fluids.clear();
		holdCount.clear();
		holdNeed.clear();
		secondary = null;
		tick = 0;
		waitTicks = 0;
		armed = false;
		extraDelay = 0;
		useHeldTicks = 0;
		lastTargetPos = null;
		targetVel = Vec3.ZERO;
		noChaseUntil = 0;
		afterMode = AFTER_NONE;
		lastWebTrapTick = -1000;
		lateTicks = 0;
		pillared = false;
		ourShieldDisabledUntil = 0;
		mode = "Start";
		lastPearlTick = lastWebTick = lastLavaTick = lastWaterTick = lastWallTick = lastRestockTick = lastEatTick =
			lastHurtTick = lastAxeTick = lastPotTick = lastAttackTick = lastRetreatTick = -1000;
		for (int i = 0; i < 9; i++) {
			ItemStack s = p.getInventory().getItem(i);
			snapshot[i] = s.isEmpty() ? null : s.getItem();
		}
		active = true;
		msg("An – Ziel: " + name + ". Modul ausschalten = du übernimmst wieder.");
	}

	/** Testmodus: ein beliebiges Lebewesen (z. B. Schaufensterpuppe oder Mob) als Ziel. */
	public void startEntity(LivingEntity target) {
		start(target.getName().getString());
		if (active && enemy != null) {
			enemy.entityId = target.getId();
			enemy.entity = target;
		}
	}

	/** Das Lebewesen, auf das der Spieler gerade schaut (bis {@code range} Blöcke). */
	public static LivingEntity findLookedAt(LocalPlayer p, double range) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) return null;
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getViewVector(1.0f);
		LivingEntity best = null;
		double bestAngle = 12.0;
		for (Entity ent : level.getEntities(p, p.getBoundingBox().inflate(range), x -> x instanceof LivingEntity && x.isAlive())) {
			Vec3 c = ent.getBoundingBox().getCenter();
			Vec3 to = c.subtract(eye);
			double dist = to.length();
			if (dist < 0.1 || dist > range) continue;
			double cos = Mth.clamp(to.scale(1.0 / dist).dot(look), -1.0, 1.0);
			double angle = Math.toDegrees(Math.acos(cos));
			if (angle < bestAngle && WorldUtil.hasLOS(eye, c)) {
				bestAngle = angle;
				best = (LivingEntity) ent;
			}
		}
		return best;
	}

	public void stop(String reason) {
		Minecraft mc = Minecraft.getInstance();
		boolean was = active;
		active = false;
		LocalPlayer p = mc.player;
		if (task != null && p != null) {
			try {
				task.end(this, mc, p);
			} catch (RuntimeException ignored) {
			}
		}
		task = null;
		queue.clear();
		fluids.clear();
		armed = false;
		ctl.releaseAll(mc);
		if (p != null && was) {
			if (p.isUsingItem() && mc.gameMode != null) mc.gameMode.releaseUsingItem(p);
			try {
				restoreLayout(p);
				selectWeapon(p);
			} catch (RuntimeException ignored) {
			}
			msg(reason);
		}
	}

	void msg(String s) {
		LocalPlayer p = Minecraft.getInstance().player;
		if (p != null) p.sendSystemMessage(Component.literal("§6[PvP-Bot]§r " + s));
	}

	public void drawHud(GuiGraphicsExtractor g) {
		if (!active) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		String s = "PvP-Bot | Ziel: " + (enemy == null ? "-" : enemy.name) + " | " + mode + (Arena.active() ? " | Arena" : "");
		int w = mc.font.width(s);
		g.fill(2, 2, 8 + w, 15, 0x90000000);
		g.text(mc.font, s, 5, 5, 0xFFFFFFFF);
	}

	// =====================================================================
	// Haupt-Tick
	// =====================================================================

	public void tick(Minecraft mc) {
		if (!active) return;
		LocalPlayer p = mc.player;
		ClientLevel level = mc.level;
		if (p == null || level == null || mc.gameMode == null) {
			active = false;
			task = null;
			queue.clear();
			return;
		}
		tick++;
		if (p.isDeadOrDying()) {
			stop("Du bist gestorben – Bot aus.");
			return;
		}
		if (mc.gui.screen() != null) { // Chat, Inventar usw. offen -> pausieren
			ctl.releaseAll(mc);
			return;
		}

		LivingEntity e = resolveEnemy(level, p);
		// Verteidigungsmodus: nur wer angreift, wird zurückgeschlagen – niemand wird verfolgt
		if (afterMode == AFTER_DEFEND && (e == null || e.isDeadOrDying() || e.distanceTo(p) > 10f)) {
			LivingEntity threat = findThreat(level, p, true);
			if (threat == null) {
				defendIdle(mc, p);
				return;
			}
			retarget(threat, false);
			e = threat;
		}
		if (e == null) {
			if (enemy.seen) {
				boolean dead = enemy.hp() <= 5f;
				nextTargetOrStop(level, p, dead
					? enemy.name + " ist weg – wahrscheinlich besiegt. Du hast wieder die Kontrolle."
					: enemy.name + " ist außer Sicht oder offline – Bot aus.", dead);
				return;
			}
			ctl.releaseAll(mc);
			mode = "Warte, bis " + enemy.name + " in Sicht ist";
			if (++waitTicks > 20 * 120) stop(enemy.name + " ist nicht aufgetaucht – Bot aus.");
			return;
		}
		if (!enemy.seen) {
			enemy.seen = true;
			msg(enemy.name + " ist in Sicht – los geht's!");
		}
		if (e.isDeadOrDying()) {
			nextTargetOrStop(level, p, enemy.name + " besiegt! Du hast wieder die Kontrolle.", true);
			return;
		}

		enemy.update(e, tick);
		Vec3 ep = e.position();
		targetVel = lastTargetPos == null ? Vec3.ZERO : ep.subtract(lastTargetPos);
		// Gegner hat sich weggeperlt (Teleport weg von uns) -> nicht hinterherperlen, Zeit selbst nutzen
		if (lastTargetPos != null && targetVel.length() > 4.0 && ep.distanceTo(p.position()) > lastTargetPos.distanceTo(p.position()) + 3.0) {
			noChaseUntil = tick + 200 + rnd.nextInt(200);
		}
		lastTargetPos = ep;
		// Hat die Axt sein Schild nicht deaktiviert (er blockt weiter), Combo-Modus abbrechen.
		if (enemy.blocking() && tick < enemy.shieldDisabledUntil && tick - lastAxeTick > 10) enemy.shieldDisabledUntil = 0;
		if (p.hurtTime > 0 && prevOurHurt == 0) lastHurtTick = tick;
		prevOurHurt = p.hurtTime;
		float charge = p.getAttackStrengthScale(0f);
		if (charge > lastCharge && charge < 1f) chargeRate = Mth.clamp(charge - lastCharge, 0.03f, 0.5f);
		lastCharge = charge;
		if (tick % 10 == 0) updateSecondary(level, p, e);
		if (tick % 200 == 0) hpJitter = rnd.nextInt(3) - 1;

		ctl.clear();

		// Notfall: Sturz -> Wasser-MLG hat immer Vorrang
		if (BotConfig.C.wasser && !(task instanceof Tasks.MlgTask) && shouldMlg(p)) {
			if (task != null) {
				try {
					task.end(this, mc, p);
				} catch (RuntimeException ignored) {
				}
			}
			queue.clear();
			task = new Tasks.MlgTask();
		}
		if (task == null && !queue.isEmpty()) nextFromQueue();
		if (task == null) {
			scheduleFluidPickup(p);
			if (!queue.isEmpty()) nextFromQueue();
		}

		if (task != null) {
			runTask(mc, p, e);
		} else {
			mode = "Nahkampf";
			try {
				decide(mc, p, e);
			} catch (RuntimeException ignored) {
			}
		}
		ctl.apply(mc);
	}

	private void runTask(Minecraft mc, LocalPlayer p, LivingEntity e) {
		mode = task.name;
		boolean done;
		try {
			task.age++;
			done = task.step(this, mc, p, e);
		} catch (RuntimeException ex) {
			done = true;
		}
		if (done) {
			try {
				task.end(this, mc, p);
			} catch (RuntimeException ignored) {
			}
			task = null;
		}
	}

	/** Verteidigungsmodus ohne Angreifer: stehen bleiben, heilen, Tränke, nachfüllen. */
	private void defendIdle(Minecraft mc, LocalPlayer p) {
		if (enemy == null || enemy.entityId != -2) {
			enemy = new Enemy("—");
			enemy.entityId = -2;
			enemy.seen = true;
		}
		ctl.clear();
		if (BotConfig.C.wasser && !(task instanceof Tasks.MlgTask) && shouldMlg(p)) {
			queue.clear();
			task = new Tasks.MlgTask();
		}
		if (task == null && !queue.isEmpty()) nextFromQueue();
		if (task == null) scheduleFluidPickup(p);
		if (task == null && !queue.isEmpty()) nextFromQueue();
		if (task != null) {
			runTask(mc, p, null);
		} else {
			mode = "Verteidigen – wartet (G = übernehmen)";
			BotConfig c = BotConfig.C;
			int foodSpare = Inv.count(Inv::isAnyFood) - c.essenReserve;
			Predicate<ItemStack> gap = foodSpare > 0 ? Inv.bestGapple() : null;
			if (gap != null && p.getHealth() < p.getMaxHealth() - 4f && tick - lastEatTick > 40) {
				begin(new Tasks.EatTask("Gapple essen", gap, 1, false));
			} else if (c.traenke && tick - lastPotTick > 20) {
				Tasks.Task pot = potionTask(p, true, true);
				if (pot != null) {
					lastPotTick = tick;
					begin(pot);
				}
			}
			if (task == null && c.nachfuellen && tick - lastRestockTick > 10 && restockOnce(p)) lastRestockTick = tick;
		}
		ctl.apply(mc);
	}

	private void nextFromQueue() {
		task = queue.poll();
		holdCount.clear();
	}

	private void begin(Tasks.Task t) {
		if (t == null) return;
		task = t;
		holdCount.clear();
	}

	private void beginAll(Tasks.Task... tasks) {
		List<Tasks.Task> list = new ArrayList<>();
		for (Tasks.Task t : tasks) if (t != null) list.add(t);
		if (list.isEmpty()) return;
		for (int i = list.size() - 1; i >= 1; i--) queue.addFirst(list.get(i));
		begin(list.get(0));
	}

	// =====================================================================
	// Entscheidungen
	// =====================================================================

	private void decide(Minecraft mc, LocalPlayer p, LivingEntity e) {
		BotConfig c = BotConfig.C;
		Vec3 eye = p.getEyePosition();
		double d = WorldUtil.distEyeToBox(p, e.getBoundingBox());
		double hd = Math.sqrt(sq(p.getX() - e.getX()) + sq(p.getZ() - e.getZ()));
		double reach = reach(p);
		boolean los = WorldUtil.hasLOS(eye, e.getEyePosition());
		boolean inWeb = WorldUtil.inWeb(p);
		boolean hasFR = effTicks(p, MobEffects.FIRE_RESISTANCE) > 60;
		float ourHp = p.getHealth() + p.getAbsorptionAmount();
		boolean enemyLower = enemy.hp() < ourHp - 1.5f;
		int foodSpare = Inv.count(Inv::isAnyFood) - c.essenReserve;
		int pearlSpare = Inv.count(Inv::isPearl) - c.perlenReserve;
		Predicate<ItemStack> gap = foodSpare > 0 ? Inv.bestGapple() : null;
		boolean calm = d > 7 || !los || (enemy.eating() && d > 4.5) || (enemy.webbed && d > 3.5);
		defendNow = afterMode == AFTER_DEFEND && e instanceof Player;

		// 1) Brennen ohne Feuerresistenz -> Wasser daneben, fließt zu uns und löscht
		if (c.wasser && p.isOnFire() && !hasFR && !p.isInLava() && !p.isInWater() && tick - lastWaterTick > 40
			&& Inv.has(Inv::isWaterBucket) && queueWaterNextTo(p, e)) return;

		// 2) Im Netz und kassiert Treffer -> Wasser spült das Netz weg
		if (c.wasser && inWeb && tick - lastHurtTick < 15 && d < 4 && tick - lastWaterTick > 40
			&& Inv.has(Inv::isWaterBucket) && queueWaterNextTo(p, e)) return;

		// Mehrere Mobs am Hals -> ein bisschen hochbauen und von oben schlagen
		boolean mobFight = afterMode == AFTER_MOBS || !(e instanceof Player);
		if (mobFight && !pillared && p.onGround() && ourHp < 16 && countMobs(WorldUtil.level(), p, 5) >= 2
			&& Inv.has(Inv::isWallBlock) && !WorldUtil.isSupport(p.blockPosition().above(2))
			&& !WorldUtil.isSupport(p.blockPosition().above(3))) {
			pillared = true;
			begin(new Tasks.PillarTask(2 + rnd.nextInt(2)));
			return;
		}

		// 0) Arena: wurden wir rausgeschubst, sofort zurück
		boolean enemyOut = Arena.active() && !Arena.inside(e.getX(), e.getZ(), 0.0);
		if (Arena.active() && !Arena.inside(p.getX(), p.getZ(), 0.3)) {
			returnToArena(p);
			return;
		}

		// 3) Rüstung nie kaputt gehen lassen
		Tasks.Task armor = armorSafetyTask(p);
		if (armor != null) {
			begin(armor);
			return;
		}

		// 4a) Netz-Trick: einnetzen, Gapple essen, mit Wasser alles wieder weg (statt wegzupearlen)
		boolean losingNow = ourHp <= c.rueckzugLeben + hpJitter && d < 5 && !enemyLower;
		boolean healPressure = ourHp <= c.gappleLeben + hpJitter && d < 4.5 && !enemyLower && !enemy.eating() && !enemy.webbed;
		boolean canWebTrap = c.netze && c.wasser && Inv.count(Inv::isWeb) >= 3 && Inv.has(Inv::isWaterBucket) && gap != null
			&& !inWeb && p.onGround() && !p.isInWater() && tick - lastWebTrapTick > 200;
		if (canWebTrap && ourHp > 5f && (losingNow || healPressure) && react("webtrap", true)) {
			startWebTrap(p, e, gap);
			return;
		}

		// 4) Rückzug: wegpearlen, Wand, Tränke, Gapples. Nicht, wenn der Gegner niedriger ist.
		boolean outnumbered = secondary != null && secondary.distanceTo(p) < 5f
			&& (Inv.isWeapon(secondary.getMainHandItem()) || isHostileMob(secondary))
			&& (ourHp < 14f || Inv.count(Inv::isGapple) < 3
			|| Inv.armorScore(e) + Inv.armorScore(secondary) > 2 * Inv.armorScore(p) + 4);
		boolean lowAndLosing = ourHp <= c.rueckzugLeben + hpJitter && d < 5 && !enemyLower;
		if ((lowAndLosing || outnumbered) && foodSpare > 0 && tick - lastRetreatTick > 100 && react("retreat", true)) {
			startRetreat(p, e, c.perlen && pearlSpare > 0);
			return;
		}

		// 5) Vor Ort heilen, wenn es gerade geht (im Netz, Gegner isst, Gegner im Netz/in Lava, Abstand)
		boolean needHeal = ourHp <= c.gappleLeben + hpJitter
			|| (p.getHealth() < p.getMaxHealth() - 6f && !p.hasEffect(MobEffects.REGENERATION));
		boolean safeToEat = inWeb || (enemy.eating() && d > 3.2) || (enemy.webbed && d > 2.8)
			|| (e.isInLava() && d > 2.5) || d > 5.5 || !los;
		boolean pressOn = enemyLower && d <= reach + 1.0 && ourHp > 6f;
		if (needHeal && safeToEat && !pressOn && gap != null && tick - lastEatTick > 10 && react("heal", true)) {
			Tasks.Task wall = (enemy.bow() && d > 5) ? wallTask(p) : null;
			beginAll(wall, new Tasks.EatTask("Gapple essen", gap, 1, true));
			return;
		}

		// 6) Gegner isst -> wir essen auch
		if (enemy.eating() && d > 3.5 && react("coeat", true)) {
			if (gap != null && p.getHealth() < p.getMaxHealth() - 2f) {
				begin(new Tasks.EatTask("Mitessen (Gapple)", gap, 1, true));
				return;
			}
			Predicate<ItemStack> food = Inv.bestFood();
			if (food != null && foodSpare > 0 && p.getFoodData().getFoodLevel() < 20
				&& p.getFoodData().getSaturationLevel() < 6f) {
				begin(new Tasks.EatTask("Mitessen", food, 1, true));
				return;
			}
		}

		// 7) Sicher -> 2 Gapples hintereinander für volle Sättigung
		if (calm && gap != null && foodSpare >= 2 && tick - lastEatTick > 80
			&& (p.getFoodData().getSaturationLevel() < 8f || p.getHealth() < p.getMaxHealth() - 1f) && react("topoff", true)) {
			begin(new Tasks.EatTask("2 Gapples (Sättigung)", gap, 2, d < 7));
			return;
		}

		// 8) Normaler Hunger
		if (calm && foodSpare > 0 && p.getFoodData().getFoodLevel() <= 14 && tick - lastEatTick > 40) {
			Predicate<ItemStack> food = Inv.bestFood();
			if (food != null) {
				begin(new Tasks.EatTask("Essen", food, 1, d < 7));
				return;
			}
		}

		// 9) Stärke, Speed, Feuerresistenz immer aktiv halten
		if (c.traenke && tick - lastPotTick > 20) {
			Tasks.Task pot = potionTask(p, d > 4.6 || !los, calm && d > 6);
			if (pot != null) {
				lastPotTick = tick;
				begin(pot);
				return;
			}
		}

		// 10) Rüstung mit EXP reparieren, solange es ruhig ist
		if (c.reparieren && calm && d > 6 && armorBelow(p, c.reparierenProzent / 100f) && Inv.has(Inv::isXp)) {
			begin(new Tasks.ThrowTask("Rüstung reparieren", Inv::isXp, 64, 3, () -> armorBelow(p, 0.7f) && enemyFar(5.5)));
			return;
		}

		// 11) Hotbar nachfüllen
		if (c.nachfuellen && tick - lastRestockTick > (calm ? 6 : 14) && restockOnce(p)) lastRestockTick = tick;

		// 11b) Gegner außerhalb der Arena -> nicht angreifen, Abstand + Wand
		if (enemyOut) {
			enemyOutside(p, e, d, los, pearlSpare);
			return;
		}

		// 12) Perle hinterher (zu weit weg oder hinter einer Wand)
		boolean blocked = !los && !WorldUtil.hasLOS(p.position().add(0, 0.5, 0), e.position().add(0, 0.5, 0));
		boolean enemyInHole = e.getY() < p.getY() - 1.8 && hd < 5.5 && !p.isInWater() && !e.isInWater();
		if (!defendNow && !enemyInHole && tick >= noChaseUntil && c.perlen && pearlSpare > 0 && tick - lastPearlTick > 40
			&& ((hd > c.perleAbstand && hd < 45) || (blocked && hd > 3.5 && hd < 40)) && react("pearl", true)) {
			PearlSim.Throw t = PearlSim.toward(p, e, blocked);
			if (t != null) {
				begin(new Tasks.PearlTask("Perle zum Gegner", t));
				return;
			}
			lastPearlTick = tick - 20; // später nochmal versuchen
		}

		// 13) Lava (mit eigener Feuerresistenz aggressiv, sonst nur mit Abstand)
		if (c.lava && !defendNow && !enemy.fireRes && tick - lastLavaTick > 100 && !enemy.webbed && !e.isInWater() && !e.isInLava()
			&& d >= 1.4 && d <= 4.2 && hd >= (hasFR ? 2.5 : 3.5) && rnd.nextInt(6) == 0 && Inv.has(Inv::isLavaBucket)) {
			Tasks.Task t = lavaTask(p, e, hasFR);
			if (t != null) {
				lastLavaTick = tick;
				begin(t);
				return;
			}
		}

		// 14) Netz an seine Füße
		if (c.netze && tick - lastWebTick > 70 && !enemy.webbed && d <= 3.6 && e.onGround() && rnd.nextInt(14) == 0
			&& Inv.has(Inv::isWeb)) {
			BlockPos t = e.blockPosition();
			if (WorldUtil.isReplaceable(t)) {
				lastWebTick = tick + rnd.nextInt(60);
				begin(new Tasks.PlaceTask("Netz setzen", List.of(t), Inv::isWeb, true, 1));
				return;
			}
		}

		// 15) Er blockt -> mit der Axt sein Schild deaktivieren
		if (enemy.blocking() && tick >= enemy.shieldDisabledUntil && tick - lastAxeTick > 40 && d <= reach + 0.3
			&& Inv.has(Inv::isAxe) && react("axe", true)) {
			lastAxeTick = tick;
			begin(new Tasks.AxeTask(rnd.nextInt(100) == 0));
			return;
		}

		// 15b) Er hat sich weggeperlt -> wir bleiben, solange er weit weg ist (heilen läuft oben über "calm")
		if (tick < noChaseUntil && hd > 8) {
			mode = "Gegner hat sich weggeperlt – bleibe";
			float[] rr = Aim.rotationsTo(p.getEyePosition(), e.getEyePosition());
			aim.turn(p, rr[0], rr[1], 20f, aimNoise());
			armed = false;
			return;
		}

		// 16) Gegner unten im Loch -> an die Kante schleichen und runterhauen
		if (enemyInHole && p.onGround()) {
			holeFight(mc, p, e, d, hd);
			return;
		}
		stuckTicks = 0;

		// 17) Nahkampf
		melee(mc, p, e, d, inWeb);
	}

	// =====================================================================
	// Nahkampf mit Krits
	// =====================================================================

	private void melee(Minecraft mc, LocalPlayer p, LivingEntity e, double d, boolean inWeb) {
		BotConfig c = BotConfig.C;
		double reach = reach(p);

		int ws = Inv.bestWeaponSlot();
		if (ws < 0) ws = Inv.ensureHotbar(Inv::isWeapon);
		if (ws >= 0) Inv.select(ws);

		// Fokus auf das erste Ziel; den zweiten nur schlagen, wenn das erste gerade außer Reichweite ist
		Entity hitTarget = e;
		double hitD = d;
		if (secondary != null && d > reach + 0.5) {
			double d2 = WorldUtil.distEyeToBox(p, secondary.getBoundingBox());
			if (d2 <= reach) {
				hitTarget = secondary;
				hitD = d2;
			}
		}

		float[] r = Aim.rotationsTo(p.getEyePosition(), aimPoint(hitTarget));
		aim.turn(p, r[0], r[1], aimSpeed(), aimNoise());

		// Fliegt der Gegner gerade von uns weg (Knockback) oder läuft er weg?
		Vec3 rel = hitTarget.position().subtract(p.position());
		Vec3 relH = new Vec3(rel.x, 0, rel.z);
		Vec3 vel = hitTarget == e ? targetVel : Vec3.ZERO;
		double away = relH.lengthSqr() > 1.0E-4 ? vel.dot(relH.normalize()) : 0;
		boolean knockedAway = away > 0.12;
		boolean comboWindow = tick - lastAttackTick < 16;

		// ---- Bewegung: dranbleiben statt im Kreis laufen ----
		ctl.forward = hitD > 2.0 || knockedAway;
		ctl.back = hitD < 0.9 && !comboWindow && rnd.nextInt(4) == 0;
		ctl.sprint = !inWeb && (hitD > 2.4 || knockedAway || comboWindow);
		if (tick - lastAttackTick == 1 && rnd.nextInt(100) < 70) { // W-Tap: kurz loslassen, dann neu ansprinten
			ctl.forward = false;
			ctl.sprint = false;
		}
		if (!comboWindow && hitD < 3.2) { // nur ab und zu kurz seitlich, meistens gerade drauf
			if (--strafeTimer <= 0) {
				int x = rnd.nextInt(10);
				strafeDir = x < 2 ? -1 : (x < 4 ? 1 : 0);
				strafeTimer = 6 + rnd.nextInt(14);
			}
			ctl.left = strafeDir < 0;
			ctl.right = strafeDir > 0;
		} else {
			strafeDir = 0;
		}
		if (p.onGround() && ctl.forward && (p.horizontalCollision || (hitD > 6 && ctl.sprint && rnd.nextInt(3) == 0))) {
			ctl.jump = true;
		}
		if (moveBlocked(p, ctl.forward, ctl.back, ctl.left, ctl.right)) {
			ctl.left = false;
			ctl.right = false;
			if (moveBlocked(p, ctl.forward, ctl.back, false, false)) {
				ctl.forward = false;
				ctl.back = false;
				ctl.sprint = false;
				ctl.jump = false;
			}
		}

		// Verteidigungsmodus: etwas Bewegung für Combos, aber niemanden verfolgen
		if (defendNow && hitD > 4.5) {
			ctl.forward = false;
			ctl.sprint = false;
			ctl.jump = false;
			mode = "Verteidigen";
		}
		// Im Wasser: an der Oberfläche bleiben und hinterherschwimmen
		if (p.isInWater()) ctl.jump = true;

		boolean hasShield = c.schild && p.getOffhandItem().is(Items.SHIELD) && tick >= ourShieldDisabledUntil;

		// Pfeile aus der Distanz -> Schild hoch
		if (enemy.bow() && d > 5 && hasShield) {
			mode = "Pfeile blocken";
			ctl.use = true;
			ctl.sprint = false;
			armed = false;
			trackUse(p, true);
			return;
		}

		float charge = p.getAttackStrengthScale(0f);
		boolean critPossible = c.krits && !p.isInWater() && !p.isInLava() && !p.onClimbable() && !inWeb
			&& !p.isPassenger() && !WorldUtil.isSupport(p.blockPosition().above(2));
		boolean falling = !p.onGround() && p.getDeltaMovement().y < 0 && p.fallDistance > 0;
		boolean finishing = enemy.hp() <= 3.5f && hitTarget == e;
		// Bleibt er nah -> Krit. Müssen wir hinterher -> Sprint-Treffer mit extra Knockback (Combo).
		boolean chase = knockedAway || hitD > reach - 0.3;
		boolean wantCrit = critPossible && !chase;

		// Vorbereiteten Schlag aus dem letzten Tick ausführen
		if (armed) {
			armed = false;
			boolean ok = !armedCrit || falling || finishing;
			if (charge >= nextThr && ok && WorldUtil.lookHits(p, hitTarget, reach)) {
				attack(mc, p, hitTarget);
				trackUse(p, false);
				return;
			}
		}

		// Für Krits rechtzeitig springen, damit der Schlag beim Fallen mit vollem Cooldown kommt
		float ticksToFull = (1f - charge) / Math.max(chargeRate, 0.03f);
		if (wantCrit && hitD <= reach + 1.0 && p.onGround() && ticksToFull <= 6 + rnd.nextInt(3)
			&& !(finishing && charge >= nextThr)) {
			ctl.jump = true;
		}

		// Schlag für den nächsten Tick vorbereiten
		boolean readyNext = charge + chargeRate >= nextThr;
		boolean lateHold = false;
		if (lateTicks > 0 && readyNext) { // "über 100 %": erst wenn ganz voll, dann einen Tick später
			if (charge < 0.999f) lateHold = true;
			else lateTicks = 0;
		}
		if (readyNext && !lateHold && hitD <= reach + 0.25 && extraDelay <= 0) {
			if (!wantCrit) { // Sprint-Treffer: Sprint bleibt an -> mehr Knockback
				armed = true;
				armedCrit = false;
				ctl.use = false;
				ctl.forward = true;
				ctl.sprint = !inWeb;
				trackUse(p, false);
				return;
			}
			if (finishing || (!p.onGround() && p.getDeltaMovement().y < 0.08)) { // Krit: Sprint und Schild loslassen
				armed = true;
				armedCrit = true;
				ctl.sprint = false;
				ctl.use = false;
				p.setSprinting(false);
				trackUse(p, false);
				return;
			}
		}
		if (extraDelay > 0) extraDelay--;

		// Schild nur, wenn er nah dran ist und zurückschlagen kann – nicht, während wir ihn wegdrücken
		boolean shieldOk = hasShield && hitD < 2.8 && charge < 0.75f && !knockedAway && !e.getMainHandItem().is(ItemTags.AXES)
			&& tick >= enemy.shieldDisabledUntil;
		if (shieldOk && !ctl.jump && rnd.nextInt(100) < 85) {
			ctl.use = true;
			ctl.sprint = false;
		}
		if (tick < enemy.shieldDisabledUntil || (comboWindow && knockedAway)) mode = "Combo";
		trackUse(p, ctl.use);
	}

	/** Gegner im Loch: schleichend zur Kante, von oben schlagen, notfalls einen Block nach vorne bauen. */
	private void holeFight(Minecraft mc, LocalPlayer p, LivingEntity e, double d, double hd) {
		mode = "Gegner im Loch";
		double reach = reach(p);
		int ws = Inv.bestWeaponSlot();
		if (ws >= 0) Inv.select(ws);
		float[] r = Aim.rotationsTo(p.getEyePosition(), aimPoint(e));
		aim.turn(p, r[0], r[1], aimSpeed(), aimNoise());

		ctl.sneak = true; // Schleichen: man fällt nicht von der Kante
		boolean inReach = d <= reach;
		ctl.forward = !inReach || hd > 1.5;
		if (Arena.leaves(p, ctl.forward, false, false, false)) ctl.forward = false;

		// Normale Treffer mit vollem Cooldown (kein Sprung am Rand)
		float charge = p.getAttackStrengthScale(0f);
		if (charge >= nextThr && extraDelay <= 0 && WorldUtil.lookHits(p, e, reach)) {
			attack(mc, p, e);
			stuckTicks = 0;
			return;
		}
		if (extraDelay > 0) extraDelay--;

		// An der Kante festgehangen und trotzdem nicht in Reichweite -> Block nach vorne bauen
		if (!inReach && ctl.forward && p.getDeltaMovement().horizontalDistance() < 0.02) stuckTicks++;
		else stuckTicks = 0;
		if (stuckTicks >= 5 && tick - lastBridgeTick > 12 && Inv.has(Inv::isWallBlock)) {
			double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ();
			Direction dir = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
			BlockPos under = BlockPos.containing(p.getX(), p.getY() - 0.5, p.getZ());
			BlockPos target = WorldUtil.isReplaceable(under) ? under : under.relative(dir);
			if (WorldUtil.isReplaceable(target) && !WorldUtil.anyPlayerIn(target)
				&& Arena.inside(target.getX() + 0.5, target.getZ() + 0.5, 0)) {
				lastBridgeTick = tick;
				stuckTicks = 0;
				begin(new Tasks.PlaceTask("Zum Loch hinbauen", List.of(target), Inv::isWallBlock, false, 1).sneaking());
			}
		}
	}

	boolean attack(Minecraft mc, LocalPlayer p, Entity t) {
		return attack(mc, p, t, false);
	}

	boolean attack(Minecraft mc, LocalPlayer p, Entity t, boolean noMiss) {
		if (!noMiss && rnd.nextFloat() < missChance()) { // absichtlich nicht perfekt
			extraDelay = 2 + rnd.nextInt(5);
			return false;
		}
		mc.gameMode.attack(p, t);
		p.swing(InteractionHand.MAIN_HAND, p.getMainHandItem().getAttackAnimation(), false);
		p.connection.send(ServerboundPunchPacket.INSTANCE);
		lastAttackTick = tick;
		if (t == enemy.entity) enemy.lastOurHitTick = tick;
		nextThr = 0.98f + rnd.nextFloat() * 0.02f; // 98–100 %
		lateTicks = rnd.nextInt(100) < 35 ? 1 : 0;  // manchmal minimal zu spät (100–102 %)
		return true;
	}

	private void trackUse(LocalPlayer p, boolean using) {
		if (using && p.getOffhandItem().is(Items.SHIELD)) {
			useHeldTicks++;
			if (useHeldTicks > 8 && !p.isUsingItem()) { // Schild hat Cooldown (z. B. durch Axt)
				ourShieldDisabledUntil = tick + 100;
				useHeldTicks = 0;
			}
		} else {
			useHeldTicks = 0;
		}
	}

	Vec3 aimPoint(Entity t) {
		if (--aimOffsetTimer <= 0) {
			aimOffsetTimer = 6 + rnd.nextInt(14);
			double s = 0.08 + BotConfig.C.zufall * 0.002;
			aimOffset = new Vec3((rnd.nextDouble() - 0.5) * 2 * s, (rnd.nextDouble() - 0.5) * 0.4, (rnd.nextDouble() - 0.5) * 2 * s);
		}
		AABB b = t.getBoundingBox();
		boolean webbed = (enemy != null && t == enemy.entity) ? enemy.webbed : WorldUtil.inWeb(t);
		// Im Netz sind die Beine geschützt -> auf den Oberkörper zielen
		double y = webbed ? b.minY + 1.45 : b.minY + (b.maxY - b.minY) * 0.62;
		double x = Mth.clamp((b.minX + b.maxX) / 2 + aimOffset.x, b.minX + 0.05, b.maxX - 0.05);
		double z = Mth.clamp((b.minZ + b.maxZ) / 2 + aimOffset.z, b.minZ + 0.05, b.maxZ - 0.05);
		y = Mth.clamp(y + aimOffset.y, b.minY + 0.1, b.maxY - 0.05);
		return new Vec3(x, y, z);
	}

	float aimSpeed() {
		return 30f + (100 - BotConfig.C.zufall) * 0.15f;
	}

	float aimNoise() {
		return 0.3f + BotConfig.C.zufall * 0.02f;
	}

	private float missChance() {
		return 0.01f; // 1 % verpatzte Schläge
	}

	double reach(LocalPlayer p) {
		return Math.min(2.95, p.entityInteractionRange() - 0.05);
	}

	// =====================================================================
	// Hilfsaktionen
	// =====================================================================

	/** Beim Essen o. Ä.: Gegner im Blick behalten, seitlich ausweichen, Abstand halten. */
	void evade(LocalPlayer p, LivingEntity e) {
		if (e == null) return;
		float[] r = Aim.rotationsTo(p.getEyePosition(), e.getEyePosition());
		aim.turn(p, r[0], r[1], 20f, aimNoise());
		double d = WorldUtil.distEyeToBox(p, e.getBoundingBox());
		if (d < 6) {
			if (--strafeTimer <= 0) {
				strafeDir = rnd.nextBoolean() ? 1 : -1;
				strafeTimer = 8 + rnd.nextInt(16);
			}
			ctl.left = strafeDir < 0;
			ctl.right = strafeDir > 0;
			if (--evadeTimer <= 0) {
				evadeDist = 2.5 + rnd.nextDouble() * 2.5;
				evadeTimer = 30 + rnd.nextInt(40);
			}
			ctl.back = d < evadeDist;
			if (moveBlocked(p, false, ctl.back, ctl.left, ctl.right)) {
				ctl.left = false;
				ctl.right = false;
				ctl.back = false;
			}
		}
	}

	/** Bewegung abbrechen, wenn sie in Gefahr führt oder aus der Arena hinaus. */
	private boolean moveBlocked(LocalPlayer p, boolean fw, boolean bw, boolean left, boolean right) {
		return WorldUtil.dangerAhead(p, fw, bw, left, right) || Arena.leaves(p, fw, bw, left, right);
	}

	/** Rausgeschubst: auf direktem Weg zurück in die Arena. */
	private void returnToArena(LocalPlayer p) {
		mode = "Zurück in die Arena";
		Vec3 c = Arena.center(p.getEyeY());
		float[] r = Aim.rotationsTo(p.getEyePosition(), c);
		aim.turn(p, r[0], 0f, 40f, aimNoise());
		ctl.forward = true;
		ctl.sprint = true;
		if (p.onGround() && p.horizontalCollision) ctl.jump = true;
		if (WorldUtil.dangerAhead(p, true, false, false, false)) {
			ctl.forward = false;
			ctl.sprint = false;
		}
	}

	/** Gegner hat die Arena verlassen: nicht von außen schlagen lassen. Weg vom Rand perlen, Wand bauen, heilen. */
	private void enemyOutside(LocalPlayer p, LivingEntity e, double d, boolean los, int pearlSpare) {
		mode = "Gegner außerhalb – Abstand + Wand";
		BotConfig c = BotConfig.C;
		if (d < 6 && c.perlen && pearlSpare > 0 && tick - lastPearlTick > 40) {
			awayLeft = !awayLeft;
			PearlSim.Throw t = PearlSim.away(p, e, awayLeft, 8 + rnd.nextDouble() * 10);
			if (t != null) {
				begin(new Tasks.PearlTask("Weg vom Rand perlen", t));
				queue.add(new Tasks.LazyTask(() -> wallTask(Minecraft.getInstance().player)));
				return;
			}
		}
		if (los && d < 14 && tick - lastWallTick > 30) {
			Tasks.Task w = wallTask(p);
			if (w != null) {
				begin(w);
				return;
			}
		}
		// Gegner im Blick behalten, Abstand halten, bei Bogen blocken
		float[] r = Aim.rotationsTo(p.getEyePosition(), e.getEyePosition());
		aim.turn(p, r[0], r[1], 25f, aimNoise());
		if (--awayTimer <= 0) {
			awayDist = 5 + rnd.nextDouble() * 5;
			awayTimer = 40 + rnd.nextInt(60);
		}
		ctl.back = d < awayDist;
		if (ctl.back && rnd.nextInt(6) == 0) {
			if (rnd.nextBoolean()) ctl.left = true;
			else ctl.right = true;
		}
		if (moveBlocked(p, false, ctl.back, ctl.left, ctl.right)) {
			ctl.left = false;
			ctl.right = false;
			if (moveBlocked(p, false, ctl.back, false, false)) ctl.back = false;
		}
		if (enemy.bow() && c.schild && p.getOffhandItem().is(Items.SHIELD) && tick >= ourShieldDisabledUntil) ctl.use = true;
		armed = false;
	}

	void selectWeapon(LocalPlayer p) {
		int ws = Inv.bestWeaponSlot();
		if (ws >= 0) Inv.select(ws);
	}

	boolean useItemSwing(Minecraft mc, LocalPlayer p, InteractionHand hand) {
		ItemStack stack = p.getItemInHand(hand);
		if (stack.isEmpty()) return false;
		var animation = stack.getInteractAnimation();
		InteractionResult result = mc.gameMode.useItem(p, hand);
		if (result instanceof InteractionResult.Success success) {
			if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) p.swing(hand, animation, false);
			p.itemUsed(hand);
			return true;
		}
		return false;
	}

	boolean useItemOnSwing(Minecraft mc, LocalPlayer p, BlockHitResult hit) {
		InteractionHand hand = InteractionHand.MAIN_HAND;
		ItemStack stack = p.getItemInHand(hand);
		var animation = stack.getInteractAnimation();
		int oldCount = stack.getCount();
		InteractionResult result = mc.gameMode.useItemOn(p, hand, hit);
		if (result instanceof InteractionResult.Success success) {
			if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
				p.swing(hand, animation, false);
				if (!stack.isEmpty() && stack.getCount() != oldCount) p.itemUsed(hand);
			}
			return true;
		}
		return false;
	}

	private void startRetreat(LocalPlayer p, LivingEntity e, boolean usePearl) {
		lastRetreatTick = tick;
		if (usePearl) {
			awayLeft = !awayLeft;
			PearlSim.Throw t = PearlSim.away(p, e, awayLeft, 8 + rnd.nextDouble() * 10);
			if (t != null) queue.add(new Tasks.PearlTask("Wegpearlen", t));
		}
		queue.add(new Tasks.LazyTask(() -> wallTask(Minecraft.getInstance().player)));
		queue.add(new Tasks.LazyTask(() -> {
			LocalPlayer pl = Minecraft.getInstance().player;
			return pl == null ? null : potionTask(pl, enemyFar(4.6), false);
		}));
		queue.add(new Tasks.LazyTask(() -> {
			LocalPlayer pl = Minecraft.getInstance().player;
			if (pl == null) return null;
			int spare = Inv.count(Inv::isAnyFood) - BotConfig.C.essenReserve;
			Predicate<ItemStack> g = spare > 0 ? Inv.bestGapple() : null;
			if (g != null) return new Tasks.EatTask("Gapples essen", g, Math.min(2, spare), true);
			Predicate<ItemStack> f = Inv.bestFood();
			return f != null && spare > 0 && pl.getFoodData().getFoodLevel() < 20 ? new Tasks.EatTask("Essen", f, 1, true) : null;
		}));
	}

	/** Netz-Trick: Netze rundherum, Gapple essen, solange der Gegner sich durchhaut, dann mit Wasser alles wegspülen. */
	private void startWebTrap(LocalPlayer p, LivingEntity e, Predicate<ItemStack> gap) {
		lastWebTrapTick = tick;
		BlockPos feet = p.blockPosition();
		double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ();
		Direction main = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
		List<BlockPos> ring = new ArrayList<>();
		ring.add(feet.relative(main));
		ring.add(feet.relative(main.getClockWise()));
		ring.add(feet.relative(main.getCounterClockWise()));
		ring.add(feet.relative(main.getOpposite()));
		queue.add(new Tasks.PlaceTask("Einnetzen", ring, Inv::isWeb, true, 4).fast());
		queue.add(new Tasks.EatTask("Gapple im Netz", gap, 1, false));
		queue.add(new Tasks.LazyTask(() -> {
			LocalPlayer pl = Minecraft.getInstance().player;
			if (pl == null || !Inv.has(Inv::isWaterBucket)) return null;
			BlockPos f = pl.blockPosition();
			BlockPos under = f.below();
			if (!WorldUtil.isSupport(under) || !WorldUtil.isReplaceable(f)) return null;
			lastWaterTick = tick;
			return new Tasks.BucketTask("Netze wegspülen", Inv::isWaterBucket, new Vec3(f.getX() + 0.5, f.getY(), f.getZ() + 0.5),
				q -> q.equals(under) || q.equals(f), ClipContext.Fluid.NONE, () -> fluids.add(new PlacedFluid(f, false, tick)));
		}));
		queue.add(new Tasks.WaitTask("Netze wegspülen", 8 + rnd.nextInt(5)));
		msg("Netz-Trick: einnetzen und heilen.");
	}

	/** Schnell ein paar Blöcke zwischen uns und den Gegner spammen. */
	Tasks.Task wallTask(LocalPlayer p) {
		if (p == null || !BotConfig.C.wand || enemy == null || enemy.entity == null || !Inv.has(Inv::isWallBlock)) return null;
		LivingEntity e = enemy.entity;
		double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ();
		Direction main = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
		BlockPos col = p.blockPosition().relative(main);
		// 2 breit, 2 hoch: zweite Spalte auf der Seite, zu der der Gegner versetzt steht
		Direction side = main.getClockWise();
		double lateral = dx * side.getStepX() + dz * side.getStepZ();
		if (lateral < 0) side = side.getOpposite();
		BlockPos col2 = col.relative(side);
		List<BlockPos> list = new ArrayList<>();
		list.add(col);
		list.add(col2);
		list.add(col.above());
		list.add(col2.above());
		lastWallTick = tick;
		return new Tasks.PlaceTask("Wand bauen", list, Inv::isWallBlock, false, 4);
	}

	private Tasks.Task lavaTask(LocalPlayer p, LivingEntity e, boolean hasFR) {
		BlockPos t = e.blockPosition();
		if (!WorldUtil.isReplaceable(t)) return null;
		BlockPos below = t.below();
		if (!WorldUtil.isSupport(below)) return null;
		if (!hasFR) { // ohne eigene Feuerresistenz: nur, wenn die Lava nicht zu uns fließen kann
			BlockPos my = p.blockPosition();
			if (my.getY() < t.getY()) return null;
			if (Math.sqrt(sq(my.getX() - t.getX()) + sq(my.getZ() - t.getZ())) < 3.5) return null;
		}
		Vec3 aimPt = new Vec3(below.getX() + 0.5, below.getY() + 1.0, below.getZ() + 0.5);
		if (p.getEyePosition().distanceTo(aimPt) > p.blockInteractionRange() - 0.3) return null;
		return new Tasks.BucketTask("Lava setzen", Inv::isLavaBucket, aimPt, q -> q.equals(below) || q.equals(t),
			ClipContext.Fluid.NONE, () -> fluids.add(new PlacedFluid(t, true, tick)));
	}

	/** Wasser neben uns setzen: es fließt zu uns, löscht Feuer und spült Netze weg. Danach wieder einsammeln. */
	private boolean queueWaterNextTo(LocalPlayer p, LivingEntity e) {
		BlockPos feet = p.blockPosition();
		List<Direction> dirs = new ArrayList<>(List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST));
		dirs.sort(Comparator.comparingDouble(dir -> -Vec3.atCenterOf(feet.relative(dir)).distanceTo(e.position())));
		for (Direction dir : dirs) {
			BlockPos a = feet.relative(dir);
			BlockPos sup = a.below();
			if (!WorldUtil.isReplaceable(a) || !WorldUtil.isSupport(sup)) continue;
			Vec3 aimPt = new Vec3(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
			if (p.getEyePosition().distanceTo(aimPt) > p.blockInteractionRange() - 0.3) continue;
			lastWaterTick = tick;
			queue.add(new Tasks.BucketTask("Wasser setzen", Inv::isWaterBucket, aimPt, q -> q.equals(sup) || q.equals(a),
				ClipContext.Fluid.NONE, () -> fluids.add(new PlacedFluid(a, false, tick))));
			queue.add(new Tasks.WaitTask("Wasser wirkt", 6 + rnd.nextInt(4)));
			return true;
		}
		return false;
	}

	/** Gesetzte Lava/gesetztes Wasser wieder einsammeln. */
	private void scheduleFluidPickup(LocalPlayer p) {
		if (fluids.isEmpty()) return;
		boolean hasFR = effTicks(p, MobEffects.FIRE_RESISTANCE) > 40;
		Iterator<PlacedFluid> it = fluids.iterator();
		while (it.hasNext()) {
			PlacedFluid f = it.next();
			var fs = WorldUtil.level().getFluidState(f.pos());
			if (fs.isEmpty() || !fs.isSource() || tick - f.placedAt() > 400) {
				it.remove();
				continue;
			}
			int age = tick - f.placedAt();
			Vec3 center = Vec3.atCenterOf(f.pos());
			boolean wanted;
			if (f.lava()) {
				// Lava bremst uns auch mit Feuerresistenz -> früh wieder weg damit
				boolean nearUs = p.isInLava() || p.position().distanceTo(center) < (hasFR ? 2.0 : 3.0);
				boolean enemyGone = enemy.entity == null || enemy.entity.position().distanceTo(center) > 2.0;
				wanted = nearUs || enemy.fireRes || age > 30 || (age > 12 && enemyGone);
			} else {
				wanted = age > 8;
			}
			if (!wanted) continue;
			if (p.getEyePosition().distanceTo(center) > p.blockInteractionRange() - 0.4) continue;
			if (!Inv.has(Inv::isEmptyBucket)) {
				it.remove();
				continue;
			}
			BlockPos fp = f.pos();
			queue.add(new Tasks.BucketTask(f.lava() ? "Lava einsammeln" : "Wasser einsammeln", Inv::isEmptyBucket, center,
				q -> q.equals(fp), ClipContext.Fluid.SOURCE_ONLY, null));
			it.remove();
			return;
		}
	}

	boolean shouldMlg(LocalPlayer p) {
		if (p.onGround() || p.isInWater() || p.isInLava() || p.fallDistance < 4.0 || p.getDeltaMovement().y > -0.35) return false;
		if (!Inv.has(Inv::isWaterBucket)) return false;
		BlockPos g = WorldUtil.groundBelow(p, 12);
		if (g == null || WorldUtil.isFireOrLava(g.above())) return false;
		return p.getY() - (g.getY() + 1) < 7;
	}

	Tasks.Task potionTask(LocalPlayer p, boolean splashOk, boolean drinkOk) {
		List<Holder<MobEffect>> wanted = List.of(MobEffects.STRENGTH, MobEffects.SPEED, MobEffects.FIRE_RESISTANCE);
		for (Holder<MobEffect> eff : wanted) {
			if (effTicks(p, eff) > potJitter) continue;
			Predicate<ItemStack> splash = s -> (s.is(Items.SPLASH_POTION) || s.is(Items.LINGERING_POTION)) && Inv.potionHas(s, eff);
			if (splashOk && Inv.has(splash)) {
				potJitter = 40 + rnd.nextInt(80);
				return new Tasks.ThrowTask("Trank werfen", splash, 1, 4, null);
			}
			Predicate<ItemStack> drink = s -> s.is(Items.POTION) && Inv.potionHas(s, eff);
			if (drinkOk && Inv.has(drink)) {
				potJitter = 40 + rnd.nextInt(80);
				return new Tasks.EatTask("Trank trinken", drink, 1, false);
			}
		}
		return null;
	}

	// ---------- Rüstung ----------
	boolean armorBelow(LocalPlayer p, float frac) {
		for (EquipmentSlot t : Inv.ARMOR) {
			ItemStack s = p.getItemBySlot(t);
			if (!s.isEmpty() && s.isDamageableItem() && s.getMaxDamage() > 0 && Inv.remaining(s) < s.getMaxDamage() * frac) return true;
		}
		return false;
	}

	private Tasks.Task armorSafetyTask(LocalPlayer p) {
		if (!Inv.usable()) return null;
		int min = BotConfig.C.ruestungMinHaltbarkeit;
		for (EquipmentSlot t : Inv.ARMOR) {
			ItemStack s = p.getItemBySlot(t);
			if (s.isEmpty() || !s.isDamageableItem() || Inv.remaining(s) > min) continue;
			int armorMenu = Inv.armorMenuSlot(t);
			int spare = -1, spareRem = min * 3;
			for (int i = 0; i < 36; i++) {
				ItemStack o = p.getInventory().getItem(i);
				if (Inv.armorSlotOf(o) != t) continue;
				int rem = o.isDamageableItem() ? Inv.remaining(o) : 100000;
				if (rem > spareRem) {
					spareRem = rem;
					spare = i;
				}
			}
			boolean free = p.getInventory().getFreeSlot() >= 0;
			List<Tasks.Click> clicks = new ArrayList<>();
			if (spare >= 0 && free) {
				clicks.add(new Tasks.Click(armorMenu, 0, ContainerInput.QUICK_MOVE));
				clicks.add(new Tasks.Click(Inv.menuSlot(spare), 0, ContainerInput.QUICK_MOVE));
			} else if (spare >= 0) {
				clicks.add(new Tasks.Click(Inv.menuSlot(spare), 0, ContainerInput.PICKUP));
				clicks.add(new Tasks.Click(armorMenu, 0, ContainerInput.PICKUP));
				clicks.add(new Tasks.Click(Inv.menuSlot(spare), 0, ContainerInput.PICKUP));
			} else if (free) {
				clicks.add(new Tasks.Click(armorMenu, 0, ContainerInput.QUICK_MOVE));
			} else {
				continue;
			}
			return new Tasks.ClickTask(spare >= 0 ? "Rüstung tauschen" : "Rüstung ausziehen", clicks);
		}
		return null;
	}

	// ---------- Hotbar ----------
	private boolean restockOnce(LocalPlayer p) {
		if (!Inv.usable()) return false;
		var in = p.getInventory();
		if (BotConfig.C.schild && in.getItem(40).isEmpty()) {
			int s = Inv.findMain(Inv::isShield);
			if (s < 0) s = Inv.findHotbar(Inv::isShield);
			if (s >= 0) {
				Inv.click(Inv.menuSlot(s), 40, ContainerInput.SWAP);
				return true;
			}
		}
		for (int i = 0; i < 9; i++) {
			Item want = snapshot[i];
			if (want == null || !in.getItem(i).isEmpty()) continue;
			int m = Inv.findMain(s -> s.is(want));
			if (m >= 0) {
				Inv.click(m, i, ContainerInput.SWAP);
				return true;
			}
		}
		return false;
	}

	/** Beim Ausschalten: Hotbar wieder so wie beim Einschalten. */
	private void restoreLayout(LocalPlayer p) {
		if (!Inv.usable()) return;
		var in = p.getInventory();
		for (int i = 0; i < 9; i++) {
			Item want = snapshot[i];
			if (want == null) continue;
			ItemStack cur = in.getItem(i);
			if (!cur.isEmpty() && cur.is(want)) continue;
			int m = Inv.findMain(s -> s.is(want));
			if (m >= 0) Inv.click(m, i, ContainerInput.SWAP);
		}
	}

	// ---------- Gegner ----------
	private LivingEntity resolveEnemy(ClientLevel level, LocalPlayer p) {
		LivingEntity cur = enemy.entity;
		if (cur != null && !cur.isRemoved() && cur.level() == level) return cur;
		if (enemy.entityId >= 0) { // Testziel
			Entity ent = level.getEntity(enemy.entityId);
			if (ent instanceof LivingEntity le && !le.isRemoved()) {
				enemy.entity = le;
				return le;
			}
			enemy.entity = null;
			return null;
		}
		for (Player pl : level.players()) {
			if (pl == p || pl.isRemoved()) continue;
			if (pl.getGameProfile().name().equalsIgnoreCase(enemy.name)) {
				enemy.entity = pl;
				return pl;
			}
		}
		enemy.entity = null;
		return null;
	}

	private void updateSecondary(ClientLevel level, LocalPlayer p, LivingEntity e) {
		secondary = null;
		if (!BotConfig.C.zweitgegner) return;
		double best = 6.0;
		for (Entity ent : level.getEntities(p, p.getBoundingBox().inflate(6), x -> x instanceof LivingEntity && x.isAlive())) {
			if (ent == e) continue;
			LivingEntity le = (LivingEntity) ent;
			double dist = le.distanceTo(p);
			boolean hostile;
			if (le instanceof Player o) hostile = !(o.isSpectator() || o.isCreative() || o.isDeadOrDying() || isFriend(o));
			else hostile = isHostileMob(le) && dist < 4.0;
			if (hostile && dist < best) {
				best = dist;
				secondary = le;
			}
		}
	}

	static boolean isHostileMob(Entity ent) {
		if (!(ent instanceof net.minecraft.world.entity.monster.Enemy) || !(ent instanceof LivingEntity le) || !le.isAlive()) return false;
		return !PEACEFUL_MOBS.contains(BuiltInRegistries.ENTITY_TYPE.getKey(ent.getType()).getPath());
	}

	private int countMobs(ClientLevel level, LocalPlayer p, double r) {
		int n = 0;
		for (Entity ent : level.getEntities(p, p.getBoundingBox().inflate(r), Bot::isHostileMob)) {
			if (ent.distanceTo(p) <= r) n++;
		}
		return n;
	}

	/** Wer greift uns gerade an? Spieler haben Vorrang vor Mobs. strict = nur wer wirklich angreift. */
	private LivingEntity findThreat(ClientLevel level, LocalPlayer p, boolean strict) {
		LivingEntity bestPlayer = null, bestMob = null;
		double bp = strict ? 6 : 8, bm = 7;
		boolean hurtRecently = tick - lastHurtTick < (strict ? 40 : 80);
		for (Entity ent : level.getEntities(p, p.getBoundingBox().inflate(8), x -> x instanceof LivingEntity && x.isAlive())) {
			LivingEntity le = (LivingEntity) ent;
			double dist = le.distanceTo(p);
			if (le instanceof Player pl) {
				if (pl.isSpectator() || pl.isCreative() || isFriend(pl)) continue;
				boolean weapon = Inv.isWeapon(pl.getMainHandItem());
				boolean attacking = strict ? (hurtRecently || (dist < 3.5 && weapon)) : (hurtRecently || weapon);
				if (!attacking) continue;
				if (dist < bp) {
					bp = dist;
					bestPlayer = le;
				}
			} else if (isHostileMob(le) && dist < bm) {
				bm = dist;
				bestMob = le;
			}
		}
		return bestPlayer != null ? bestPlayer : bestMob;
	}

	/** Ziel ist tot/weg: Greift ein Spieler an -> Verteidigungsmodus. Mobs -> aufräumen. Sonst aus. */
	private void nextTargetOrStop(ClientLevel level, LocalPlayer p, String reason, boolean killed) {
		LivingEntity threat = findThreat(level, p, false);
		if (threat == null) {
			stop(reason);
			return;
		}
		int before = afterMode;
		retarget(threat, true);
		if (threat instanceof Player) {
			afterMode = AFTER_DEFEND;
			msg((killed ? "Ziel erledigt. " : "") + enemy.name + " greift an – Verteidigungsmodus: ich schlage nur zurück. G = übernehmen.");
		} else if (afterMode != AFTER_DEFEND) {
			afterMode = AFTER_MOBS;
			if (before != AFTER_MOBS) msg((killed ? "Ziel erledigt. " : "") + "Mobs in der Nähe – räume auf.");
		}
	}

	private void retarget(LivingEntity threat, boolean clearTasks) {
		if (clearTasks) {
			task = null;
			queue.clear();
		}
		armed = false;
		enemy = new Enemy(threat.getName().getString());
		enemy.entityId = threat.getId();
		enemy.entity = threat;
		enemy.seen = true;
		lastTargetPos = null;
		targetVel = Vec3.ZERO;
	}

	private boolean isFriend(Player o) {
		String n = o.getGameProfile().name();
		for (String f : BotConfig.C.freunde) if (f.equalsIgnoreCase(n)) return true;
		return false;
	}

	boolean enemyFar(double dist) {
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null || enemy == null || enemy.entity == null) return true;
		return WorldUtil.distEyeToBox(p, enemy.entity.getBoundingBox()) > dist;
	}

	// ---------- Kleinkram ----------
	/** Reaktionszeit: Bedingung muss ein paar Ticks lang gelten (abhängig von "Zufall"). */
	private boolean react(String key, boolean cond) {
		if (!cond) {
			holdCount.put(key, 0);
			return false;
		}
		int need = holdNeed.computeIfAbsent(key, k -> newNeed());
		int n = holdCount.merge(key, 1, Integer::sum);
		if (n >= need) {
			holdCount.put(key, 0);
			holdNeed.put(key, newNeed());
			return true;
		}
		return false;
	}

	private int newNeed() {
		int max = 1 + BotConfig.C.zufall / 12;
		return 1 + rnd.nextInt(max);
	}

	static int effTicks(LocalPlayer p, Holder<MobEffect> eff) {
		MobEffectInstance i = p.getEffect(eff);
		if (i == null) return 0;
		int d = i.getDuration();
		return d < 0 ? Integer.MAX_VALUE : d;
	}

	private static double sq(double v) {
		return v * v;
	}
}
