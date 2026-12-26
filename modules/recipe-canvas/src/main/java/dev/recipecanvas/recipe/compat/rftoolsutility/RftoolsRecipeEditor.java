package dev.recipecanvas.recipe.compat.rftoolsutility;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.data.vanilla.ShapedCraftingRecipeData;
import dev.recipecanvas.recipe.data.vanilla.VanillaRecipeEditorTypes;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.vanilla.ShapedCraftingCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "rftoolsutility_recipes", modID = "rftoolsutility")
public final class RftoolsRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation SPAWNER = ResourceLocation.parse("rftoolsutility:spawner");
    private static final ResourceLocation SYRINGE = ResourceLocation.parse("rftoolsutility:syringe");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        var spawnerTitle = SPAWNER.toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(SPAWNER, spawnerTitle, SPAWNER.getNamespace(), SPAWNER, SPAWNER));
        registerEditorType(RecipeEditorType.of(SPAWNER, SPAWNER, spawnerTitle, SpawnData.class, SpawnerCanvas.class));
        registerEditorType(RecipeEditorType.of(SYRINGE, VanillaRecipeEditorTypes.CRAFTING_TABLE, "注射器样本合成", SyringeData.class, SyringeCanvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return SPAWNER.equals(type) || SYRINGE.equals(type) && holder.value() instanceof ShapedRecipe;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        var entry = RecipeImporter.baseEntry(holder.id(), type);
        if (SPAWNER.equals(type)) return RecipeImporter.success(entry.setData(new SpawnData().document(json)));
        var vanilla = json.getAsJsonObject("pattern").deepCopy();
        vanilla.addProperty("type", "minecraft:crafting_shaped");
        vanilla.add("group", json.get("group"));
        vanilla.add("result", json.get("result"));
        var base = Recipe.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, provider), vanilla).getOrThrow();
        ShapedCraftingRecipeData shape = RecipeImporter.VANILLA_HANDLER.tryImport(new RecipeHolder<>(holder.id(), base), provider).entry().getData();
        var data = new SyringeData();
        data.setGroup(shape.getGroup()).setCategory(shape.getCategory()).setKey(shape.getKey()).setPattern(shape.getPattern())
                .setResult(shape.getResult()).setShowNotification(shape.getShowNotification());
        data.entity = ResourceLocation.parse(json.get("mob").getAsString());
        data.slot = json.get("syringe").getAsInt();
        return RecipeImporter.success(entry.setData(data));
    }

    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    private static UIElement entityPicker(ResourceLocation value, Consumer<ResourceLocation> update) {
        return RecipeCanvas.selector("样本生物", BuiltInRegistries.ENTITY_TYPE.keySet().stream().sorted().toList(), value,
                key -> Component.translatable(key.toLanguageKey("entity")), update);
    }

    private static ItemStack egg(ResourceLocation entity) {
        var item = BuiltInRegistries.ENTITY_TYPE.getOptional(entity).map(SpawnEggItem::byId).orElse(null);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static final class SyringeData extends ShapedCraftingRecipeData {
        @Persisted private ResourceLocation entity = ResourceLocation.withDefaultNamespace("pig");
        @Persisted private int slot;

        @Override public Recipe<?> compile(ResourceLocation type) {
            var source = Recipe.CODEC.encodeStart(ops(), super.compile(type)).getOrThrow().getAsJsonObject();
            var pattern = new JsonObject();
            pattern.add("key", source.get("key"));
            pattern.add("pattern", source.get("pattern"));
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("pattern", pattern);
            json.add("result", source.get("result"));
            json.addProperty("group", getGroup());
            json.addProperty("mob", entity.toString());
            json.addProperty("syringe", slot);
            return Recipe.CODEC.parse(ops(), json).getOrThrow();
        }
    }

    public static final class SyringeCanvas extends ShapedCraftingCanvas {
        public SyringeCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = (SyringeData) getData();
            content.addChildren(entityPicker(data.entity, value -> data.entity = value),
                    selector("注射器所在格", List.of(0, 1, 2, 3, 4, 5, 6, 7, 8), data.slot,
                            index -> Component.literal("格 " + (index + 1)), index -> data.slot = index));
        }

        @Override public void buildRemainderProperties(UIElement content) {}
    }

    public static final class SpawnData extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            document(JsonParser.parseString("""
                    {"type":"rftoolsutility:spawner","id":"recipe_canvas:spawner","entity":"minecraft:pig","power":800,
                     "item1":{"object":{"item":"minecraft:carrot"},"amount":1},
                     "item2":{"object":{"item":"minecraft:dirt"},"amount":1},"item3":{"object":[],"amount":20}}
                    """).getAsJsonObject());
        }
    }

    public static final class SpawnerCanvas extends RecipeCanvas<SpawnData> {
        public SpawnerCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("rftoolsutility_spawner_canvas", 154, 47);
            for (int index = 0; index < 3; index++) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "rftools_spawner_matter_" + index,
                        10 + index * 20, 13));
            }
            var output = createExtraItemSlot(JEI_SLOT_SIZE, Component.literal("刷出目标"));
            panel.addChildren(StationLayout.arrow(79, 13), StationLayout.standardSlot(output, "rftools_spawner_mob", 115, 13));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            for (int index = 0; index < 3; index++) {
                var ingredient = Ingredient.CODEC.parse(ops(), material(index).get("object")).getOrThrow();
                if (ingredient.isEmpty()) continue;
                try { loadIngredientSlot(index, RecipeImporter.importIngredient(ingredient)); }
                catch (RecipeImportException ignored) { loadIngredientSlot(index, RecipeIngredient.fromPredicate(ingredient)); }
            }
            extraItemSlots[0].setItem(egg(entity()), false);
        }

        @Override public void save() {
            for (int index = 0; index < 3; index++) {
                var ingredient = getVisualIngredient(index);
                material(index).add("object", ingredient.isEmpty() ? new JsonArray() : Ingredient.CODEC.encodeStart(ops(), ingredient.compile()).getOrThrow());
            }
        }

        private ResourceLocation entity() { return ResourceLocation.parse(getData().document().get("entity").getAsString()); }
        private void setEntity(ResourceLocation value) {
            getData().document().addProperty("entity", value.toString());
            extraItemSlots[0].setItem(egg(value), false);
        }

        private JsonObject material(int index) { return getData().document().getAsJsonObject("item" + (index + 1)); }

        @Override public void buildIngredientProperties(UIElement content) {
            super.buildIngredientProperties(content);
            var material = material(selectedSlotIndex());
            content.addChild(floatField("每只所需物质量", material.get("amount").getAsFloat(), 0, Float.MAX_VALUE,
                    amount -> material.addProperty("amount", amount)));
        }

        @Override public void buildExtraItemProperties(UIElement content) { content.addChild(entityPicker(entity(), this::setEntity)); }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            content.addChildren(intField("刷怪能耗 (RF)", json.get("power").getAsInt(), 0, Integer.MAX_VALUE, value -> json.addProperty("power", value)),
                    resourceField("刷怪机内部 ID", ResourceLocation.parse(json.get("id").getAsString()), value -> json.addProperty("id", value.toString())));
        }
    }
}
