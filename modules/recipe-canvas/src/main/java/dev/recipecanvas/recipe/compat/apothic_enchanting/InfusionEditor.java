package dev.recipecanvas.recipe.compat.apothic_enchanting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "apothic_infusion", modID = "apothic_enchanting")
public final class InfusionEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation INFUSION = ResourceLocation.parse("apothic_enchanting:infusion");
    private static final ResourceLocation KEEP_COMPONENTS = ResourceLocation.parse("apothic_enchanting:keep_nbt_infusion");
    private static final ResourceLocation CHARM = ResourceLocation.parse("apotheosis:potion_charm_infusion");
    private static final List<String> STATS = List.of("eterna", "quanta", "arcana");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(INFUSION, "附魔灌注", INFUSION.getNamespace(), INFUSION,
                ResourceLocation.withDefaultNamespace("enchanting_table")));
        registerEditorType(RecipeEditorType.of(INFUSION, INFUSION, "附魔灌注", Data.class, Canvas.class));
        registerEditorType(RecipeEditorType.of(KEEP_COMPONENTS, INFUSION, "保留组件的灌注", Data.class, Canvas.class));
        if (net.neoforged.fml.ModList.get().isLoaded("apotheosis")) {
            registerEditorType(RecipeEditorType.of(CHARM, INFUSION, "药符灌注", Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return INFUSION.equals(type) || KEEP_COMPONENTS.equals(type) || CHARM.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var type = ResourceLocation.parse(json.get("type").getAsString());
        if (!CHARM.equals(type)) RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("input")).getOrThrow());
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static RegistryOps<JsonElement> ops() {
        return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (!CHARM.equals(type)) {
                json.add("input", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), Ingredient.of(Items.BOOK)).getOrThrow());
                json.add("result", ItemStack.CODEC.encodeStart(ops(), new ItemStack(Items.ENCHANTED_BOOK)).getOrThrow());
            }
            json.add("requirements", new JsonObject());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("apothic_infusion_canvas", 132, 50);
            if (entry.isType(CHARM)) {
                var charm = BuiltInRegistries.ITEM.get(ResourceLocation.parse("apotheosis:potion_charm"));
                panel.addChildren(StationLayout.at(createItemIcon(new ItemStack(charm), JEI_SLOT_SIZE), 21, 16, 18, 18),
                        StationLayout.arrow(55, 16), StationLayout.at(createItemIcon(new ItemStack(charm), JEI_SLOT_SIZE), 92, 16, 18, 18));
            } else {
                panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "infusion_material", 21, 16),
                        StationLayout.arrow(55, 16),
                        StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "infusion_result", 92, 16));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            if (entry.isType(CHARM)) return;
            var json = getData().document();
            try {
                loadIngredientSlot(0, RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops(), json.get("input")).getOrThrow()));
            } catch (RecipeImportException exception) {
                throw new IllegalArgumentException(exception);
            }
            setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("result")).getOrThrow());
        }

        @Override public void save() {
            if (entry.isType(CHARM)) return;
            var json = getData().document();
            json.add("input", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), getVisualIngredient(0).compile()).getOrThrow());
            json.add("result", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            var minimum = json.getAsJsonObject("requirements");
            var maximum = json.getAsJsonObject("max_requirements");
            content.addChild(sectionTitle("灌注最低需求"));
            addStats(content, minimum);
            content.addChild(switchField("限制灌注上限", maximum != null, enabled -> {
                if (enabled) json.add("max_requirements", minimum.deepCopy());
                else json.remove("max_requirements");
                reloadProperties();
            }));
            if (maximum != null) addStats(content, maximum);
            if (entry.isType(KEEP_COMPONENTS)) content.addChild(sectionTitle("保留原料物品组件"));
            if (entry.isType(CHARM)) content.addChild(sectionTitle("灌注后保留原药符效果"));
        }

        private void addStats(UIElement content, JsonObject stats) {
            var labels = List.of("永恒值", "量子值", "奥秘值");
            for (int index = 0; index < STATS.size(); index++) {
                var key = STATS.get(index);
                float value = stats.has(key) ? stats.get(key).getAsFloat() : 0;
                content.addChild(floatField(labels.get(index), value, 0, Float.MAX_VALUE, next -> stats.addProperty(key, next)));
            }
        }
    }
}
