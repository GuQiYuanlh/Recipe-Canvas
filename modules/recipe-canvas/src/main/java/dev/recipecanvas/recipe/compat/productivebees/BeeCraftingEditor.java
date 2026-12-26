package dev.recipecanvas.recipe.compat.productivebees;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.vanilla.VanillaRecipeEditorTypes;
import dev.recipecanvas.recipe.gui.canvas.vanilla.SpecialCraftingCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Map;

@LDLRegister(registry = RecipeAdapter.ID, name = "productivebees_component_crafting", modID = "productivebees")
public final class BeeCraftingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation GENE = id("gene_gene");
    private static final ResourceLocation TREAT = id("gene_treat");
    private static final ResourceLocation CAGE = id("bee_cage_bomb");
    private static final ResourceLocation BLOCK = id("configurable_comb_block");
    private static final ResourceLocation COMB = id("configurable_honeycomb");
    private static final Map<ResourceLocation, String> TITLES = Map.of(GENE, "基因合并", TREAT, "蜂粮基因灌注", CAGE, "蜂笼装填",
            BLOCK, "蜂巢块合成", COMB, "蜂巢块拆解");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("productivebees", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        TITLES.forEach((type, title) -> registerEditorType(RecipeEditorType.of(type, VanillaRecipeEditorTypes.CRAFTING_TABLE, title, Data.class, Canvas.class)));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null || !(holder.value() instanceof CraftingRecipe)) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && TITLES.containsKey(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (GENE.equals(type)) json.addProperty("id", "");
            else if (BLOCK.equals(type) || COMB.equals(type)) json.addProperty("count", 4);
            else {
                var item = new JsonObject();
                item.addProperty("id", (TREAT.equals(type) ? id("honey_treat") : id("bee_bomb")).toString());
                json.add(TREAT.equals(type) ? "item" : "bee_bomb", item);
            }
            document(json);
        }
    }

    public static final class Canvas extends SpecialCraftingCanvas {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void buildRecipeProperties(UIElement content) {
            var document = getData().document();
            if (entry.isType(BLOCK) || entry.isType(COMB)) {
                content.addChild(intField(entry.isType(BLOCK) ? "所需同种蜂巢数量" : "拆出的同种蜂巢数量",
                        document.has("count") ? document.get("count").getAsInt() : 4, 1, entry.isType(BLOCK) ? 9 : 99,
                        value -> { document.addProperty("count", value); load(); }));
            } else if (entry.isType(TREAT) || entry.isType(CAGE)) {
                var field = entry.isType(TREAT) ? "item" : "bee_bomb";
                var fallback = entry.isType(TREAT) ? id("honey_treat") : id("bee_bomb");
                content.addChild(PropertiesView.createItemStackConfigurator(entry.isType(TREAT) ? "基因蜂粮载体" : "装填容器",
                        () -> document.has(field) ? ItemStack.CODEC.parse(ops(), document.get(field)).getOrThrow()
                                : BuiltInRegistries.ITEM.get(fallback).getDefaultInstance(), stack -> {
                            if (!stack.isEmpty()) { document.add(field, ItemStack.CODEC.encodeStart(ops(), stack).getOrThrow()); load(); }
                        }));
            }
            content.addChild(sectionTitle("样本中的蜂种或基因由原生合成读取"));
        }
    }
}
