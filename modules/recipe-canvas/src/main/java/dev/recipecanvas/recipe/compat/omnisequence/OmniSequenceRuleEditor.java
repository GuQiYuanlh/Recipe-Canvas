package dev.recipecanvas.recipe.compat.omnisequence;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeEditorTypes.id;

@LDLRegister(registry = RecipeAdapter.ID, name = "omnisequence_rules", modID = OmniSequenceRecipeEditorTypes.MOD_ID)
public final class OmniSequenceRuleEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation LOCK = id("recipe_lock");
    private static final ResourceLocation UPGRADE = id("star_orrery_upgrade");
    private static final ResourceLocation ORRERY = id("star_computation_engine_core");
    private static final List<String> LOGIC = List.of("all", "any", "at_least");
    private static final List<String> CONDITIONS = List.of("anchors", "machines", "research", "nodes", "ftb_quests", "all", "any", "at_least");
    private static final List<String> ANCHORS = List.of("reference", "quantum", "terminal");
    private static final List<String> NODES = List.of("foundation", "material", "quantum", "terminal", "transfinite");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(LOCK, "配方研究锁");
        register(UPGRADE, "天体仪升级");
    }

    private void register(ResourceLocation type, String name) {
        registerCategory(RecipeEditorCategory.of(type, name, type.getNamespace(), type, ORRERY));
        registerEditorType(RecipeEditorType.of(type, type, name, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = OmniSequenceRecipeFactory.type(holder.value());
        return LOCK.equals(type) || UPGRADE.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = OmniSequenceRecipeFactory.type(holder.value());
        var json = com.google.gson.JsonParser.parseString(OmniSequenceRecipeFactory.encode(holder.value(), provider)).getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    private static JsonArray array(JsonObject object, String key) {
        if (!object.has(key)) object.add(key, new JsonArray());
        return object.getAsJsonArray(key);
    }

    private static String text(JsonObject object, String key, String fallback) {
        return object.has(key) ? object.get(key).getAsString() : fallback;
    }

    private static int count(JsonObject object, String key, int fallback) {
        return object.has(key) ? object.get(key).getAsInt() : fallback;
    }

    private static boolean flag(JsonObject object, String key, boolean fallback) {
        return object.has(key) ? object.get(key).getAsBoolean() : fallback;
    }

    private static JsonObject target(String id, int amount) {
        var target = new JsonObject();
        target.addProperty("id", id);
        if (amount != 1) target.addProperty("count", amount);
        return target;
    }

    private static JsonObject condition(String type) {
        var node = new JsonObject();
        node.addProperty("type", type);
        if (LOGIC.contains(type)) array(node, "children").add(condition("anchors"));
        else array(node, "targets").add(target(switch (type) {
            case "machines" -> ORRERY.toString();
            case "research" -> id("research/ae_foundation").toString();
            case "nodes" -> "material";
            case "ftb_quests" -> "1";
            default -> "reference";
        }, 1));
        return node;
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (LOCK.equals(type)) {
                array(json, "requires").add(id("material").toString());
                var selector = new JsonObject();
                array(selector, "recipe_ids").add(id("molecular_manipulator").toString());
                json.add("match", selector);
            } else {
                json.addProperty("level", 4);
                json.addProperty("energy", 0);
                json.addProperty("ae_per_tick", 1);
                json.addProperty("auto_build", true);
                var anchors = condition("anchors");
                var requirements = array(anchors, "targets");
                requirements.set(0, target("reference", 96));
                requirements.add(target("quantum", 48));
                json.add("conditions", anchors);
            }
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement rules = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(4));
        private int rulesVersion;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            return RecipeEditorUi.column().setId("omnisequence_" + entry.getType().getPath() + "_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(400).minWidth(0).paddingAll(8)).addChild(rules);
        }

        @Override public void load() { refreshRules(); }
        @Override public void save() {}

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (entry.isType(LOCK)) {
                content.addChild(selector("前置要求", List.of("all", "any"), text(json, "mode", "all"), Canvas::caption,
                        mode -> json.addProperty("mode", mode)));
                return;
            }
            content.addChildren(intField("升级等级", count(json, "level", 4), 4, 9, level -> json.addProperty("level", level)),
                    field("校准能量 (AE)", RecipeEditorUi.doubleField(json.get("energy").getAsDouble(), 0, Double.MAX_VALUE,
                            energy -> json.addProperty("energy", energy))),
                    field("抽取速率 (AE/t)", RecipeEditorUi.doubleField(json.get("ae_per_tick").getAsDouble(), Double.MIN_VALUE, Double.MAX_VALUE,
                            rate -> json.addProperty("ae_per_tick", rate))),
                    switchField("自动搭建星环", flag(json, "auto_build", false), enabled -> json.addProperty("auto_build", enabled)));
        }

        private void refreshRules() {
            rulesVersion++;
            var json = getData().document();
            rules.clearAllChildren();
            if (entry.isType(LOCK)) {
                buildLock(json);
            } else {
                rules.addChild(node(json.getAsJsonObject("conditions"), changed -> json.add("conditions", changed), null, 0));
            }
        }

        private void buildLock(JsonObject json) {
            var matches = json.getAsJsonObject("match");
            Supplier<List<String>> recipeIds = () -> recipes(holder -> true);
            strings(rules, json, "requires", "所需星算研究", () -> {
                var research = new ArrayList<>(NODES.stream().map(name -> id(name).toString()).toList());
                research.addAll(recipes(holder -> id("star_research").equals(OmniSequenceRecipeFactory.type(holder.value()))));
                return research;
            }, id("material").toString());
            strings(rules, matches, "recipe_ids", "目标配方", recipeIds, id("molecular_manipulator").toString());
            strings(rules, matches, "recipe_types", "目标配方类型",
                    () -> BuiltInRegistries.RECIPE_TYPE.keySet().stream().map(ResourceLocation::toString).sorted().toList(), "minecraft:crafting");
            strings(rules, matches, "namespaces", "目标命名空间", () -> recipeIds.get().stream()
                    .map(value -> ResourceLocation.parse(value).getNamespace()).distinct().sorted().toList(), "minecraft");
            strings(rules, matches, "exclude_ids", "排除配方", recipeIds, id("molecular_manipulator").toString());
            strings(rules, matches, "recipe_id_regex", "配方 ID 表达式", List::of, "^minecraft:.*$");
        }

        private void strings(UIElement content, JsonObject owner, String key, String title, Supplier<List<String>> options, String initial) {
            var entries = owner.has(key) ? owner.getAsJsonArray(key) : new JsonArray();
            int version = rulesVersion;
            content.addChild(sectionTitle(title));
            for (int index = 0; index < entries.size(); index++) {
                int position = index;
                var current = entries.get(index).getAsString();
                Consumer<String> update = value -> {
                    if (version == rulesVersion) entries.set(position, new JsonPrimitive(value));
                };
                var input = key.equals("recipe_id_regex") ? RecipeEditorUi.textField(current, update) : picker(title, options, current, update);
                content.addChild(row(input, WorkbenchTheme.button("移除", () -> {
                    if (version != rulesVersion) return;
                    entries.remove(position);
                    if (entries.isEmpty()) owner.remove(key);
                    refreshRules();
                }).setId("omnisequence_remove_" + key)));
            }
            content.addChild(WorkbenchTheme.button("添加" + title, () -> {
                if (version != rulesVersion) return;
                entries.add(initial);
                owner.add(key, entries);
                refreshRules();
            }));
        }

        private UIElement node(JsonObject node, Consumer<JsonObject> replace, Runnable remove, int depth) {
            int version = rulesVersion;
            var type = text(node, "type", "anchors");
            boolean group = LOGIC.contains(type);
            var panel = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3).paddingLeft(depth == 0 ? 0 : 9));
            var typePicker = RecipeEditorUi.selector(CONDITIONS, type, Canvas::caption, value -> {
                if (version != rulesVersion) return;
                var replacement = condition(value);
                if (node.has("title")) replacement.add("title", node.get("title"));
                replace.accept(replacement);
                refreshRules();
            });
            panel.addChild(row(typePicker, remove == null ? null : WorkbenchTheme.button("移除", remove)));
            panel.addChild(textField("条件标题", text(node, "title", ""), value -> node.addProperty("title", value)));
            var children = node.getAsJsonArray(group ? "children" : "targets");
            if (!group) panel.addChild(selector("目标匹配", LOGIC, text(node, "match", "all"), Canvas::caption, value -> {
                if (version != rulesVersion) return;
                node.addProperty("match", value);
                refreshRules();
            }));
            if ((group ? type : text(node, "match", "all")).equals("at_least")) {
                panel.addChild(intField("最少通过项数", count(node, "required", 1), 1, Math.max(1, children.size()),
                        value -> node.addProperty("required", value)));
            }
            if (type.equals("machines")) panel.addChild(switchField("要求机器成型", flag(node, "formed", true), value -> node.addProperty("formed", value)));
            if (type.equals("research")) panel.addChild(switchField("要求同一构筑井", flag(node, "same_machine", true), value -> node.addProperty("same_machine", value)));
            for (int index = 0; index < children.size(); index++) {
                int position = index;
                Runnable removeChild = children.size() <= 1 ? null : () -> {
                    if (version != rulesVersion) return;
                    children.remove(position);
                    if (count(node, "required", 1) > children.size()) node.addProperty("required", children.size());
                    refreshRules();
                };
                var child = children.get(index).getAsJsonObject();
                panel.addChild(group ? node(child, replacement -> children.set(position, replacement), removeChild, depth + 1)
                        : targetEditor(type, child, removeChild));
            }
            panel.addChild(WorkbenchTheme.button(group ? "添加子条件" : "添加目标", () -> {
                if (version != rulesVersion) return;
                children.add(group ? condition("anchors") : condition(type).getAsJsonArray("targets").get(0));
                refreshRules();
            }));
            return panel;
        }

        private UIElement targetEditor(String type, JsonObject target, Runnable remove) {
            var panel = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(3).paddingLeft(9));
            var id = text(target, "id", "");
            int version = rulesVersion;
            Consumer<String> update = value -> {
                if (version == rulesVersion) target.addProperty("id", value);
            };
            UIElement input = switch (type) {
                case "anchors" -> selector("星位锚", ANCHORS, id, Canvas::caption, update);
                case "nodes" -> selector("星算节点", NODES, id, Canvas::caption, update);
                case "machines" -> machine(id, update);
                case "research" -> field("构筑井研究", picker("构筑井研究",
                        () -> recipes(holder -> id("matter_research").equals(OmniSequenceRecipeFactory.type(holder.value()))), id, update));
                case "ftb_quests" -> textField("任务或子任务 ID（十六进制）", id, update);
                default -> throw new IllegalArgumentException(type);
            };
            panel.addChild(row(input, remove == null ? null : WorkbenchTheme.button("移除", remove)));
            if (!type.equals("nodes") && !type.equals("ftb_quests")) panel.addChild(intField("所需数量", count(target, "count", 1), 1, Integer.MAX_VALUE,
                    value -> target.addProperty("count", value)));
            panel.addChild(textField("目标标题", text(target, "title", ""), value -> target.addProperty("title", value)));
            return panel;
        }

        private UIElement machine(String id, Consumer<String> update) {
            var panel = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100));
            boolean tag = id.startsWith("#");
            panel.addChild(switchField("按机器方块标签匹配", tag, enabled -> {
                update.accept(enabled ? "#minecraft:mineable/pickaxe" : ORRERY.toString());
                refreshRules();
            }));
            if (tag) {
                panel.addChild(picker("机器方块标签",
                        () -> BuiltInRegistries.BLOCK.getTagNames().map(key -> "#" + key.location()).sorted().toList(), id, update));
            } else {
                panel.addChild(PropertiesView.createBlockConfigurator("机器控制器", () -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)),
                        block -> update.accept(BuiltInRegistries.BLOCK.getKey(block).toString())));
            }
            return panel;
        }

        private static UIElement row(UIElement input, UIElement action) {
            var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(4));
            row.addChild(input.layout(layout -> layout.flex(1).minWidth(0)));
            if (action != null) row.addChild(action.layout(layout -> layout.flexShrink(0)));
            return row;
        }

        private UIElement picker(String title, Supplier<List<String>> candidates, String current, Consumer<String> set) {
            int version = rulesVersion;
            return WorkbenchDialogs.entry(current, current, () -> {
                if (version != rulesVersion || rules.getModularUI() == null) return;
                var options = candidates.get();
                var dialog = WorkbenchDialogs.list(title);
                var body = WorkbenchDialogs.scrollForm(dialog);
                var list = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(2));
                Consumer<String> search = query -> {
                    list.clearAllChildren();
                    String term = query.strip().toLowerCase(java.util.Locale.ROOT);
                    var matches = options.stream().filter(value -> value.contains(term)).distinct().limit(41).toList();
                    for (var choice : matches.subList(0, Math.min(40, matches.size()))) {
                        var option = WorkbenchDialogs.entry(choice, choice, () -> {
                            dialog.close();
                            if (version != rulesVersion) return;
                            set.accept(choice);
                            refreshRules();
                        });
                        if (choice.equals(current)) option.addClass("selected");
                        list.addChild(option);
                    }
                    if (matches.isEmpty()) list.addChild(RecipeEditorUi.label(Component.literal("没有匹配项")));
                    if (matches.size() > 40) list.addChild(RecipeEditorUi.label(Component.literal("输入更精确的 ID 以缩小范围")));
                };
                var filter = RecipeEditorUi.textField("", search);
                filter.textFieldStyle(style -> style.placeholder(Component.literal("搜索 ID")));
                body.addChildren(filter, list);
                search.accept("");
                dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
                dialog.show(rules.getModularUI());
            });
        }

        private static List<String> recipes(Predicate<RecipeHolder<?>> predicate) {
            var minecraft = Minecraft.getInstance();
            var server = minecraft.getSingleplayerServer();
            var manager = server != null ? server.getRecipeManager() : minecraft.level == null ? null : minecraft.level.getRecipeManager();
            return manager == null ? List.of() : manager.getRecipes().stream().filter(predicate)
                    .map(holder -> holder.id().toString()).sorted().toList();
        }

        private static Component caption(String value) {
            return Component.literal(switch (value) {
                case "anchors" -> "星位锚";
                case "machines" -> "同网机器";
                case "research" -> "构筑井研究";
                case "nodes" -> "星算节点";
                case "ftb_quests" -> "FTB 任务";
                case "all" -> "全部满足";
                case "any" -> "任一满足";
                case "at_least" -> "满足指定项数";
                case "reference" -> "基准星位锚";
                case "quantum" -> "量子";
                case "terminal" -> "终末星位锚";
                default -> value;
            });
        }
    }
}
