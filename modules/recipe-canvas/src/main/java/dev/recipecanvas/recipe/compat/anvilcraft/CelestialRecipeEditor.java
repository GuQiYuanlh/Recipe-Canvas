package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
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
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_celestial_workstations", modID = "anvilcraft")
public final class CelestialRecipeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation PLANET = ResourceLocation.parse("anvilcraft:special_celestial_body");
    private static final ResourceLocation RESOURCE = ResourceLocation.parse("anvilcraft:planet_resource");
    private static final ResourceLocation TEMPLE = ResourceLocation.parse("anvilcraft:temple_demand");
    private static final ResourceLocation REFORMER = ResourceLocation.parse("anvilcraft_pigsplus:celestial_reformer");
    private static final List<String> TEMPERATURES = List.of("freezing", "cold", "mild", "hot", "scorched");
    private static final List<String> COVERAGE = List.of("none", "low", "medium", "high");
    private static final List<String> RESOURCES = List.of("mineral", "fluid", "giant_item", "giant_fluid", "biological", "offering", "wasteland");
    private static final List<String> MODIFICATIONS = List.of("add_atmosphere", "add_biological_resources", "add_civilization",
            "decrease_liquid_coverage", "decrease_temperature", "increase_temperature", "increase_ocean_coverage", "fast_rotation",
            "slow_rotation", "special_celestial_body", "strengthen_magnetic_field", "weaken_magnetic_field", "wasteland", "void_wasteland");
    private static final List<String> REQUIREMENTS = List.of("planetary_reformer", "star_reformer", "rocky_planet", "has_atmosphere", "no_atmosphere",
            "has_liquid", "has_biological_resources", "has_civilization", "rotation_speed", "magnetic_field", "temperature_range",
            "liquid_coverage_range", "ocean_liquid");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(PLANET, "特殊天体锻造", "anvilcraft:celestial_forging_anvil");
        register(RESOURCE, "行星资源规则", "anvilcraft:celestial_map");
        register(TEMPLE, "神庙供品与惩罚", "anvilcraft:celestial_map");
        if (net.neoforged.fml.ModList.get().isLoaded("anvilcraft_pigsplus"))
            register(REFORMER, "天体重塑", "anvilcraft_pigsplus:celestial_reformer_component");
    }

    private void register(ResourceLocation type, String name, String icon) {
        registerCategory(RecipeEditorCategory.of(type, name, type.getNamespace(), type, ResourceLocation.parse(icon)));
        registerEditorType(RecipeEditorType.of(type, type, name, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && List.of(PLANET, RESOURCE, TEMPLE, REFORMER)
                .contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var encoded = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(encoded)));
    }

    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }
    private static String text(JsonObject owner, String key, String fallback) { return owner.has(key) ? owner.get(key).getAsString() : fallback; }
    private static JsonArray array(JsonObject owner, String key) { return owner.has(key) ? owner.getAsJsonArray(key) : new JsonArray(); }
    private static String pigs(String path) { return "anvilcraft_pigsplus:" + path; }
    private static String resourceKey(String category) { return category.startsWith("giant_") ? "giant" : category; }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var document = json(switch (type.getPath()) {
                case "special_celestial_body" -> """
                        {"name":"flesh_planet","model":"planet_flesh","time":40,"space":10,"mass":9,"energy":17,
                         "magnetic_field":2,"rotation_speed":2,"axial_tilt":22,"seed_items":["anvilcraft:rotten_flesh_block"],"resources":{}}
                        """;
                case "planet_resource" -> "{\"category\":\"mineral\",\"mineral\":{}}";
                case "temple_demand" -> "{\"category\":\"blessing\",\"entries\":[{\"id\":\"minecraft:bread\",\"count\":64}]}";
                case "celestial_reformer" -> """
                        {"items":[{"item":"anvilcraft:sugar_block","count":640}],"modification":{"modification":"anvilcraft_pigsplus:fast_rotation"},
                         "requirements":[{"requirement":"anvilcraft_pigsplus:planetary_reformer"},{"requirement":"anvilcraft_pigsplus:rotation_speed","max":3}]}
                        """;
                default -> throw new IllegalArgumentException(type.toString());
            });
            document.addProperty("type", type.toString());
            document(document);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(270).gapAll(4).paddingAll(5));
        private final List<Consumer<UIElement>> details = new ArrayList<>();

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
        @Override public UIElement createCanvas() { return body.setId("anvilcraft_" + entry.getType().getPath() + "_canvas"); }
        @Override public void save() {}

        @Override public void load() {
            body.clearAllChildren();
            details.clear();
            var document = getData().document();
            if (entry.isType(PLANET)) {
                seeds(document);
                var resources = document.has("resources") ? document.getAsJsonObject("resources") : new JsonObject();
                section("矿产", () -> weighted(body, resources, "minerals", false, false));
                section("液体", () -> weighted(body, resources, "fluids", true, false));
                section("生物产物", () -> weighted(body, resources, "biological_items", false, false));
                section("生物流体", () -> weighted(body, resources, "biological_fluids", true, false));
                section("贡品", () -> weighted(body, resources, "offerings", false, false));
                section("神庙赐福", () -> countedItems(body, resources, "temple_blessings", "id"));
                section("神庙惩罚", () -> countedItems(body, resources, "temple_punishments", "id"));
                document.add("resources", resources);
            } else if (entry.isType(RESOURCE)) {
                var category = document.get("category").getAsString();
                var key = resourceKey(category);
                var data = document.has(key) ? document.getAsJsonObject(key) : new JsonObject();
                switch (category) {
                    case "mineral" -> body.addChild(canvasForm("mineral", "矿物来源", content -> content.addChildren(
                            tag(data, "矿物来源", "source_tag", "c:raw_materials"), tag(data, "排除矿物", "denylist_tag", "anvilcraft:non_planetary_minerals"))));
                    case "fluid" -> body.addChild(canvasForm("output_fluid", "产出流体", content ->
                            content.addChild(fluid(data, "产出流体", "output_fluid", "minecraft:water"))));
                    case "biological" -> {
                        body.addChild(canvasForm("biology", "生物资源", content -> content.addChildren(
                                entityTag(data, "陆生生物来源", "land_entity_tag", "anvilcraft:planetary_land_animals"),
                                entityTag(data, "水生生物来源", "aquatic_entity_tag", "anvilcraft:planetary_aquatic_animals"),
                                tag(data, "排除生物掉落物", "drop_denylist_tag", "anvilcraft:non_planetary_mob_drops"))));
                        section("温带额外流体", () -> weighted(body, data, "mild_extra_fluids", true, true));
                    }
                    default -> section("加权产物", () -> weighted(body, data, "entries", category.equals("giant_fluid"), true));
                }
                document.add(key, data);
            } else if (entry.isType(TEMPLE)) {
                section("神庙需求", () -> countedItems(body, document, "entries", "id"));
            } else {
                section("物品消耗", () -> countedItems(body, document, "items", "item"));
                section("流体消耗", () -> fluidCosts(document));
                section("激光要求", () -> laserCosts(document));
                body.addChild(canvasForm("modification", "重塑效果", content -> modification(content, document)));
                section("适用条件", () -> requirements(document));
            }
        }

        private void seeds(JsonObject document) {
            var seeds = array(document, "seed_items");
            var slots = row();
            for (int index = 0; index < seeds.size(); index++) {
                int position = index;
                var current = seeds.get(index).getAsString();
                slots.addChild(itemSlot("锻造种子", current, value -> seeds.set(position, new JsonPrimitive(value)), content ->
                        content.addChild(remove("移除此种子", seeds, position))));
            }
            body.addChildren(sectionTitle("锻造种子"), slots, canvasAction("add_seed", "添加种子物品", () -> {
                seeds.add("minecraft:iron_block"); document.add("seed_items", seeds); refresh();
            }));
        }

        private void weighted(UIElement target, JsonObject owner, String key, boolean fluid, boolean grouped) {
            weighted(target, owner, key, key, fluid, grouped);
        }

        private void weighted(UIElement target, JsonObject owner, String key, String path, boolean fluid, boolean grouped) {
            var entries = array(owner, key);
            for (int index = 0; index < entries.size(); index++) {
                int position = index;
                var item = entries.get(index).getAsJsonObject();
                var rowKey = path + "_" + index;
                if (grouped && item.has("choices")) {
                    target.addChild(canvasForm(rowKey, "二级加权组", content -> content.addChildren(
                            number(item, "组权重", "weight", 1, 1), remove("移除组合", entries, position))));
                    weighted(target, item, "choices", rowKey + "_choices", fluid, false);
                } else if (fluid) {
                    target.addChild(canvasForm(rowKey, "加权流体 " + (index + 1), content -> content.addChildren(
                            fluid(item, "加权流体", "id", "minecraft:water"), number(item, "权重", "weight", 1, 1),
                            remove("移除流体", entries, position))));
                } else {
                    var title = "加权物品";
                    target.addChild(itemSlot(title, item.get("id").getAsString(), value -> item.addProperty("id", value), content ->
                            content.addChildren(number(item, "权重", "weight", 1, 1), remove("移除物品", entries, position))));
                }
            }
            target.addChild(canvasAction(path + "_add", fluid ? "添加流体产物" : "添加物品产物", () -> {
                var next = new JsonObject();
                next.addProperty("id", fluid ? "minecraft:water" : "minecraft:iron_ingot");
                next.addProperty("weight", 1);
                entries.add(next); owner.add(key, entries); refresh();
            }));
            if (grouped) target.addChild(canvasAction(path + "_add_group", "添加加权组", () -> {
                var child = new JsonObject();
                child.addProperty("id", fluid ? "minecraft:water" : "minecraft:iron_ingot");
                child.addProperty("weight", 1);
                var choices = new JsonArray();
                choices.add(child);
                var group = new JsonObject();
                group.addProperty("weight", 1);
                group.add("choices", choices);
                entries.add(group); owner.add(key, entries); refresh();
            }));
        }

        private void countedItems(UIElement target, JsonObject owner, String key, String itemKey) {
            var items = array(owner, key);
            for (int index = 0; index < items.size(); index++) {
                int position = index;
                var item = items.get(index).getAsJsonObject();
                target.addChild(itemSlot("需求物品", item.get(itemKey).getAsString(), value -> item.addProperty(itemKey, value), content ->
                        content.addChildren(number(item, "物品数量", "count", 1, 1), remove("移除此物品", items, position))));
            }
            target.addChild(canvasAction(key + "_add", "添加所需物品", () -> {
                var next = new JsonObject();
                next.addProperty(itemKey, "minecraft:iron_ingot");
                next.addProperty("count", 1);
                items.add(next); owner.add(key, items); refresh();
            }));
        }

        private void fluidCosts(JsonObject owner) {
            var fluids = array(owner, "fluids");
            for (int index = 0; index < fluids.size(); index++) {
                int position = index;
                var rule = fluids.get(index).getAsJsonObject();
                body.addChild(canvasForm("fluid_cost_" + index, "消耗流体 " + (index + 1), content -> content.addChildren(
                        fluid(rule, "消耗流体", "fluid", "minecraft:water"),
                        number(rule, "流体用量 (mB)", "amount", 1000, 1), remove("移除流体消耗", fluids, position))));
            }
            body.addChild(canvasAction("add_fluid_cost", "添加流体消耗", () -> {
                fluids.add(json("{\"fluid\":\"minecraft:water\",\"amount\":1000}")); owner.add("fluids", fluids); refresh();
            }));
        }

        private void laserCosts(JsonObject owner) {
            var lasers = array(owner, "lasers");
            for (int index = 0; index < lasers.size(); index++) {
                int position = index;
                var rule = lasers.get(index).getAsJsonObject();
                body.addChild(canvasForm("laser_" + index, "激光要求 " + (index + 1), content -> content.addChildren(
                        choice(rule, "激光类型", "type", List.of("normal", "gamma", "any"), "any"),
                        number(rule, "最低激光等级", "level", 1, 1), remove("移除激光要求", lasers, position))));
            }
            body.addChild(canvasAction("add_laser", "添加激光要求", () -> {
                lasers.add(json("{\"type\":\"any\",\"level\":1}")); owner.add("lasers", lasers); refresh();
            }));
        }

        private void modification(UIElement content, JsonObject owner) {
            var rule = owner.getAsJsonObject("modification");
            var current = rule.get("modification").getAsString();
            var values = MODIFICATIONS.stream().map(CelestialRecipeEditor::pigs).toList();
            content.addChild(selector("应用效果", include(values, current), current, Canvas::ruleName, value -> {
                var next = new JsonObject();
                next.addProperty("modification", value);
                if (value.equals(pigs("increase_ocean_coverage"))) next.addProperty("ocean_fluid", "minecraft:water");
                if (value.equals(pigs("special_celestial_body"))) next.addProperty("recipe", "anvilcraft:special_celestial_body/flesh_planet");
                owner.add("modification", next); refresh();
            }));
            if (current.equals(pigs("increase_ocean_coverage"))) content.addChild(fluid(rule, "扩张的海洋流体", "ocean_fluid", "minecraft:water"));
            if (current.equals(pigs("special_celestial_body"))) {
                var selected = ResourceLocation.parse(rule.get("recipe").getAsString());
                var candidates = new TreeSet<ResourceLocation>();
                candidates.add(selected);
                var level = Minecraft.getInstance().level;
                if (level != null) level.getRecipeManager().getRecipes().stream().filter(holder -> PLANET.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())))
                        .map(RecipeHolder::id).forEach(candidates::add);
                content.addChild(RecipeSearchComponents.catalog("转换成的天体", () -> selected, value -> rule.addProperty("recipe", value.toString()),
                        () -> {}, List.copyOf(candidates), value -> Component.literal(value.toString()), selected));
            }
        }

        private void requirements(JsonObject owner) {
            var requirements = array(owner, "requirements");
            var values = REQUIREMENTS.stream().map(CelestialRecipeEditor::pigs).toList();
            for (int index = 0; index < requirements.size(); index++) {
                int position = index;
                var rule = requirements.get(index).getAsJsonObject();
                var current = rule.get("requirement").getAsString();
                body.addChild(canvasForm("requirement_" + index, "适用条件 " + (index + 1), content -> {
                    content.addChild(selector("约束", include(values, current), current, Canvas::ruleName, value -> {
                        var next = new JsonObject();
                        next.addProperty("requirement", value);
                        if (value.equals(pigs("ocean_liquid"))) next.addProperty("fluid", "minecraft:water");
                        requirements.set(position, next); refresh();
                    }));
                    switch (ResourceLocation.parse(current).getPath()) {
                        case "rotation_speed", "magnetic_field" -> content.addChildren(number(rule, "最小等级", "min", 0, -1), number(rule, "最大等级", "max", 4, -1));
                        case "temperature_range" -> content.addChildren(choice(rule, "最低温度", "min", TEMPERATURES, "freezing"), choice(rule, "最高温度", "max", TEMPERATURES, "scorched"));
                        case "liquid_coverage_range" -> content.addChildren(choice(rule, "最低海洋覆盖", "min", COVERAGE, "none"), choice(rule, "最高海洋覆盖", "max", COVERAGE, "high"));
                        case "ocean_liquid" -> content.addChild(fluid(rule, "原有海洋流体", "fluid", "minecraft:water"));
                    }
                    content.addChild(remove("移除适用条件", requirements, position));
                }));
            }
            body.addChild(canvasAction("add_requirement", "添加适用条件", () -> {
                requirements.add(json("{\"requirement\":\"anvilcraft_pigsplus:planetary_reformer\"}")); owner.add("requirements", requirements); refresh();
            }));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var document = getData().document();
            if (entry.isType(TEMPLE)) {
                content.addChild(choice(document, "神庙需求类别", "category", List.of("blessing", "punishment"), "blessing"));
            } else if (entry.isType(RESOURCE)) {
                var category = document.get("category").getAsString();
                var data = document.getAsJsonObject(resourceKey(category));
                content.addChild(selector("资源生成类别", RESOURCES, category, Canvas::ruleName, value -> {
                    document.remove(resourceKey(category));
                    document.addProperty("category", value);
                    document.add(resourceKey(value), value.equals("fluid") ? json("{\"output_fluid\":\"minecraft:water\"}")
                            : value.startsWith("giant_") ? json("{\"pressure_type\":\"ice\",\"entries\":[]}") : new JsonObject());
                    refresh();
                }));
                switch (category) {
                    case "mineral" -> content.addChild(number(data, "质量采样步长", "step", 10, 1));
                    case "fluid" -> content.addChildren(choice(data, "天体类别", "planet_type", List.of("rocky_planet", "gas_giant"), "rocky_planet"),
                            choice(data, "适用温度（空值不限）", "temperature", java.util.stream.Stream.concat(java.util.stream.Stream.of(""), TEMPERATURES.stream()).toList(), ""),
                            choice(data, "最低海洋覆盖", "liquid_min", COVERAGE, "low"));
                    case "giant_item", "giant_fluid" -> content.addChild(choice(data, "巨行星压力类型", "pressure_type", List.of("gas", "ice"), "ice"));
                    case "biological" -> {
                        var life = data.has("life_chances") ? data.getAsJsonObject("life_chances") : new JsonObject();
                        content.addChildren(lifeChance(data, life, "寒冷生命概率 (%)", "cold", 5), lifeChance(data, life, "温和生命概率 (%)", "mild", 10),
                                lifeChance(data, life, "炎热生命概率 (%)", "hot", 5));
                    }
                }
            } else if (entry.isType(PLANET)) {
                content.addChildren(textField("名称或翻译键", text(document, "name", ""), value -> document.addProperty("name", value)),
                        textField("模型引用", text(document, "model", ""), value -> document.addProperty("model", value)),
                        toggle(document, "使用自定义模型", "needs_custom_model", false), toggle(document, "允许破碎", "can_be_shattered", true),
                        toggle(document, "从巨石生成中排除", "exclude_from_monolith", false),
                        number(document, "时间刻度", "time", 40, 0), number(document, "空间刻度", "space", 10, 0),
                        number(document, "质量刻度", "mass", 9, 0), number(document, "能量刻度", "energy", 17, 0),
                        number(document, "磁场等级", "magnetic_field", 2, -1), number(document, "自转等级", "rotation_speed", 2, 0),
                        floatField("自转轴倾角", document.get("axial_tilt").getAsFloat(), -180, 180, value -> document.addProperty("axial_tilt", value)),
                        choice(document, "液体覆盖", "liquid_coverage", COVERAGE, "none"),
                        toggle(document, "存在大气", "has_atmosphere", document.has("atmosphere")),
                        switchField("设定大气颜色", document.has("atmosphere"), enabled -> {
                            if (enabled) document.addProperty("atmosphere", "#FFFFFFFF"); else document.remove("atmosphere"); reloadProperties();
                        }));
                if (document.has("atmosphere")) {
                    int color = net.minecraft.util.ColorRGBA.CODEC.parse(JsonOps.INSTANCE, document.get("atmosphere")).getOrThrow().rgba();
                    content.addChild(new ColorConfigurator("大气颜色", () -> color, value ->
                            document.add("atmosphere", net.minecraft.util.ColorRGBA.CODEC.encodeStart(JsonOps.INSTANCE, new net.minecraft.util.ColorRGBA(value)).getOrThrow()), color, true));
                }
                if (document.has("landing") || document.has("travel")) content.addChild(sectionTitle("原生着陆与返程规则随配方保留"));
            }
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0 || index >= details.size()) return false;
            details.get(index).accept(content);
            return true;
        }

        private UIElement itemSlot(String title, String key, Consumer<String> write, Consumer<UIElement> properties) {
            var index = details.size();
            var stack = BuiltInRegistries.ITEM.get(ResourceLocation.parse(key)).getDefaultInstance();
            Consumer<ItemStack> change = value -> {
                if (!value.isEmpty()) { write.accept(BuiltInRegistries.ITEM.getKey(value.getItem()).toString()); refresh(); }
            };
            details.add(content -> {
                content.addChild(PropertiesView.removeCountConfig(PropertiesView.createItemStackConfigurator(title, () -> stack, change)));
                properties.accept(content);
            });
            var slot = createEditorSlot(SLOT_SIZE).setItem(stack, false);
            slot.style(style -> style.tooltips(Component.literal(title)));
            bindSlotSelection(slot, SlotSelection.ingredient(index));
            return slot;
        }

        private void section(String title, Runnable populate) {
            body.addChild(sectionTitle(title));
            populate.run();
        }

        private static UIElement row() {
            return RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        }

        private UIElement remove(String title, JsonArray rows, int index) {
            return WorkbenchTheme.button(title, () -> { rows.remove(index); selectRecipe(); refresh(); });
        }

        private static UIElement number(JsonObject owner, String title, String key, int fallback, int min) {
            return intField(title, owner.has(key) ? owner.get(key).getAsInt() : fallback, min, Integer.MAX_VALUE, value -> owner.addProperty(key, value));
        }

        private static UIElement toggle(JsonObject owner, String title, String key, boolean fallback) {
            return switchField(title, owner.has(key) ? owner.get(key).getAsBoolean() : fallback, value -> owner.addProperty(key, value));
        }

        private static UIElement lifeChance(JsonObject parent, JsonObject life, String title, String key, int fallback) {
            return intField(title, life.has(key) ? life.get(key).getAsInt() : fallback, 0, 100, value -> {
                life.addProperty(key, value); parent.add("life_chances", life);
            });
        }

        private static UIElement choice(JsonObject owner, String title, String key, List<String> choices, String fallback) {
            var current = text(owner, key, fallback);
            return selector(title, include(choices, current), current, Canvas::ruleName, value -> owner.addProperty(key, value));
        }

        private static List<String> include(List<String> options, String current) {
            if (options.contains(current)) return options;
            var expanded = new ArrayList<>(options);
            expanded.add(current);
            return expanded;
        }

        private static Component ruleName(String id) {
            var name = id.indexOf(':') < 0 ? id : id.substring(id.indexOf(':') + 1);
            return Component.literal(switch (name) {
                case "" -> "不限";
                case "mineral" -> "矿产";
                case "fluid" -> "地表流体";
                case "giant_item" -> "巨行星物品";
                case "giant_fluid" -> "巨行星流体";
                case "biological" -> "生物资源";
                case "offering" -> "供品";
                case "blessing" -> "赐福";
                case "punishment" -> "惩罚";
                case "wasteland" -> "废土";
                case "freezing" -> "冰冻";
                case "cold" -> "寒冷";
                case "mild" -> "温和";
                case "hot" -> "炎热";
                case "scorched" -> "灼热";
                case "none" -> "无";
                case "low" -> "低";
                case "medium" -> "中";
                case "high" -> "高";
                default -> id;
            });
        }

        private static UIElement fluid(JsonObject owner, String title, String key, String fallback) {
            return RecipeSearchComponents.fluid(title, () -> ResourceLocation.parse(text(owner, key, fallback)),
                    value -> owner.addProperty(key, value.toString()), () -> {}, Fluids.WATER);
        }

        private static UIElement tag(JsonObject owner, String title, String key, String fallback) {
            return new UIElement().addChildren(sectionTitle(title), PropertiesView.createItemTagConfigurator(ResourceLocation.parse(text(owner, key, fallback)),
                    value -> owner.addProperty(key, value.location().toString())));
        }

        private static UIElement entityTag(JsonObject owner, String title, String key, String fallback) {
            Supplier<ResourceLocation> current = () -> ResourceLocation.parse(text(owner, key, fallback));
            return RecipeSearchComponents.entityTag(title, current, value -> owner.addProperty(key, value.toString()), () -> {});
        }

        private void refresh() { load(); reloadProperties(); }
    }
}
