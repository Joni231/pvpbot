package de.pvpbot.meteor;

import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.world.item.Items;

/** Meteor-Addon: der Bot als Modul "pvp-bot" in der Kategorie "PvP-Bot". */
public class Addon extends MeteorAddon {
	public static final Category CATEGORY = new Category("PvP-Bot", Items.DIAMOND_SWORD::getDefaultInstance);
	public static PvpBotModule MODULE;

	@Override
	public void onInitialize() {
		PvpBotClient.init();
		MODULE = new PvpBotModule();
		Modules.get().add(MODULE);
	}

	@Override
	public void onRegisterCategories() {
		Modules.registerCategory(CATEGORY);
	}

	@Override
	public String getPackage() {
		return "de.pvpbot.meteor";
	}

	@Override
	public GithubRepo getRepo() {
		return new GithubRepo("Joni231", "pvpbot");
	}
}
