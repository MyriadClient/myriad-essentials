package dev.myriadclient.essentials.modules.automation;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.Map.entry;

/** Older protocol translations can leave a tag ingredient empty in the recipe book. */
final class PlankRecipes {
	private static final Map<Item, TagKey<Item>> LOGS = Map.ofEntries(
		entry(Items.OAK_PLANKS, ItemTags.OAK_LOGS),
		entry(Items.DARK_OAK_PLANKS, ItemTags.DARK_OAK_LOGS),
		entry(Items.PALE_OAK_PLANKS, ItemTags.PALE_OAK_LOGS),
		entry(Items.BIRCH_PLANKS, ItemTags.BIRCH_LOGS),
		entry(Items.ACACIA_PLANKS, ItemTags.ACACIA_LOGS),
		entry(Items.SPRUCE_PLANKS, ItemTags.SPRUCE_LOGS),
		entry(Items.JUNGLE_PLANKS, ItemTags.JUNGLE_LOGS),
		entry(Items.MANGROVE_PLANKS, ItemTags.MANGROVE_LOGS),
		entry(Items.CHERRY_PLANKS, ItemTags.CHERRY_LOGS),
		entry(Items.POPLAR_PLANKS, ItemTags.POPLAR_LOGS),
		entry(Items.CRIMSON_PLANKS, ItemTags.CRIMSON_STEMS),
		entry(Items.WARPED_PLANKS, ItemTags.WARPED_STEMS)
	);

	private PlankRecipes() {}

	/** Only for a one-slot shapeless recipe with missing requirements. Keep the server's unlocked recipe ID. */
	static @Nullable RecipeDisplayEntry restore(RecipeDisplayEntry recipe, @Nullable ItemStack result) {
		if (result == null || result.getCount() != 4) return null;
		var tag = LOGS.get(result.getItem());
		if (tag == null) return null;
		var logs = BuiltInRegistries.ITEM.get(tag).orElse(null);
		if (logs == null || logs.size() == 0) return null;
		return new RecipeDisplayEntry(recipe.id(), recipe.display(), recipe.group(), recipe.category(), Optional.of(List.of(Ingredient.of(logs))));
	}
}
