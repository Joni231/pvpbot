package de.pvpbot.meteor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;

import java.util.function.Predicate;

/**
 * Inventar-Hilfen. Inventar-Index: 0-8 Hotbar, 9-35 Inventar, 36-39 Rüstung, 40 Zweithand.
 */
final class Inv {
	static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	private Inv() {
	}

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	private static Inventory inv() {
		return mc().player.getInventory();
	}

	// ---------- Item-Arten ----------
	static boolean isSword(ItemStack s) { return !s.isEmpty() && s.is(ItemTags.SWORDS); }
	static boolean isAxe(ItemStack s) { return !s.isEmpty() && s.is(ItemTags.AXES); }
	static boolean isWeapon(ItemStack s) { return isSword(s) || isAxe(s); }
	static boolean isGapple(ItemStack s) { return s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE); }
	static boolean isPearl(ItemStack s) { return s.is(Items.ENDER_PEARL); }
	static boolean isWeb(ItemStack s) { return s.is(Items.COBWEB); }
	static boolean isWaterBucket(ItemStack s) { return s.is(Items.WATER_BUCKET); }
	static boolean isLavaBucket(ItemStack s) { return s.is(Items.LAVA_BUCKET); }
	static boolean isEmptyBucket(ItemStack s) { return s.is(Items.BUCKET); }
	static boolean isXp(ItemStack s) { return s.is(Items.EXPERIENCE_BOTTLE); }
	static boolean isShield(ItemStack s) { return s.is(Items.SHIELD); }

	static boolean isGoodFood(ItemStack s) {
		if (s.isEmpty() || !s.has(DataComponents.FOOD) || isGapple(s)) return false;
		return !(s.is(Items.ROTTEN_FLESH) || s.is(Items.SPIDER_EYE) || s.is(Items.POISONOUS_POTATO)
			|| s.is(Items.PUFFERFISH) || s.is(Items.CHORUS_FRUIT) || s.is(Items.SUSPICIOUS_STEW));
	}

	static boolean isAnyFood(ItemStack s) {
		return isGapple(s) || isGoodFood(s);
	}

	static boolean isWallBlock(ItemStack s) {
		if (!(s.getItem() instanceof BlockItem bi)) return false;
		Block block = bi.getBlock();
		if (block instanceof FallingBlock || block == Blocks.TNT || block == Blocks.COBWEB) return false;
		return block.defaultBlockState().isSolidRender();
	}

	static boolean potionHas(ItemStack s, Holder<MobEffect> effect) {
		if (!(s.is(Items.POTION) || s.is(Items.SPLASH_POTION) || s.is(Items.LINGERING_POTION))) return false;
		var contents = s.get(DataComponents.POTION_CONTENTS);
		if (contents == null) return false;
		for (MobEffectInstance inst : contents.getAllEffects()) {
			if (inst.getEffect().value() == effect.value()) return true;
		}
		return false;
	}

	/** Material-Stufe aus dem Item-Namen (netherite > diamond > iron > copper > stone > golden > wooden). */
	static int tier(ItemStack s) {
		if (s.isEmpty()) return -1;
		String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
		if (path.startsWith("netherite")) return 6;
		if (path.startsWith("diamond")) return 5;
		if (path.startsWith("iron")) return 4;
		if (path.startsWith("copper")) return 3;
		if (path.startsWith("stone")) return 2;
		if (path.startsWith("golden")) return 1;
		return 0;
	}

	// ---------- Suchen und Zählen ----------
	static int findHotbar(Predicate<ItemStack> pred) {
		Inventory in = inv();
		for (int i = 0; i < 9; i++) if (pred.test(in.getItem(i))) return i;
		return -1;
	}

	static int findMain(Predicate<ItemStack> pred) {
		Inventory in = inv();
		for (int i = 9; i < 36; i++) if (pred.test(in.getItem(i))) return i;
		return -1;
	}

	static int count(Predicate<ItemStack> pred) {
		Inventory in = inv();
		int n = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack s = in.getItem(i);
			if (pred.test(s)) n += s.getCount();
		}
		ItemStack off = in.getItem(40);
		if (pred.test(off)) n += off.getCount();
		return n;
	}

	static boolean has(Predicate<ItemStack> pred) {
		return count(pred) > 0;
	}

	static int bestHotbar(Predicate<ItemStack> pred) {
		Inventory in = inv();
		int best = -1, bestTier = -2;
		for (int i = 0; i < 9; i++) {
			ItemStack s = in.getItem(i);
			if (!pred.test(s)) continue;
			int t = tier(s);
			if (t > bestTier) {
				bestTier = t;
				best = i;
			}
		}
		return best;
	}

	static int bestWeaponSlot() {
		int s = bestHotbar(Inv::isSword);
		return s >= 0 ? s : bestHotbar(Inv::isAxe);
	}

	// ---------- Klicks ----------
	/** Inventar-Index -> Slot-Nummer im Spieler-Inventar-Menü. */
	static int menuSlot(int i) {
		if (i < 9) return 36 + i;
		if (i >= 36 && i < 40) return 44 - i;
		if (i == 40) return 45;
		return i;
	}

	static int armorMenuSlot(EquipmentSlot t) {
		return 8 - t.getIndex();
	}

	static boolean usable() {
		LocalPlayer p = mc().player;
		return p != null && mc().gameMode != null && p.containerMenu == p.inventoryMenu
			&& p.containerMenu.getCarried().isEmpty();
	}

	static void click(int menuSlot, int button, ContainerInput type) {
		Minecraft m = mc();
		m.gameMode.handleContainerInput(m.player.inventoryMenu.containerId, menuSlot, button, type, m.player);
	}

	static void select(int slot) {
		if (slot >= 0 && slot < 9 && inv().getSelectedSlot() != slot) inv().setSelectedSlot(slot);
	}

	/**
	 * Sorgt dafür, dass ein passendes Item in der Hotbar liegt, und gibt den Hotbar-Platz zurück (-1 = nicht vorhanden).
	 */
	static int ensureHotbar(Predicate<ItemStack> pred) {
		int h = findHotbar(pred);
		if (h >= 0) return h;
		int m = findMain(pred);
		if (m < 0 || !usable()) return -1;
		Inventory in = inv();
		int target = -1;
		for (int i = 0; i < 9; i++) {
			if (in.getItem(i).isEmpty()) {
				target = i;
				break;
			}
		}
		if (target < 0) {
			target = Mth.clamp(BotConfig.C.tauschSlot - 1, 0, 8);
			if (target == bestWeaponSlot()) target = (target + 8) % 9;
		}
		click(m, target, ContainerInput.SWAP);
		return target;
	}

	// ---------- Rüstung ----------
	static int remaining(ItemStack s) {
		return s.getMaxDamage() - s.getDamageValue();
	}

	static EquipmentSlot armorSlotOf(ItemStack s) {
		if (s.isEmpty()) return null;
		var eq = s.get(DataComponents.EQUIPPABLE);
		return eq == null ? null : eq.slot();
	}

	static int armorScore(LivingEntity e) {
		int sum = 0;
		for (EquipmentSlot t : ARMOR) {
			ItemStack s = e.getItemBySlot(t);
			if (!s.isEmpty()) sum += 1 + tier(s);
		}
		return sum;
	}

	// ---------- Essen ----------
	/** Normales Essen mit der höchsten Sättigung. */
	static Predicate<ItemStack> bestFood() {
		Inventory in = inv();
		Item best = null;
		float bestSat = -1f;
		for (int i = 0; i < 36; i++) {
			ItemStack s = in.getItem(i);
			if (!isGoodFood(s)) continue;
			var food = s.get(DataComponents.FOOD);
			if (food != null && food.saturation() > bestSat) {
				bestSat = food.saturation();
				best = s.getItem();
			}
		}
		if (best == null) return null;
		final Item chosen = best;
		return s -> s.is(chosen);
	}

	/** Normale goldene Äpfel zuerst, verzauberte nur, wenn keine normalen mehr da sind. */
	static Predicate<ItemStack> bestGapple() {
		if (has(s -> s.is(Items.GOLDEN_APPLE))) return s -> s.is(Items.GOLDEN_APPLE);
		if (has(s -> s.is(Items.ENCHANTED_GOLDEN_APPLE))) return s -> s.is(Items.ENCHANTED_GOLDEN_APPLE);
		return null;
	}
}
