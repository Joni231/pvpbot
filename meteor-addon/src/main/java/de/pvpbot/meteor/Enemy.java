package de.pvpbot.meteor;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Alles, was der Bot über den Gegner beobachtet.
 */
final class Enemy {
	final String name;
	LivingEntity entity;
	int entityId = -1; // >= 0: Testziel (Mob/Schaufensterpuppe) statt Spieler
	boolean seen, healthKnown, fireRes, webbed, lavaHurt, eatingGapple;
	float estHealth = 20f, lastHealth = -1f;
	int blockingTicks, eatingTicks, bowTicks, lavaTicks, prevHurtTime;
	int lastOurHitTick = -1000, shieldDisabledUntil;

	Enemy(String name) {
		this.name = name;
	}

	void update(LivingEntity e, int tick) {
		entity = e;

		// Manche Server verstecken das Leben anderer Spieler -> dann wird geschätzt.
		float h = e.getHealth();
		if (lastHealth >= 0f && h != lastHealth) healthKnown = true;
		if (h > 0f && h < e.getMaxHealth() - 0.01f) healthKnown = true;
		lastHealth = h;

		blockingTicks = e.isBlocking() ? blockingTicks + 1 : 0;

		ItemStack main = e.getMainHandItem(), off = e.getOffhandItem();
		boolean using = e.isUsingItem();
		boolean food = Inv.isAnyFood(main) || Inv.isAnyFood(off) || main.is(Items.POTION) || off.is(Items.POTION);
		if (using && food) {
			eatingTicks++;
			if (Inv.isGapple(main) || Inv.isGapple(off)) eatingGapple = true;
		} else {
			if (eatingTicks >= 25) estHealth = Math.min(estHealth + (eatingGapple ? 7f : 2f), 24f);
			eatingTicks = 0;
			eatingGapple = false;
		}

		boolean bow = using && (main.is(Items.BOW) || main.is(Items.CROSSBOW) || off.is(Items.BOW) || off.is(Items.CROSSBOW));
		bowTicks = bow ? bowTicks + 1 : 0;

		webbed = WorldUtil.inWeb(e);

		// Feuerresistenz: Effekt bekannt, oder er steht in Lava und nimmt keinen Schaden.
		if (e.hasEffect(MobEffects.FIRE_RESISTANCE)) fireRes = true;
		if (e.isInLava()) {
			lavaTicks++;
			if (e.hurtTime > 0) lavaHurt = true;
			if (lavaTicks >= 25 && !lavaHurt) fireRes = true;
		} else {
			lavaTicks = 0;
			lavaHurt = false;
		}

		if (e.hurtTime > 0 && prevHurtTime == 0) estHealth -= (tick - lastOurHitTick <= 3) ? 3f : 1.5f;
		prevHurtTime = e.hurtTime;
		estHealth = Math.max(1f, Math.min(estHealth + 0.0125f, 24f));
	}

	float hp() {
		return healthKnown && entity != null ? entity.getHealth() + entity.getAbsorptionAmount() : estHealth;
	}

	boolean eating() {
		return eatingTicks > 2;
	}

	boolean bow() {
		return bowTicks > 3;
	}

	boolean blocking() {
		return blockingTicks >= 2;
	}
}
