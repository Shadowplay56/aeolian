package dev.aeolian.earlygame;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import java.util.List;
import java.util.Map;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ModifyRecipeJsonsEvent;

/**
 * A vanilla recipe that would skip a step. It only works while the early game is switched off. The settings are not loaded yet
 * when recipes are, so it can't be left out then; for the same reason the recipe book never shows it.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
record VanillaOnlyRecipe(CraftingRecipe recipe) implements CraftingRecipe {
    /** Stone and copper pickaxe skip the mould, the furnace skips wrought iron and the brick furnace. */
    static final List<Identifier> REPLACED = List.of(
            Identifier.withDefaultNamespace("stone_pickaxe"), Identifier.withDefaultNamespace("copper_pickaxe"), Identifier.withDefaultNamespace("furnace"));

    private static final MapCodec<VanillaOnlyRecipe> CODEC = Recipe.CODEC.fieldOf("recipe").flatXmap(
            recipe -> recipe instanceof CraftingRecipe crafting ? DataResult.success(new VanillaOnlyRecipe(crafting)) : DataResult.error(() -> "Not a crafting recipe"),
            gated -> DataResult.success(gated.recipe));
    static final RecipeSerializer<VanillaOnlyRecipe> SERIALIZER = new RecipeSerializer<>(CODEC,
            Recipe.STREAM_CODEC.map(recipe -> new VanillaOnlyRecipe((CraftingRecipe) recipe), VanillaOnlyRecipe::recipe));

    @SubscribeEvent
    static void onLoad(ModifyRecipeJsonsEvent event) {
        Map<Identifier, JsonElement> recipes = event.getRecipeJsons();
        for (Identifier id : REPLACED) {
            JsonElement original = recipes.get(id);
            if (original == null) continue;
            JsonObject gated = new JsonObject();
            gated.addProperty("type", Aeolian.id("vanilla_only").toString());
            gated.add("recipe", original);
            recipes.put(id, gated);
        }
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !EarlyGame.enabled() && recipe.matches(input, level);
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        return recipe.assemble(input);
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        return recipe.getRemainingItems(input);
    }

    @Override
    public RecipeSerializer<VanillaOnlyRecipe> getSerializer() {
        return SERIALIZER;
    }

    @Override
    public CraftingBookCategory category() {
        return recipe.category();
    }

    /** Special recipes are the ones that don't belong in the recipe book. */
    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public boolean showNotification() {
        return false;
    }

    @Override
    public String group() {
        return "";
    }

    @Override
    public PlacementInfo placementInfo() {
        return PlacementInfo.NOT_PLACEABLE;
    }
}
