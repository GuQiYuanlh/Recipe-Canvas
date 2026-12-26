package dev.recipecanvas.recipe.compat.extrabotany;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.compat.botania.FlowerTransmutationEditor;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import velrondevs.botania.common.crafting.StateIngredientHelper;

import java.util.Arrays;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "extrabotany_workshops", modID = "extrabotany")
public final class ExtraBotanyWorkshopEditor implements RecipeAdapter, RecipeImportHandler {
    private enum Workshop {
        EDELWEISS("edelweiss", "雪绒花", "edelweiss"),
        OMNIVIOLET("omniviolet", "通用紫罗兰", "omniviolet"),
        STONESIA("stonesia", "石材产魔", "stonesia"),
        SMASH("pedestal_smash", "基座锤砸", "pedestal_livingrock");

        private final ResourceLocation type;
        private final String name;
        private final ResourceLocation icon;

        Workshop(String type, String name, String icon) {
            this.type = id(type);
            this.name = name;
            this.icon = id(icon);
        }

        static Workshop of(ResourceLocation type) { return Arrays.stream(values()).filter(workshop -> workshop.type.equals(type)).findFirst().orElse(null); }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("extrabotany", path); }

    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var workshop : Workshop.values()) {
            registerCategory(RecipeEditorCategory.of(workshop.type, workshop.name, workshop.type.getNamespace(), workshop.type, workshop.icon));
            registerEditorType(RecipeEditorType.of(workshop.type, workshop.type, workshop.name, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Workshop.of(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = JsonParser.parseString(switch (Workshop.of(type)) {
                case EDELWEISS -> "{\"input\":\"minecraft:snow_golem\",\"outputMana\":3200}";
                case OMNIVIOLET -> "{\"input\":{\"item\":\"minecraft:book\"},\"burnTime\":50}";
                case STONESIA -> "{\"input\":{\"tag\":\"minecraft:gold_ores\",\"type\":\"tag\"},\"outputMana\":580}";
                case SMASH -> """
                        {"input":{"item":"minecraft:potato"},"strike":5,"exp":5,"output":{"id":"minecraft:baked_potato"},
                        "smash_tools":{"tag":"extrabotany:hammers"}}
                        """;
            }).getAsJsonObject();
            json.addProperty("type", type.toString());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final Workshop workshop;

        public Canvas(NavigationView navigation, RecipeEntry entry) {
            super(navigation, entry);
            workshop = Workshop.of(entry.getType());
        }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("extrabotany_" + entry.getType().getPath() + "_canvas", 139, 50);
            switch (workshop) {
                case EDELWEISS -> panel.addChild(StationLayout.at(createItemIcon(entityIcon(), JEI_SLOT_SIZE), 25, 16, 18, 18));
                case STONESIA -> {
                    var input = getData().document().get("input");
                    var block = StateIngredientHelper.CODEC.parse(ops(), input).getOrThrow();
                    var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(FlowerTransmutationEditor.display(block), false);
                    panel.addChild(StationLayout.standardSlot(slot, "extrabotany_stonesia_block", 25, 16));
                }
                case OMNIVIOLET -> panel.addChild(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "extrabotany_violet_fuel", 25, 16));
                case SMASH -> panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "extrabotany_smash_material", 14, 16),
                        StationLayout.standardSlot(createIngredientSlot(1, JEI_SLOT_SIZE), "extrabotany_smash_tool", 36, 16));
            }
            panel.addChild(StationLayout.arrow(65, 16));
            if (workshop == Workshop.SMASH) panel.addChild(StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "extrabotany_smash_result", 101, 16));
            else panel.addChild(StationLayout.at(createItemIcon(new ItemStack(BuiltInRegistries.ITEM.get(workshop.icon)), JEI_SLOT_SIZE), 101, 16, 18, 18));
            return StationLayout.centered(panel);
        }

        private ItemStack entityIcon() {
            var value = getData().document().get("input");
            if (value.isJsonArray() && !value.getAsJsonArray().isEmpty()) value = value.getAsJsonArray().get(0);
            if (!value.isJsonPrimitive() || value.getAsString().startsWith("#")) return ItemStack.EMPTY;
            var egg = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(value.getAsString())).map(SpawnEggItem::byId).orElse(null);
            return egg == null ? ItemStack.EMPTY : new ItemStack(egg);
        }

        @Override public void load() {
            var json = getData().document();
            if (workshop == Workshop.SMASH || workshop == Workshop.OMNIVIOLET) loadInput(0, json.get("input"));
            if (workshop == Workshop.SMASH) {
                loadInput(1, json.get("smash_tools"));
                setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("output")).getOrThrow());
            }
        }

        private void loadInput(int index, JsonElement element) {
            try {
                loadIngredientSlot(index, RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops(), element).getOrThrow()));
            } catch (RecipeImportException exception) {
                throw new IllegalArgumentException(exception);
            }
        }

        @Override public void save() {
            var json = getData().document();
            if (workshop == Workshop.SMASH || workshop == Workshop.OMNIVIOLET) {
                json.add("input", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), getVisualIngredient(0).compile()).getOrThrow());
            }
            if (workshop == Workshop.SMASH) {
                json.add("smash_tools", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), getVisualIngredient(1).compile()).getOrThrow());
                json.add("output", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            switch (workshop) {
                case EDELWEISS -> entityRule(content);
                case STONESIA -> FlowerTransmutationEditor.buildStateIngredient(content, StateIngredientHelper.CODEC.parse(ops(), json.get("input")).getOrThrow(), value -> {
                    json.add("input", StateIngredientHelper.CODEC.encodeStart(ops(), value).getOrThrow());
                    reloadCanvas();
                    reloadProperties();
                });
                case OMNIVIOLET -> content.addChild(intField("燃烧时间（刻）", json.get("burnTime").getAsInt(), 1, Integer.MAX_VALUE,
                        value -> json.addProperty("burnTime", value)));
                case SMASH -> content.addChildren(intField("锤击次数", json.get("strike").getAsInt(), 1, Integer.MAX_VALUE, value -> json.addProperty("strike", value)),
                        intField("获得经验", json.get("exp").getAsInt(), 0, Integer.MAX_VALUE, value -> json.addProperty("exp", value)));
            }
            if (workshop == Workshop.EDELWEISS || workshop == Workshop.STONESIA) content.addChild(intField("产生魔力", json.get("outputMana").getAsInt(), 0,
                    Integer.MAX_VALUE, value -> json.addProperty("outputMana", value)));
        }

        private void entityRule(UIElement content) {
            var json = getData().document();
            var value = json.get("input");
            boolean tagged = value.isJsonPrimitive() && value.getAsString().startsWith("#");
            content.addChild(selector("生物匹配方式", List.of(false, true), tagged, taggedMode -> Component.literal(taggedMode ? "生物标签" : "生物列表"), enabled -> {
                json.addProperty("input", enabled ? "#minecraft:undead" : "minecraft:snow_golem");
                reloadCanvas();
                reloadProperties();
            }));
            if (tagged) {
                var tag = ResourceLocation.parse(value.getAsString().substring(1));
                content.addChild(RecipeSearchComponents.entityTag("生物标签", () -> tag, next -> json.addProperty("input", "#" + next), this::reloadCanvas));
                return;
            }
            var entries = value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
            if (value.isJsonPrimitive()) entries.add(value);
            for (int index = 0; index < entries.size(); index++) {
                int position = index;
                content.addChild(RecipeSearchComponents.entityType("匹配生物", () -> ResourceLocation.parse(entries.get(position).getAsString()), next -> {
                    entries.set(position, new JsonPrimitive(next.toString()));
                    json.add("input", entries.size() == 1 ? entries.get(0) : entries);
                }, this::reloadCanvas, EntityType.SNOW_GOLEM));
                if (entries.size() > 1) content.addChild(WorkbenchTheme.button("移除此生物", () -> {
                    entries.remove(position);
                    json.add("input", entries.size() == 1 ? entries.get(0) : entries);
                    reloadCanvas();
                    reloadProperties();
                }));
            }
            content.addChild(WorkbenchTheme.button("添加生物", () -> {
                entries.add("minecraft:snow_golem");
                json.add("input", entries);
                reloadCanvas();
                reloadProperties();
            }));
        }
    }
}
