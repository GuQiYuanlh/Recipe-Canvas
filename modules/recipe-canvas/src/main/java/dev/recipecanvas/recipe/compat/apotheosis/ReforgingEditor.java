package dev.recipecanvas.recipe.compat.apotheosis;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "apotheosis_reforging", modID = "apotheosis")
public final class ReforgingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("apotheosis:reforging");
    private static final ResourceLocation TABLE = ResourceLocation.parse("apotheosis:reforging_table");
    private static final ResourceLocation SIGIL = ResourceLocation.parse("apotheosis:sigil_of_rebirth");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "装备词缀重铸", TYPE.getNamespace(), TYPE, TABLE));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "装备词缀重铸", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            document(JsonParser.parseString("""
                    {"type":"apotheosis:reforging","rarity":"apotheosis:common","tables":["apotheosis:reforging_table"],
                    "material_cost":1,"sigil_cost":0,"level_cost":2}
                    """).getAsJsonObject());
        }

        private ResourceLocation rarity() { return ResourceLocation.parse(document().get("rarity").getAsString()); }

        private int cost(String key) { return document().has(key) ? document().get(key).getAsInt() : 0; }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = panel("apotheosis_reforging_canvas", 171, 63);
            var rarity = RarityRegistry.INSTANCE.getValue(getData().rarity());
            var material = rarity == null ? ItemStack.EMPTY : new ItemStack(rarity.getMaterial(), Math.max(1, getData().cost("material_cost")));
            var sigil = new ItemStack(BuiltInRegistries.ITEM.get(SIGIL), getData().cost("sigil_cost"));
            var original = new ItemStack(Items.IRON_CHESTPLATE);
            panel.addChildren(label(Component.literal("装备"), 8, 8, 31), label(Component.literal("词缀材料"), 36, 8, 41),
                    label(Component.literal("重铸符印"), 76, 8, 42), label(Component.literal("重铸后装备"), 122, 8, 49),
                    at(createItemIcon(original, 18), 10, 23, 18, 18), at(createItemIcon(material, 18), 48, 23, 18, 18),
                    at(createItemIcon(sigil, 18), 81, 23, 18, 18), arrow(106, 24), at(createItemIcon(original, 18), 139, 23, 18, 18),
                    label(Component.literal("消耗等级：" + getData().cost("level_cost")), 10, 48, 140));
            return centered(panel);
        }

        @Override public void load() {}
        @Override public void save() {}

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            var rarities = RarityRegistry.INSTANCE.getKeys().stream().sorted().toList();
            content.addChild(RecipeSearchComponents.catalog("词缀稀有度", getData()::rarity, value -> json.addProperty("rarity", value.toString()),
                    this::reloadCanvas, rarities, value -> RarityRegistry.INSTANCE.getValue(value).toComponent(), getData().rarity()));
            content.addChildren(cost("词缀材料数量", "material_cost"), cost("重铸符印数量", "sigil_cost"), cost("经验等级消耗", "level_cost"));
            tableProperties(content, json);
        }

        private UIElement cost(String title, String key) {
            return intField(title, getData().cost(key), 0, Integer.MAX_VALUE, value -> {
                getData().document().addProperty(key, value);
                reloadCanvas();
            });
        }

        private void tableProperties(UIElement content, JsonObject json) {
            var encoded = json.get("tables");
            boolean tagged = encoded.isJsonPrimitive() && encoded.getAsString().startsWith("#");
            content.addChild(selector("可用重铸台", List.of(false, true), tagged,
                    value -> Component.literal(value ? "方块标签" : "指定方块"), value -> {
                        if (value) json.addProperty("tables", "#apotheosis:reforging_tables");
                        else json.add("tables", JsonParser.parseString("[\"apotheosis:reforging_table\"]"));
                        reloadProperties();
                    }));
            if (tagged) {
                content.addChild(RecipeSearchComponents.blockTag("重铸台标签", () -> ResourceLocation.parse(json.get("tables").getAsString().substring(1)),
                        value -> json.addProperty("tables", "#" + value), () -> {}));
                return;
            }
            var blocks = encoded.isJsonArray() ? encoded.getAsJsonArray().deepCopy() : new JsonArray();
            if (encoded.isJsonPrimitive()) blocks.add(encoded);
            for (int index = 0; index < blocks.size(); index++) {
                int position = index;
                content.addChild(RecipeEditorUi.row().addChildren(PropertiesView.createBlockConfigurator("重铸台 " + (index + 1),
                        () -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(blocks.get(position).getAsString())), value -> {
                            blocks.set(position, new com.google.gson.JsonPrimitive(BuiltInRegistries.BLOCK.getKey(value).toString()));
                            json.add("tables", blocks);
                        }), WorkbenchTheme.button("移除", () -> {
                            blocks.remove(position);
                            json.add("tables", blocks);
                            reloadProperties();
                        })));
            }
            content.addChild(WorkbenchTheme.button("添加重铸台", () -> {
                blocks.add(TABLE.toString());
                json.add("tables", blocks);
                reloadProperties();
            }));
        }
    }
}
