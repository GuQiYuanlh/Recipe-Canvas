package dev.recipecanvas.recipe.compat.ars_nouveau;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.Platform;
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
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.RecipeHelper;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.TreeSet;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "ars_nouveau_ritual_recipes", modID = "ars_nouveau")
public final class RitualRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation BUDDING = id("budding_conversion");
    private static final ResourceLocation ALAKARKINOS = id("alakarkinos_conversion");
    private static final ResourceLocation SCRY = id("scry_ritual");
    private static final ResourceLocation SUMMON = id("summon_ritual");
    private static final ResourceLocation DISPEL = id("dispel_entity");
    private static final List<ResourceLocation> TYPES = List.of(BUDDING, ALAKARKINOS, SCRY, SUMMON, DISPEL);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("ars_nouveau", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(BUDDING, "萌发方块转换", "minecraft:budding_amethyst");
        register(ALAKARKINOS, "奥术蟹考古", "minecraft:brush");
        register(SCRY, "探知仪式", "ars_nouveau:ritual_scrying");
        register(SUMMON, "召唤仪式", "ars_nouveau:ritual_summon_undead");
        register(DISPEL, "驱散生物", "ars_nouveau:glyph_dispel");
    }

    private void register(ResourceLocation type, String title, String icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, ResourceLocation.parse(icon)));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPES.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = json(switch (type.getPath()) {
                case "budding_conversion" -> "{\"input\":\"minecraft:amethyst_block\",\"result\":\"minecraft:budding_amethyst\"}";
                case "alakarkinos_conversion" -> "{\"input\":\"minecraft:gravel\",\"table\":\"minecraft:archaeology/trail_ruins_common\",\"weight\":100}";
                case "scry_ritual" -> "{\"augment\":\"c:ores/redstone\",\"highlight\":\"c:ores/redstone\"}";
                case "summon_ritual" -> """
                        {"augment":{"item":"minecraft:amethyst_shard"},"source":{"mobSource":"MOB_LIST"},"count":5,
                         "mobs":[{"mob":"minecraft:bat","weight":1}]}
                        """;
                case "dispel_entity" -> "{\"entity\":\"minecraft:blaze\",\"loot_table\":\"minecraft:entities/blaze\"}";
                default -> throw new IllegalArgumentException(type.toString());
            });
            json.addProperty("type", type.toString());
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var json = getData().document();
            var body = RecipeEditorUi.column().setId("ars_nouveau_" + entry.getType().getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(243).minWidth(0).gapAll(5).paddingAll(5));
            var panel = panel("ars_ritual_slots", 151, 56);
            panel.addChild(arrow(61, 24));
            if (entry.isType(SUMMON)) {
                panel.addChildren(label(Component.literal("仪式媒介"), 8, 7, 58),
                        standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "ars_ritual_augment", 22, 24),
                        label(Component.literal("召唤生物"), 100, 7, 52));
                var mobs = json.getAsJsonArray("mobs");
                var source = json.getAsJsonObject("source").get("mobSource").getAsString();
                if (source.equals("CURRENT_BIOME")) panel.addChild(label(Component.literal("当前群系"), 98, 26, 50));
                else if (!mobs.isEmpty()) panel.addChild(at(entityIcon(mobs.get(0).getAsJsonObject().get("mob").getAsString()), 111, 24, 18, 18));
            } else if (entry.isType(SCRY)) {
                var augment = RecipeHelper.itemsFromTag(ResourceLocation.parse(json.get("augment").getAsString()));
                var tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse(json.get("highlight").getAsString()));
                var highlight = BuiltInRegistries.BLOCK.getTag(tag).flatMap(set -> set.stream().findFirst())
                        .map(holder -> holder.value().asItem().getDefaultInstance()).orElse(ItemStack.EMPTY);
                panel.addChildren(label(Component.literal("媒介标签"), 8, 7, 54), label(Component.literal("高亮方块标签"), 92, 7, 59),
                        at(createItemIcon(augment.length == 0 ? ItemStack.EMPTY : augment[0], 18), 22, 24, 18, 18),
                        at(createItemIcon(highlight, 18), 111, 24, 18, 18));
            } else if (entry.isType(DISPEL)) {
                panel.addChildren(label(Component.literal("目标生物"), 8, 7, 52), at(entityIcon(json.get("entity").getAsString()), 22, 24, 18, 18),
                        label(Component.literal("驱散掉落"), 98, 7, 52), at(createItemIcon(new ItemStack(Items.CHEST), 18), 111, 24, 18, 18));
            } else {
                panel.addChildren(label(Component.literal("作用方块"), 8, 7, 54), blockSlot("input", 0, 22));
                if (entry.isType(BUDDING)) panel.addChildren(label(Component.literal("生成方块"), 100, 7, 51), blockSlot("result", 1, 111));
                else panel.addChildren(label(Component.literal("奥术蟹掉落"), 95, 7, 56),
                        at(createItemIcon(new ItemStack(Items.BRUSH), 18), 111, 24, 18, 18));
            }
            return body.addChild(centered(panel));
        }

        private UIElement entityIcon(String id) {
            var entity = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id));
            var egg = entity == null ? null : SpawnEggItem.byId(entity);
            return createItemIcon(new ItemStack(egg == null ? Items.NAME_TAG : egg), 18)
                    .style(style -> style.tooltips(entity == null ? Component.literal(id) : entity.getDescription()));
        }

        private UIElement blockSlot(String key, int index, int left) {
            var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(block(key).asItem().getDefaultInstance(), false);
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return standardSlot(slot, "ars_ritual_block_" + key, left, 24);
        }

        private Block block(String key) {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(getData().document().get(key).getAsString()));
        }

        private void setBlock(String key, Block value) {
            getData().document().addProperty(key, BuiltInRegistries.BLOCK.getKey(value).toString());
            reloadCanvas();
        }

        @Override public void load() {
            if (!entry.isType(SUMMON)) return;
            try {
                loadIngredientSlot(0, RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops(), getData().document().get("augment")).getOrThrow()));
            } catch (RecipeImportException error) { throw new IllegalArgumentException(error); }
        }

        @Override public void save() {
            if (entry.isType(SUMMON)) getData().document().add("augment", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), getVisualIngredient(0).compile()).getOrThrow());
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            if (!(entry.isType(BUDDING) || entry.isType(ALAKARKINOS)) || selectedSlotIndex() < 0) return false;
            var key = selectedSlotIndex() == 0 ? "input" : "result";
            content.addChild(PropertiesView.createBlockConfigurator(key.equals("input") ? "作用方块" : "生成方块", () -> block(key), value -> setBlock(key, value)));
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (entry.isType(SCRY)) {
                content.addChildren(PropertiesView.createItemTagConfigurator(ResourceLocation.parse(json.get("augment").getAsString()), value -> {
                    json.addProperty("augment", value.location().toString()); reloadCanvas();
                }), RecipeSearchComponents.blockTag("高亮方块标签", () -> ResourceLocation.parse(json.get("highlight").getAsString()),
                        value -> json.addProperty("highlight", value.toString()), this::reloadCanvas));
            } else if (entry.isType(SUMMON)) {
                summonProperties(content, json);
            } else if (entry.isType(DISPEL)) {
                content.addChildren(RecipeSearchComponents.entityType("被驱散的生物", () -> ResourceLocation.parse(json.get("entity").getAsString()),
                                value -> json.addProperty("entity", value.toString()), this::reloadCanvas, EntityType.BLAZE),
                        lootTable(json, "loot_table"));
                dispelConditions(content, json);
            } else if (entry.isType(ALAKARKINOS)) {
                content.addChildren(lootTable(json, "table"), intField("掉落表权重", json.get("weight").getAsInt(), 1, Integer.MAX_VALUE,
                        value -> json.addProperty("weight", value)));
            }
        }

        private void summonProperties(UIElement content, JsonObject json) {
            var source = json.getAsJsonObject("source");
            var kind = source.get("mobSource").getAsString();
            content.addChildren(selector("生物来源", List.of("CURRENT_BIOME", "MOB_LIST"), kind,
                            value -> Component.literal(value.equals("CURRENT_BIOME") ? "当前群系" : "自选生物组"),
                            value -> { source.addProperty("mobSource", value); reloadCanvas(); }),
                    intField("召唤数量", json.get("count").getAsInt(), 1, Integer.MAX_VALUE, value -> json.addProperty("count", value)));
            var mobs = json.getAsJsonArray("mobs");
            if (!kind.equals("MOB_LIST")) return;
            for (int index = 0; index < mobs.size(); index++) {
                int position = index;
                var row = mobs.get(index).getAsJsonObject();
                content.addChildren(RecipeSearchComponents.entityType("召唤生物 " + (index + 1), () -> ResourceLocation.parse(row.get("mob").getAsString()),
                                value -> row.addProperty("mob", value.toString()), this::reloadCanvas, EntityType.BAT),
                        intField("出现权重", row.get("weight").getAsInt(), 1, Integer.MAX_VALUE, value -> row.addProperty("weight", value)));
                if (mobs.size() > 1) content.addChild(WorkbenchTheme.button("移除此生物", () -> { mobs.remove(position); reloadCanvas(); }));
            }
            content.addChild(WorkbenchTheme.button("添加生物", () -> { mobs.add(json("{\"mob\":\"minecraft:bat\",\"weight\":1}")); reloadCanvas(); }));
        }

        private UIElement lootTable(JsonObject json, String key) {
            var current = ResourceLocation.parse(json.get(key).getAsString());
            var choices = new TreeSet<ResourceLocation>();
            choices.add(current);
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) choices.addAll(server.reloadableRegistries().getKeys(Registries.LOOT_TABLE));
            return RecipeSearchComponents.catalog("掉落来源", () -> current, value -> json.addProperty(key, value.toString()),
                    this::reloadProperties, List.copyOf(choices), value -> Component.literal(value.toString()), current);
        }

        private void dispelConditions(UIElement content, JsonObject json) {
            var rules = json.has("loot_conditions") ? json.getAsJsonArray("loot_conditions") : new JsonArray();
            for (int index = 0; index < rules.size(); index++) {
                int position = index;
                var condition = rules.get(index).getAsJsonObject();
                var predicate = condition.getAsJsonObject("predicate");
                if (predicate != null && predicate.has("flags") && predicate.getAsJsonObject("flags").has("is_on_fire")) {
                    var flags = predicate.getAsJsonObject("flags");
                    content.addChild(switchField("目标处于着火状态", flags.get("is_on_fire").getAsBoolean(),
                            value -> flags.addProperty("is_on_fire", value)));
                } else if (predicate != null && predicate.has("type_specific")
                        && new JsonPrimitive("ars_nouveau:percent_health_equal_or_lower").equals(predicate.getAsJsonObject("type_specific").get("type"))) {
                    var health = predicate.getAsJsonObject("type_specific");
                    content.addChild(floatField("生命值上限 (%)", 100 * health.get("threshold").getAsFloat(), 0, 100,
                            value -> health.addProperty("threshold", value / 100)));
                } else content.addChild(sectionTitle("原生条件：" + condition.get("condition").getAsString()));
                content.addChild(WorkbenchTheme.button("移除此条件", () -> { rules.remove(position); reloadProperties(); }));
            }
            content.addChildren(WorkbenchTheme.button("添加着火条件", () -> {
                rules.add(json("{\"predicate\":{\"flags\":{\"is_on_fire\":true}},\"entity\":\"this\",\"condition\":\"minecraft:entity_properties\"}"));
                json.add("loot_conditions", rules); reloadProperties();
            }), WorkbenchTheme.button("添加生命值条件", () -> {
                rules.add(json("""
                        {"predicate":{"type_specific":{"type":"ars_nouveau:percent_health_equal_or_lower","threshold":0.5}},
                         "entity":"this","condition":"minecraft:entity_properties"}
                        """));
                json.add("loot_conditions", rules); reloadProperties();
            }));
        }
    }
}
