package dev.recipecanvas.recipe.compat.apotheosis;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "apotheosis_workshops", modID = "apotheosis")
public final class ApotheosisWorkshopEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation SOCKETS = id("add_sockets");
    private static final ResourceLocation UPGRADE = id("sized_upgrade_recipe");
    private static final ResourceLocation SALVAGE = id("salvaging");
    private static final ResourceLocation CUT = id("purity_upgrade");
    private static final List<String> PURITIES = List.of("cracked", "chipped", "flawed", "normal", "flawless", "perfect");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("apotheosis", path); }

    private static RegistryOps<JsonElement> ops() {
        return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(SOCKETS, "追加装备插槽", "minecraft:smithing_table");
        register(UPGRADE, "装备升阶", "minecraft:smithing_table");
        register(SALVAGE, "词缀装备拆解", "apotheosis:salvaging_table");
        register(CUT, "宝石提纯", "apotheosis:gem_cutting_table");
    }

    private void register(ResourceLocation type, String title, String icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, ResourceLocation.parse(icon)));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return SOCKETS.equals(type) || UPGRADE.equals(type) || SALVAGE.equals(type) || CUT.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        var type = ResourceLocation.parse(json.get("type").getAsString());
        if (SALVAGE.equals(type) && json.getAsJsonArray("outputs").size() > RecipeCanvas.MAX_OUTPUT) return null;
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = JsonParser.parseString(switch (type.getPath()) {
                case "add_sockets" -> """
                        {"input":{"item":"apotheosis:sigil_of_socketing"},"max_sockets":2}
                        """;
                case "sized_upgrade_recipe" -> """
                        {"template":{"item":"apotheosis:iron_upgrade_smithing_template"},"base":{"item":"minecraft:chainmail_helmet"},
                        "addition":{"tag":"c:ingots/iron","count":4},"result":{"id":"minecraft:iron_helmet"}}
                        """;
                case "salvaging" -> """
                        {"input":{"type":"apotheosis:gem","purity":"flawless"},
                        "outputs":[{"stack":{"id":"apotheosis:gem_dust"},"min_count":4,"max_count":7}]}
                        """;
                case "purity_upgrade" -> """
                        {"purity":"cracked","left":[{"item":"apotheosis:gem_dust","count":1}],
                        "right":[{"item":"apotheosis:mysterious_scrap_metal","count":3}]}
                        """;
                default -> throw new IllegalArgumentException(type.toString());
            }).getAsJsonObject();
            json.addProperty("type", type.toString());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var json = getData().document();
            var body = RecipeEditorUi.column().setId("apotheosis_" + entry.getType().getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(260).minWidth(0).paddingAll(5).gapAll(4));
            if (entry.isType(UPGRADE) || entry.isType(SOCKETS)) {
                var panel = StationLayout.panel("apotheosis_smithing_inputs", 143, 52);
                if (entry.isType(UPGRADE)) {
                    panel.addChildren(slot(0, "升阶模板", 10), slot(1, "原装备", 32), slot(2, "升阶材料", 54),
                            StationLayout.arrow(81, 18), StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "apotheosis_smithing_result", 112, 18));
                } else {
                    panel.addChildren(titledIcon(new ItemStack(Items.IRON_CHESTPLATE), "带词缀的装备", 19), slot(0, "开孔符印", 41),
                            StationLayout.arrow(69, 18), titledIcon(new ItemStack(Items.IRON_CHESTPLATE), "保留原装备并增加插槽", 102));
                }
                body.addChild(StationLayout.centered(panel));
            } else if (entry.isType(SALVAGE)) {
                var panel = StationLayout.panel("apotheosis_salvaging_input", 96, 52);
                panel.addChildren(slot(0, "拆解材料", 24), StationLayout.arrow(54, 18));
                body.addChild(StationLayout.centered(panel));
                var outputs = json.getAsJsonArray("outputs");
                for (int index = 0; index < outputs.size(); index++) {
                    int position = index;
                    body.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(4)).addChildren(createOutputSlot(index, SLOT_SIZE),
                            canvasAction("remove_output_" + index, "移除拆解产物", () -> changeRows(() -> outputs.remove(position)))));
                }
                if (outputs.size() < MAX_OUTPUT) body.addChild(canvasAction("add_output", "添加拆解产物", () -> changeRows(() ->
                        outputs.add(JsonParser.parseString("{\"stack\":{\"id\":\"apotheosis:gem_dust\"},\"min_count\":1,\"max_count\":1}")))));
            } else {
                var gem = new ItemStack(BuiltInRegistries.ITEM.get(id("gem")));
                var panel = StationLayout.panel("apotheosis_gem_cutting", 132, 52);
                panel.addChildren(titledIcon(gem, "原宝石", 24), StationLayout.arrow(56, 18), titledIcon(gem, "更高纯度的同一宝石", 91));
                body.addChildren(StationLayout.centered(panel), side(json, "left", "左侧材料", 0), side(json, "right", "右侧材料", json.getAsJsonArray("left").size()));
            }
            return body;
        }

        private UIElement slot(int index, String title, int left) {
            var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
            slot.style(style -> style.tooltips(Component.literal(title)));
            return StationLayout.standardSlot(slot, "apotheosis_material_" + index, left, 18);
        }

        private UIElement titledIcon(ItemStack stack, String title, int left) {
            return StationLayout.at(createItemIcon(stack, JEI_SLOT_SIZE).style(style -> style.tooltips(Component.literal(title))), left, 18, 18, 18);
        }

        private UIElement side(JsonObject json, String key, String title, int offset) {
            var entries = json.getAsJsonArray(key);
            var content = RecipeEditorUi.column().addChild(sectionTitle(title));
            for (int index = 0; index < entries.size(); index++) {
                int position = index;
                content.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(4)).addChildren(createIngredientSlot(offset + index, SLOT_SIZE),
                        canvasAction(key + "_remove_" + position, "移除" + title, () -> changeRows(() -> entries.remove(position)))));
            }
            content.addChild(canvasAction(key + "_add", "添加" + title, () -> changeRows(() -> entries.add(JsonParser.parseString("{\"item\":\"apotheosis:gem_dust\",\"count\":1}")))));
            return content;
        }

        private void changeRows(Runnable edit) {
            save();
            edit.run();
            returnToRecipeProperties();
            navigationView.loadCanvas();
        }

        @Override public boolean ingredientHasCount(int index) { return entry.isType(CUT) || entry.isType(UPGRADE) && index == 2; }

        @Override public void load() {
            var json = getData().document();
            if (entry.isType(CUT)) {
                int index = 0;
                for (String side : List.of("left", "right")) for (var element : json.getAsJsonArray(side)) loadIngredientSlot(index++, decodeIngredient(element, true));
            } else if (entry.isType(UPGRADE)) {
                loadIngredientSlot(0, decodeIngredient(json.get("template"), false));
                loadIngredientSlot(1, decodeIngredient(json.get("base"), false));
                loadIngredientSlot(2, decodeIngredient(json.get("addition"), true));
                setVisualOutput(0, ItemStack.CODEC.parse(ops(), json.get("result")).getOrThrow());
            } else {
                loadIngredientSlot(0, decodeIngredient(json.get("input"), false));
                if (entry.isType(SALVAGE)) {
                    int index = 0;
                    for (var element : json.getAsJsonArray("outputs")) setVisualOutput(index++, ItemStack.CODEC.parse(ops(), element.getAsJsonObject().get("stack")).getOrThrow());
                }
            }
        }

        @Override public void save() {
            var json = getData().document();
            if (entry.isType(CUT)) {
                int index = 0;
                for (String key : List.of("left", "right")) {
                    var existing = json.getAsJsonArray(key);
                    var next = new JsonArray();
                    for (int slot = 0; slot < existing.size(); slot++) next.add(encodeIngredient(getVisualIngredient(index++), true));
                    existing.asList().clear();
                    next.forEach(existing::add);
                }
            } else if (entry.isType(UPGRADE)) {
                json.add("template", encodeIngredient(getVisualIngredient(0), false));
                json.add("base", encodeIngredient(getVisualIngredient(1), false));
                json.add("addition", encodeIngredient(getVisualIngredient(2), true));
                json.add("result", ItemStack.CODEC.encodeStart(ops(), getVisualOutput(0).getItem()).getOrThrow());
            } else {
                json.add("input", encodeIngredient(getVisualIngredient(0), false));
                if (entry.isType(SALVAGE)) {
                    int index = 0;
                    for (var element : json.getAsJsonArray("outputs")) element.getAsJsonObject().add("stack",
                            ItemStack.CODEC.encodeStart(ops(), getVisualOutput(index++).getItem()).getOrThrow());
                }
            }
        }

        @Override public void buildResultProperties(UIElement content) {
            super.buildResultProperties(content);
            if (!entry.isType(SALVAGE)) return;
            var row = getData().document().getAsJsonArray("outputs").get(selectedSlotIndex()).getAsJsonObject();
            content.addChildren(intField("最少数量", row.get("min_count").getAsInt(), 0, 99, value -> row.addProperty("min_count", value)),
                    intField("最多数量", row.get("max_count").getAsInt(), 1, 99, value -> row.addProperty("max_count", value)));
        }

        @Override public void validateSlotEdit() {
            if (!entry.isType(SALVAGE) || navigationView.getSlotSelection().kind() != dev.recipecanvas.recipe.gui.editor.SlotSelection.Kind.RESULT) return;
            var row = getData().document().getAsJsonArray("outputs").get(selectedSlotIndex()).getAsJsonObject();
            if (row.get("min_count").getAsInt() > row.get("max_count").getAsInt())
                throw new IllegalArgumentException("最少数量不能大于最多数量");
        }

        @Override public boolean hasAdvancedProperties() { return entry.isType(SOCKETS) || entry.isType(CUT); }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (entry.isType(SOCKETS)) content.addChild(intField("插槽上限", json.get("max_sockets").getAsInt(), 1, Integer.MAX_VALUE,
                    value -> json.addProperty("max_sockets", value)));
            if (entry.isType(CUT)) content.addChild(selector("原宝石纯度", PURITIES, json.get("purity").getAsString(), Component::literal,
                    value -> json.addProperty("purity", value)));
        }

        private static RecipeIngredient decodeIngredient(JsonElement element, boolean counted) {
            try {
                if (counted) {
                    var value = SizedIngredient.FLAT_CODEC.parse(ops(), element).getOrThrow();
                    return RecipeImporter.importIngredient(value.ingredient()).setCount(value.count());
                }
                return RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops(), element).getOrThrow());
            } catch (RecipeImportException exception) {
                throw new IllegalArgumentException(exception);
            }
        }

        private static JsonElement encodeIngredient(RecipeIngredient value, boolean counted) {
            return counted ? SizedIngredient.FLAT_CODEC.encodeStart(ops(), new SizedIngredient(value.compile(), value.getCount())).getOrThrow()
                    : Ingredient.CODEC_NONEMPTY.encodeStart(ops(), value.compile()).getOrThrow();
        }
    }
}
