package dev.recipecanvas.recipe.compat.ars_additions;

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
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.RecipeHelper;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;
import java.util.TreeSet;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

@LDLRegister(registry = RecipeAdapter.ID, name = "ars_additions_workstations", modID = "ars_additions")
public final class ArsAdditionsEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation LOCATE = id("locate_structure");
    private static final ResourceLocation SPAWNER = id("source_spawner");
    private static final ResourceLocation CHARM = id("charm_charging");
    private static final ResourceLocation BULK = id("bulk_scribing");
    private static final ResourceLocation SCROLL = id("imbue_scroll");
    private static final ResourceLocation CHAMBER = ResourceLocation.parse("ars_nouveau:imbuement_chamber");
    private static final List<ResourceLocation> TYPES = List.of(LOCATE, SPAWNER, CHARM, BULK, SCROLL);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("ars_additions", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(LOCATE, "结构定位仪式", id("ritual_locate_structure"));
        register(SPAWNER, "源质刷怪笼", id("source_spawner"));
        register(CHARM, "护符充能", CHAMBER);
        register(BULK, "批量抄写", CHAMBER);
        register(SCROLL, "灌注法术卷轴", CHAMBER);
    }

    private void register(ResourceLocation type, String title, ResourceLocation icon) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, icon));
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
                case "locate_structure" -> """
                        {"id":"ars_additions:igloo","structure":{"tag":"ars_additions:igloo"},"augments":[{"key":"minecraft:ice"}]}
                        """;
                case "source_spawner" -> """
                        {"id":"ars_additions:default","tag_modifiers":[{"type":"ars_additions:remove_guaranteed_drops"},
                        {"strip_tags":["Inventory","Items"],"type":"ars_additions:remove_tag"}]}
                        """;
                case "charm_charging" -> """
                        {"id":"ars_additions:fall_prevention_charm","item":"ars_additions:fall_prevention_charm","costPerDamage":20}
                        """;
                case "bulk_scribing" -> "{\"id\":\"ars_additions:bulk_scriber\"}";
                case "imbue_scroll" -> "{\"id\":\"ars_additions:imbue_scroll\"}";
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
            var body = RecipeEditorUi.column().setId("ars_additions_" + entry.getType().getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(243).gapAll(5).paddingAll(5));
            var panel = panel("ars_additions_station", 154, 54);
            panel.addChild(arrow(65, 22));
            if (entry.isType(LOCATE)) {
                panel.addChildren(label(Component.literal("定位仪式"), 11, 6, 49), icon("ars_additions:ritual_locate_structure", 19, 22),
                        label(Component.literal("目标结构"), 100, 6, 52), icon("minecraft:compass", 111, 22));
                var augments = json.has("augments") ? json.getAsJsonArray("augments") : new JsonArray();
                var strip = RecipeEditorUi.row().layout(layout -> layout.gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
                for (int index = 0; index < augments.size(); index++) {
                    int position = index;
                    var rule = augments.get(index).getAsJsonObject();
                    var slot = createEditorSlot(SLOT_SIZE).setItem(augment(rule), false);
                    slot.setId("ars_additions_augment_" + index);
                    bindSlotSelection(slot, SlotSelection.ingredient(index));
                    strip.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(2)).addChildren(slot,
                            canvasAction("remove_augment_" + index, "移除媒介", () -> { augments.remove(position); refresh(); })));
                }
                body.addChildren(centered(panel), sectionTitle("仪式媒介"), strip, canvasAction("add_augment", "添加媒介", () -> {
                    augments.add(json("{\"key\":\"minecraft:ice\"}")); json.add("augments", augments); refresh();
                }));
                return body;
            }
            if (entry.isType(CHARM)) {
                var stack = BuiltInRegistries.ITEM.get(ResourceLocation.parse(json.get("item").getAsString())).getDefaultInstance();
                var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(stack, false);
                bindSlotSelection(slot, SlotSelection.ingredient(0));
                panel.addChildren(label(Component.literal("待充能护符"), 7, 6, 55), standardSlot(slot, "ars_additions_charm_input", 20, 22),
                        label(Component.literal("充能后护符"), 96, 6, 58), at(createItemIcon(stack, JEI_SLOT_SIZE), 113, 22, 18, 18));
            } else if (entry.isType(SPAWNER)) {
                var target = spawnerTarget(json);
                var key = target.has("key") ? ResourceLocation.tryParse(target.get("key").getAsString()) : null;
                var entity = key == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElse(null);
                var egg = entity == null ? null : SpawnEggItem.byId(entity);
                String title = entity == null ? "任意捕获生物" : entity.getDescription().getString();
                if (target.has("tag")) title = "生物标签";
                panel.addChildren(label(Component.literal(title), 6, 6, 57),
                        at(createItemIcon(new ItemStack(egg == null ? Items.SPAWNER : egg), 18), 22, 22, 18, 18),
                        label(Component.literal("源质生成"), 98, 6, 51), icon("ars_additions:source_spawner", 113, 22));
                body.addChild(centered(panel));
                if (target.has("tag")) body.addChild(sectionTitle("#" + target.get("tag").getAsString()));
                return body;
            } else {
                panel.addChildren(label(Component.literal(entry.isType(BULK) ? "批量抄写材料" : "空白卷轴"), 8, 6, 55),
                        icon("ars_nouveau:spell_parchment", 20, 22), label(Component.literal("原生法术结果"), 96, 6, 58),
                        icon("ars_nouveau:spell_parchment", 113, 22));
            }
            return body.addChild(centered(panel));
        }

        private UIElement icon(String id, int left, int top) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            return at(createItemIcon(item.getDefaultInstance(), JEI_SLOT_SIZE), left, top, 18, 18);
        }

        private static ItemStack augment(JsonObject rule) {
            if (rule.has("key")) return BuiltInRegistries.ITEM.get(ResourceLocation.parse(rule.get("key").getAsString())).getDefaultInstance();
            var choices = RecipeHelper.itemsFromTag(ResourceLocation.parse(rule.get("tag").getAsString()));
            return choices.length == 0 ? ItemStack.EMPTY : choices[0].copy();
        }

        private void setAugment(JsonObject rule, ItemStack value) {
            if (value.isEmpty()) return;
            rule.remove("tag");
            rule.addProperty("key", BuiltInRegistries.ITEM.getKey(value.getItem()).toString());
            reloadCanvas();
        }

        private void setCharm(ItemStack value) {
            if (value.isEmpty()) return;
            getData().document().addProperty("item", BuiltInRegistries.ITEM.getKey(value.getItem()).toString());
            reloadCanvas();
        }

        @Override public void load() {}
        @Override public void save() {}

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0) return false;
            var json = getData().document();
            if (entry.isType(CHARM)) {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("护符",
                        () -> BuiltInRegistries.ITEM.get(ResourceLocation.parse(json.get("item").getAsString())).getDefaultInstance(), this::setCharm)));
            } else if (entry.isType(LOCATE) && index < json.getAsJsonArray("augments").size()) {
                var row = json.getAsJsonArray("augments").get(index).getAsJsonObject();
                content.addChild(selector("仪式媒介", List.of(false, true), row.has("tag"),
                        value -> Component.literal(value ? "物品标签" : "指定物品"), value -> {
                            if (value) { row.remove("key"); row.addProperty("tag", "minecraft:planks"); }
                            else { row.remove("tag"); row.addProperty("key", "minecraft:ice"); }
                            reloadCanvas();
                        }));
                if (row.has("tag")) content.addChild(PropertiesView.createItemTagConfigurator(ResourceLocation.parse(row.get("tag").getAsString()),
                        value -> { row.addProperty("tag", value.location().toString()); reloadCanvas(); }));
                else content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator("媒介物品", () -> augment(row),
                        value -> setAugment(row, value))));
            } else return false;
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            content.addChild(RecipeEditorUi.fieldGroup("模组内部 ID", RecipeEditorUi.resourceLocationField(
                    ResourceLocation.parse(json.get("id").getAsString()), value -> json.addProperty("id", value.toString()))));
            if (entry.isType(LOCATE)) {
                var structure = json.getAsJsonObject("structure");
                var tagged = structure.has("tag");
                content.addChildren(selector("结构匹配", List.of(false, true), tagged, value -> Component.literal(value ? "结构标签" : "指定结构"), value -> {
                    if (value) json.add("structure", json("{\"tag\":\"ars_additions:igloo\"}"));
                    else json.add("structure", json("{\"key\":\"minecraft:igloo\"}"));
                    reloadProperties();
                }), intField("搜索半径（区块）", json.has("radius") ? json.get("radius").getAsInt() : 50, 1, Integer.MAX_VALUE,
                        value -> json.addProperty("radius", value)),
                        switchField("跳过已知结构", !json.has("skip_known_structures") || json.get("skip_known_structures").getAsBoolean(),
                                value -> json.addProperty("skip_known_structures", value)));
                if (tagged) content.addChild(RecipeSearchComponents.structureTag("目标结构标签", () -> ResourceLocation.parse(structure.get("tag").getAsString()),
                        value -> structure.addProperty("tag", value.toString()), this::reloadProperties));
                else {
                    var current = ResourceLocation.parse(structure.get("key").getAsString());
                    var keys = new TreeSet<ResourceLocation>();
                    keys.add(current);
                    var level = Minecraft.getInstance().level;
                    if (level != null) level.registryAccess().registry(Registries.STRUCTURE).ifPresent(registry -> keys.addAll(registry.keySet()));
                    content.addChild(RecipeSearchComponents.catalog("目标结构", () -> current, value -> structure.addProperty("key", value.toString()),
                            this::reloadProperties, List.copyOf(keys), value -> Component.literal(value.toString()), current));
                }
            } else if (entry.isType(CHARM)) {
                if (!json.has("costPerDamage")) content.addChild(sectionTitle("充能消耗使用模组默认值"));
                else content.addChild(intField("每点充能所需源质", json.get("costPerDamage").getAsInt(), 0, Integer.MAX_VALUE,
                        value -> json.addProperty("costPerDamage", value)));
            } else if (entry.isType(SPAWNER)) {
                spawnerProperties(content, json);
            } else content.addChild(sectionTitle("材料与源质消耗由模组按法术和批量计算"));
        }

        private static JsonObject spawnerTarget(JsonObject json) {
            var target = json.get("entity");
            if (target != null && target.isJsonObject()) return target.getAsJsonObject();
            var result = new JsonObject();
            if (target != null && target.isJsonPrimitive()) result.add("key", target);
            return result;
        }

        private void spawnerProperties(UIElement content, JsonObject json) {
            content.addChildren(switchField("指定生成生物", json.has("entity"), value -> {
                if (value) json.add("entity", json("{\"key\":\"minecraft:zombie\"}"));
                else json.remove("entity");
                reloadCanvas();
            }), switchField("自定义源质消耗", json.has("source"), value -> {
                if (value) json.addProperty("source", 100);
                else json.remove("source");
                reloadProperties();
            }));
            if (json.has("entity")) {
                var target = spawnerTarget(json);
                content.addChild(switchField("按生物标签匹配", target.has("tag"), tagged -> {
                    target.remove(tagged ? "key" : "tag");
                    target.addProperty(tagged ? "tag" : "key", tagged ? "minecraft:undead" : "minecraft:zombie");
                    json.add("entity", target);
                    reloadCanvas();
                }));
                if (target.has("tag")) content.addChild(RecipeSearchComponents.entityTag("生成生物标签",
                        () -> ResourceLocation.parse(target.get("tag").getAsString()),
                        value -> target.addProperty("tag", value.toString()), this::reloadCanvas));
                if (target.has("key")) content.addChild(RecipeSearchComponents.entityType("生成生物",
                        () -> ResourceLocation.parse(target.get("key").getAsString()), value -> {
                            target.addProperty("key", value.toString());
                            json.add("entity", target);
                        }, this::reloadCanvas, EntityType.ZOMBIE));
            }
            if (json.has("source")) content.addChild(intField("每次生成源质", json.get("source").getAsInt(), 0, Integer.MAX_VALUE, value -> json.addProperty("source", value)));
            var modifiers = json.has("tag_modifiers") ? json.getAsJsonArray("tag_modifiers") : new JsonArray();
            for (int index = 0; index < modifiers.size(); index++) {
                int position = index;
                var modifier = modifiers.get(index).getAsJsonObject();
                var type = modifier.get("type").getAsString();
                if (type.equals("ars_additions:remove_tag")) {
                    var tags = modifier.has("strip_tags") ? modifier.getAsJsonArray("strip_tags") : new JsonArray();
                    if (tags.isEmpty()) content.addChild(sectionTitle("移除标签（模组默认规则）"));
                    for (int tagIndex = 0; tagIndex < tags.size(); tagIndex++) {
                        int tag = tagIndex;
                        content.addChild(WorkbenchTheme.button("保留原标签：" + tags.get(tag).getAsString(), () -> {
                            tags.remove(tag); if (tags.isEmpty()) modifiers.remove(position); reloadProperties();
                        }));
                    }
                } else content.addChild(sectionTitle(type.equals("ars_additions:remove_guaranteed_drops") ? "移除必定掉落物" : type));
                content.addChild(WorkbenchTheme.button("移除此生成修饰", () -> { modifiers.remove(position); reloadProperties(); }));
            }
            content.addChildren(WorkbenchTheme.button("移除必定掉落物", () -> {
                modifiers.add(json("{\"type\":\"ars_additions:remove_guaranteed_drops\"}")); json.add("tag_modifiers", modifiers); reloadProperties();
            }), WorkbenchTheme.button("清除捕获时物品栏", () -> {
                modifiers.add(json("{\"type\":\"ars_additions:remove_tag\",\"strip_tags\":[\"Inventory\",\"Items\"]}"));
                json.add("tag_modifiers", modifiers); reloadProperties();
            }));
        }

        private void refresh() { selectRecipe(); navigationView.loadCanvas(); }
    }
}
