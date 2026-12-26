package dev.recipecanvas.recipe.compat.mob_grinding_utils;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

@LDLRegister(registry = RecipeAdapter.ID, name = "mob_grinding_processes", modID = "mob_grinding_utils")
public final class MobProcessingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation BEHEADING = id("beheading");
    private static final ResourceLocation SOLIDIFY = id("solidify");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("mob_grinding_utils", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(BEHEADING, "生物头颅掉落", ResourceLocation.withDefaultNamespace("zombie_head"));
        register(SOLIDIFY, "经验固化", id("xpsolidifier"));
    }

    private void register(ResourceLocation type, String title, ResourceLocation icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, icon));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return BEHEADING.equals(type) || SOLIDIFY.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var type = ResourceLocation.parse(json.get("type").getAsString());
        var data = new Data();
        if (BEHEADING.equals(type)) data.entity = ResourceLocation.parse(json.get("entity").getAsString());
        else {
            data.mould = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("ingredient")).getOrThrow());
            data.amount = json.get("fluidAmount").getAsInt();
        }
        data.result = ItemStack.CODEC.parse(ops, json.get("result")).getOrThrow();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private ResourceLocation entity = ResourceLocation.withDefaultNamespace("zombie");
        @Persisted private RecipeIngredient mould = RecipeIngredient.item(BuiltInRegistries.ITEM.get(id("solid_xp_mould_baby")));
        @Persisted private ItemStack result = new ItemStack(Items.ZOMBIE_HEAD);
        @Persisted private int amount = 1000;

        @Override public void applyDefaultData(ResourceLocation type) {
            if (SOLIDIFY.equals(type)) result = new ItemStack(BuiltInRegistries.ITEM.get(id("solid_xp_baby")));
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (BEHEADING.equals(type)) json.addProperty("entity", entity.toString());
            else {
                json.add("ingredient", Ingredient.CODEC_NONEMPTY.encodeStart(ops, mould.compile()).getOrThrow());
                json.addProperty("fluidAmount", amount);
            }
            json.add("result", ItemStack.CODEC.encodeStart(ops, result).getOrThrow());
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("mob_grinding_" + entry.getType().getPath() + "_canvas", 136, 50);
            if (entry.isType(BEHEADING)) {
                var entity = BuiltInRegistries.ENTITY_TYPE.get(getData().entity);
                var egg = entity == null ? null : SpawnEggItem.byId(entity);
                var icon = createItemIcon(egg == null ? new ItemStack(Items.ZOMBIE_HEAD) : new ItemStack(egg), JEI_SLOT_SIZE);
                panel.addChild(StationLayout.at(icon, 23, 16, 18, 18));
            } else {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "mob_grinding_mould", 23, 16));
            }
            panel.addChildren(StationLayout.arrow(54, 16),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "mob_grinding_result", 94, 16));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            if (entry.isType(SOLIDIFY)) loadIngredientSlot(0, getData().mould);
            setVisualOutput(0, getData().result);
        }

        @Override public void save() {
            if (entry.isType(SOLIDIFY)) getData().mould = getVisualIngredient(0);
            getData().result = getVisualOutput(0).getItem();
        }

        @Override public void buildRecipeProperties(UIElement content) {
            if (entry.isType(BEHEADING)) content.addChild(RecipeSearchComponents.entityType("掉落头颅的生物", () -> getData().entity,
                    value -> getData().entity = value, this::reloadCanvas, EntityType.ZOMBIE));
            else content.addChild(intField("经验流体（mB）", getData().amount, 1, Integer.MAX_VALUE, value -> getData().amount = value));
        }
    }
}
