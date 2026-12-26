package dev.recipecanvas.recipe.gui.editor;

import com.atir.molecularmanipulator.research.MatterResearchRecipe.Cost;
import com.atir.molecularmanipulator.research.ResearchDepth;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeFactory;
import dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchWorkspace;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.EnumMap;
import java.util.List;

import static dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeFactory.decode;
import static dev.recipecanvas.recipe.compat.omnisequence.OmniSequenceRecipeFactory.encode;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

final class OmniSequenceResearchEditor {
    private enum Page {
        BASIC("基本信息", "basic"), MATERIALS("阶段材料", "materials"), LINKS("前置与解锁", "links");

        final String label;
        final String id;
        Page(String label, String id) { this.label = label; this.id = id; }
    }

    private final RecipeEditor editor;
    private final RecipeProject project;
    private final RecipeEntry entry;
    private final OmniSequenceRecipeData data;
    private final RecipeResearchCatalog.Node origin;
    private final boolean star;
    private final boolean imported;
    final UIElement content = column().setId("workbench_research_editor");
    private final Label status = label(Component.empty());
    private final UIElement pages = column().layout(layout -> layout.widthPercent(100).flex(1).minHeight(0));
    private final EnumMap<Page, UIElement> views = new EnumMap<>(Page.class);
    private final EnumMap<Page, Button> tabs = new EnumMap<>(Page.class);
    private final UIElement stages = column().layout(layout -> layout.widthPercent(100).gapAll(3).flexShrink(0));
    private final UIElement detail = column().layout(layout -> layout.widthPercent(100).gapAll(5).flexShrink(0));
    private final UIElement inherited = column().layout(layout -> layout.widthPercent(100).gapAll(3));
    private JsonObject root;
    private JsonObject research;
    private JsonArray defaultDepths;
    private OmniSequenceResearchLinks links;
    private Page page;
    private int stage = -1;

    OmniSequenceResearchEditor(RecipeEditor editor, RecipeProject project, RecipeEntry entry, RecipeResearchCatalog.Node origin, boolean showLinks) {
        this(editor, project, entry, origin, showLinks ? Page.LINKS : Page.BASIC, -1);
    }

    private OmniSequenceResearchEditor(RecipeEditor editor, RecipeProject project, RecipeEntry entry, RecipeResearchCatalog.Node origin,
                                       Page initial, int stage) {
        this.editor = editor;
        this.project = project;
        this.entry = entry;
        this.origin = origin;
        data = entry.getData();
        star = entry.isType(RecipeResearchCatalog.STAR);
        imported = entry.isType(RecipeResearchCatalog.IMPORT);
        readDraft();
        if (!star) this.stage = Math.min(stage, depths().size() - 1);
        build(initial);
    }

    OmniSequenceResearchEditor afterUndo() {
        return new OmniSequenceResearchEditor(editor, project, project.getRecipeFile().getEntries().getFirst(), origin, page, stage);
    }

    boolean edits(RecipeEntry candidate) { return entry == candidate; }
    void openLinks() { checked(() -> select(Page.LINKS)); }
    String subject() { return Component.translatable(research.has("title") ? research.get("title").getAsString() : entry.getRecipeId().toString()).getString(); }

    private void readDraft() {
        root = JsonParser.parseString(data.getRecipeJson()).getAsJsonObject();
        research = imported ? root.getAsJsonObject("research") : root;
    }

    private void build(Page initial) {
        content.layout(layout -> layout.gapAll(4));
        var navigation = row().layout(layout -> layout.widthPercent(100).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        navigation.addChild(WorkbenchTheme.button("返回研究树", () -> checked(() -> {
            validatePage();
            editor.showResearchTree(entry);
        })).setId("workbench_research_editor_back").layout(layout -> layout.height(20)));
        for (var tab : Page.values()) {
            if (star && tab == Page.MATERIALS) continue;
            var button = WorkbenchTheme.button(tab.label, () -> checked(() -> select(tab)));
            button.setId("workbench_research_tab_" + tab.id);
            tabs.put(tab, button);
        }
        navigation.addChild(WorkbenchWorkspace.tabs(tabs.values().toArray(Button[]::new))
                .layout(layout -> layout.widthAuto().flex(1).minWidth(156).maxWidth(390)));
        status.textStyle(style -> style.textWrap(TextWrap.WRAP));
        status.setDisplay(false);
        content.addChildren(navigation, pages, status.layout(layout -> layout.widthPercent(100).flexShrink(0)));
        select(initial);
    }

    private void select(Page next) {
        if (page == next) return;
        validatePage();
        if (page == Page.LINKS) editor.cancelCatalogNavigation();
        if (!views.containsKey(next)) {
            UIElement view = switch (next) {
                case BASIC -> scroll(basic()).layout(layout -> layout.widthPercent(100));
                case MATERIALS -> row().layout(layout -> layout.widthPercent(100).flex(1).minHeight(0).gapAll(4))
                        .addChildren(scroll(stages).layout(layout -> layout.flexGrow(0).flexShrink(0).widthPercent(38).maxWidth(270)),
                                scroll(detail).layout(layout -> layout.widthAuto()));
                case LINKS -> scroll(relations()).layout(layout -> layout.widthPercent(100));
            };
            views.put(next, view);
            pages.addChild(view);
            if (next == Page.MATERIALS) refreshDetail();
        }
        page = next;
        views.forEach((key, view) -> view.setDisplay(key == next));
        tabs.forEach((key, button) -> {
            if (key == next) button.addClass("selected"); else button.removeClass("selected");
        });
        editor.applyWorkbenchTheme(content);
    }

    private static ScrollerView scroll(UIElement content) {
        var scroller = WorkbenchWorkspace.list(content);
        WorkbenchWorkspace.inspectorSurface(scroller);
        return scroller;
    }

    private void checked(Runnable action) {
        try {
            status.setDisplay(false);
            action.run();
        } catch (RuntimeException failure) {
            status.setText(Component.literal(java.util.Objects.toString(failure.getMessage(), failure.getClass().getSimpleName())));
            status.setDisplay(true);
        }
    }

    private void validatePage() {
        if (page != null) validateSlotNumbers(views.get(page));
    }

    void validate() {
        validatePage();
        if (links != null) links.validate();
        if (!star) {
            for (int i = 0; i < depths().size(); i++) {
                try { effective(i); }
                catch (ArithmeticException failure) {
                    throw new IllegalArgumentException("阶段 " + (i + 1) + " 的继承材料数量超过长整型上限", failure);
                }
            }
        }
        data.compile(entry.getType());
    }

    private UIElement relations() {
        var content = column().layout(layout -> layout.widthPercent(100).gapAll(5));
        var server = Minecraft.getInstance().getSingleplayerServer();
        var tree = RecipeResearchCatalog.read(editor, project,
                server == null ? List.of() : OmniSequenceGeneratedResearch.available(server));
        var node = RecipeResearchCatalog.forDraft(entry, origin);
        links = new OmniSequenceResearchLinks(editor, node, tree.stream()
                .filter(other -> other.graph().key().family().equals(node.graph().key().family())).toList(),
                entry, () -> { readDraft(); project.captureUndo(); });
        links.display(content);
        return content;
    }

    private UIElement basic() {
        var body = column().layout(layout -> layout.widthPercent(100).maxWidth(510).paddingAll(5).gapAll(5));
        body.addChild(fieldGroup("研究标题", textField(research.has("title") ? research.get("title").getAsString() : "",
                value -> { research.addProperty("title", value); persist(); }).setId("workbench_research_title")));
        if (star) {
            body.addChildren(fieldGroup("所需层级", intField(research.get("required_level").getAsInt(), 1, 9,
                            value -> { research.addProperty("required_level", value); persist(); })),
                    fieldGroup("信息消耗", longField(research.get("information_cost").getAsLong(), 0, Long.MAX_VALUE,
                            value -> { writeLong(research, "information_cost", value); persist(); })));
            return body;
        }
        researchFields(body);
        if (imported) {
            body.addChildren(sectionTitle("机器配方联动"),
                    label(Component.literal("接管所选机器和配方类型的现有配方，使其通过此研究解锁。"))
                            .textStyle(style -> style.textWrap(TextWrap.WRAP)),
                    fieldGroup("机器 ID", resourceLocationField(ResourceLocation.parse(root.get("machine").getAsString()),
                            value -> { root.addProperty("machine", value.toString()); persist(); })),
                    stringArray("配方类型", () -> root, "serializers", "minecraft:smelting"),
                    integer("联动加工耗时（刻）", () -> root, "processing_time", 400, 1),
                    energy("联动每刻 AE", () -> root),
                    mapping("输入映射", "inputs"), mapping("输出映射", "outputs"));
        }
        return body;
    }

    private void researchFields(UIElement body) {
        body.addChildren(integer("基础耗时（刻）", () -> research, "duration", 1200, 1),
                energy("研究每刻 AE", () -> research),
                integer("研究进度层级", () -> research, "stage", 1, 0),
                integer("树中排序", () -> research, "sort_order", 0, Integer.MIN_VALUE),
                stringArray("所需模组", () -> research, "required_mods", "ae2"));
    }

    private UIElement integer(String label, java.util.function.Supplier<JsonObject> owner, String key, int fallback, int min) {
        var object = owner.get();
        return fieldGroup(label, intField(object.has(key) ? object.get(key).getAsInt() : fallback, min, Integer.MAX_VALUE,
                value -> { owner.get().addProperty(key, value); persist(); }));
    }

    private UIElement energy(String label, java.util.function.Supplier<JsonObject> owner) {
        var object = owner.get();
        return fieldGroup(label, doubleField(object.has("ae_per_tick") ? object.get("ae_per_tick").getAsDouble() : 256,
                0, Double.MAX_VALUE, value -> { owner.get().addProperty("ae_per_tick", value); persist(); }));
    }

    private UIElement stringArray(String label, java.util.function.Supplier<JsonObject> owner, String key, String suggestion) {
        var button = WorkbenchTheme.button("编辑列表", () -> WorkbenchDialogs.text(editor, label,
                array(owner.get(), key).asList().stream().map(com.google.gson.JsonElement::getAsString)
                        .collect(java.util.stream.Collectors.joining("\n")), value -> {
                    var list = new JsonArray();
                    for (var line : value.lines().map(String::strip).filter(text -> !text.isEmpty()).toList()) {
                        if (key.equals("serializers") && !WorkbenchDialogs.validId(line)
                                || key.equals("required_mods") && !line.matches("[a-z][a-z0-9_]*"))
                            throw new IllegalArgumentException("无效的标识符 · " + line);
                        list.add(line);
                    }
                    owner.get().add(key, list);
                    persist();
                })).style(style -> style.tooltips(Component.literal("每行一个 ID，例如 " + suggestion)));
        return fieldGroup(label, button);
    }

    private Button mapping(String label, String key) {
        return WorkbenchTheme.button(label, () -> WorkbenchDialogs.text(editor, label,
                root.has(key) ? new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root.get(key)) : "", value -> {
                    var changed = root.deepCopy();
                    if (value.isBlank()) changed.remove(key);
                    else changed.add(key, JsonParser.parseString(value).getAsJsonObject());
                    OmniSequenceRecipeFactory.compile(entry.getType(), changed.toString());
                    if (changed.has(key)) root.add(key, changed.get(key)); else root.remove(key);
                    persist();
                }));
    }

    private void persist() {
        data.setRecipeJson(root.toString());
        project.input(editor.focusedInput());
        project.captureUndo();
    }

    private JsonArray depths() {
        if (research.has("depths")) return research.getAsJsonArray("depths");
        if (defaultDepths == null) defaultDepths = encode(ResearchDepth.CODEC.listOf(), ResearchDepth.DEFAULTS).getAsJsonArray();
        return defaultDepths;
    }

    private JsonArray editDepths() {
        if (!research.has("depths")) research.add("depths", depths().deepCopy());
        return research.getAsJsonArray("depths");
    }

    private JsonObject depth(int index) { return depths().get(index).getAsJsonObject(); }

    private static JsonArray array(JsonObject owner, String name) {
        return owner.has(name) ? owner.getAsJsonArray(name) : new JsonArray();
    }

    private List<Cost> effective(int index) {
        var base = array(research, "ingredients");
        if (index < 0) return decode(Cost.CODEC.listOf(), base);
        var phase = decode(ResearchDepth.CODEC, depth(index));
        return phase.costs(phase.ingredients().isPresent() ? List.of() : decode(Cost.CODEC.listOf(), base));
    }

    private JsonArray copyEffective(int index) {
        if (index >= 0 && depth(index).has("ingredients")) return depth(index).getAsJsonArray("ingredients").deepCopy();
        var result = array(research, "ingredients").deepCopy();
        var effective = effective(index);
        for (int i = 0; i < result.size(); i++) writeLong(result.get(i).getAsJsonObject(), "count", effective.get(i).count());
        return result;
    }

    private static void writeLong(JsonObject object, String key, long value) {
        if (value > 9_007_199_254_740_991L || object.get(key) instanceof JsonPrimitive prior && prior.isString())
            object.addProperty(key, Long.toString(value));
        else object.addProperty(key, value);
    }

    private void refreshStages() {
        stages.clearAllChildren();
        for (int i = -1; i < depths().size(); i++) {
            int index = i;
            String title = i < 0 ? "基础材料" : "阶段 " + (i + 1) + (depth(i).has("ingredients") ? " · 独立" : " · 继承");
            String summary;
            try {
                var costs = effective(i);
                summary = costs.isEmpty() ? "无材料消耗" : costs.stream()
                        .map(cost -> ingredientName(cost.ingredient()) + " ×" + cost.count())
                        .collect(java.util.stream.Collectors.joining("、"));
            } catch (ArithmeticException failure) {
                summary = "继承数量超出长整型上限";
            } catch (IllegalArgumentException | IllegalStateException failure) {
                summary = "无法读取阶段材料";
            }
            var button = WorkbenchDialogs.entry(title + "  " + summary, title + "\n" + summary, () -> changeStage(() -> stage = index))
                    .setId(i < 0 ? "workbench_research_base_materials" : "workbench_research_stage_" + (i + 1));
            if (i == stage) button.addClass("selected");
            stages.addChild(button);
        }
        stages.addChild(WorkbenchTheme.button("添加阶段", () -> changeStage(() -> {
            var added = new JsonObject();
            added.addProperty("parallel", 1);
            stage = editDepths().size();
            editDepths().add(added);
            persist();
        })).setId("workbench_research_add_stage"));
        editor.applyWorkbenchTheme(stages);
    }

    private void changeStage(Runnable change) {
        checked(() -> {
            validateSlotNumbers(detail);
            change.run();
            refreshDetail();
        });
    }

    private void refreshDetail() {
        detail.clearAllChildren();
        detail.addChild(sectionTitle(stage < 0 ? "基础材料" : "阶段 " + (stage + 1)));
        if (stage < 0) {
            detail.addChild(label(Component.literal("使用继承模式的阶段会按自身材料倍率计算消耗。")));
            materialList(research, -1);
        } else {
            phaseFields();
        }
        refreshStages();
        editor.applyWorkbenchTheme(detail);
    }

    private void phaseFields() {
        var phase = depth(stage);
        boolean independent = phase.has("ingredients");
        var inherit = WorkbenchTheme.button("继承基础材料", () -> changeStage(() -> {
            editDepths().get(stage).getAsJsonObject().remove("ingredients");
            persist();
        })).setId("workbench_research_inherit_materials");
        var separate = WorkbenchTheme.button("独立材料", () -> changeStage(() -> replaceMaterials(copyEffective(stage))))
                .setId("workbench_research_independent_materials");
        if (independent) separate.addClass("selected").setActive(false);
        else inherit.addClass("selected").setActive(false);
        var modes = row().layout(layout -> layout.gapAll(4)).addChildren(inherit, separate);
        if (stage > 0) modes.addChild(WorkbenchTheme.button("复制上一级材料", () ->
                changeStage(() -> replaceMaterials(copyEffective(stage - 1)))).setId("workbench_research_copy_materials"));
        detail.addChild(modes);
        if (independent) materialList(phase, stage);
        else { detail.addChild(inherited); refreshInherited(); }
        detail.addChild(sectionTitle("阶段参数"));
        int index = stage;
        var names = List.of("材料倍率", "并行", "速度倍率");
        var keys = List.of("material_multiplier", "parallel", "speed_multiplier");
        for (int i = 0; i < names.size(); i++) {
            String key = keys.get(i);
            long current = phase.has(key) ? phase.get(key).getAsLong() : 1;
            var field = longField(current, 1, Long.MAX_VALUE, value -> {
                writeLong(editDepths().get(index).getAsJsonObject(), key, value);
                persist();
                refreshStages();
                if (!independent && key.equals("material_multiplier")) refreshInherited();
            }).setId("workbench_research_" + key);
            detail.addChild(fieldGroup(names.get(i), field));
        }
        int ticks = phase.has("processing_ticks") ? phase.get("processing_ticks").getAsInt() : 0;
        var time = intField(ticks, 0, Integer.MAX_VALUE, value -> {
            editDepths().get(index).getAsJsonObject().addProperty("processing_ticks", value);
            persist();
        });
        detail.addChildren(fieldGroup("指定阶段耗时（刻，0 为自动）", time),
                WorkbenchTheme.button("移除这个阶段", () -> changeStage(() -> {
                    editDepths().remove(index);
                    stage = Math.min(index, depths().size() - 1);
                    persist();
                })).setId("workbench_research_remove_stage"));
    }

    private void refreshInherited() {
        inherited.clearAllChildren();
        try {
            var costs = effective(stage);
            if (costs.isEmpty()) inherited.addChild(label(Component.literal("无材料消耗")));
            for (var cost : costs) inherited.addChild(label(Component.literal(ingredientName(cost.ingredient()) + " ×" + cost.count())));
        } catch (ArithmeticException failure) {
            inherited.addChild(label(Component.literal("继承数量超出长整型上限，请调整基础数量或材料倍率。")));
        }
        editor.applyWorkbenchTheme(inherited);
    }

    private void replaceMaterials(JsonArray materials) {
        editDepths().get(stage).getAsJsonObject().add("ingredients", materials);
        persist();
    }

    private JsonObject materialOwner(int index) {
        return index < 0 ? research : editDepths().get(index).getAsJsonObject();
    }

    private void materialList(JsonObject owner, int index) {
        var costs = array(owner, "ingredients");
        for (int i = 0; i < costs.size(); i++) {
            int position = i;
            var cost = decode(Cost.CODEC, costs.get(i));
            var controls = row().layout(layout -> layout.gapAll(4).widthPercent(100));
            var caption = ingredientName(cost.ingredient());
            controls.addChild(WorkbenchDialogs.entry(caption, caption, () -> chooseIngredient(index, position))
                    .layout(layout -> layout.flex(1).minWidth(0)).setId("workbench_research_material_" + position));
            var amount = longField(cost.count(), 1, Long.MAX_VALUE, value -> {
                writeLong(array(materialOwner(index), "ingredients").get(position).getAsJsonObject(), "count", value);
                persist();
                refreshStages();
            }).setId("workbench_research_material_count_" + position);
            controls.addChildren(amount.layout(layout -> layout.width(104).flexShrink(0)),
                    WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, "移除材料", () -> changeStage(() -> {
                        array(materialOwner(index), "ingredients").remove(position);
                        persist();
                    })));
            detail.addChild(controls);
        }
        detail.addChild(WorkbenchTheme.button("添加材料", () -> changeStage(() -> {
            var editable = materialOwner(index);
            var list = array(editable, "ingredients");
            list.add(OmniSequenceRecipeFactory.defaultCost());
            editable.add("ingredients", list);
            persist();
        })).setId("workbench_research_add_material"));
    }

    private void chooseIngredient(int index, int position) {
        checked(() -> {
            validateSlotNumbers(detail);
            var picker = WorkbenchDialogs.form("替换研究材料");
            var fields = WorkbenchDialogs.scrollForm(picker);
            var current = array(materialOwner(index), "ingredients").get(position).getAsJsonObject().get("ingredient");
            var name = label(Component.literal(ingredientName(decode(Ingredient.CODEC, current))));
            var input = textField("", ignored -> {});
            input.setId("workbench_research_material_id");
            fields.addChildren(name, fieldGroup("物品 ID 或 #标签", input));
            fields.addChild(WorkbenchTheme.button("选择物品", () -> MaterialPicker.showItems(editor.getModularUI(), stack -> {
                picker.close();
                changeStage(() -> setIngredient(index, position, encode(Ingredient.CODEC, Ingredient.of(stack.copyWithCount(1)))));
            })));
            fields.addChild(WorkbenchTheme.button("查看原料定义", () ->
                    WorkbenchDialogs.text(picker, "原料定义", new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(current), null)));
            var invalid = label(Component.empty());
            fields.addChild(invalid);
            picker.addButton(WorkbenchTheme.button("取消", picker::close));
            picker.addButton(WorkbenchTheme.button("替换", () -> {
                String value = input.getText().strip();
                boolean tag = value.startsWith("#");
                String id = tag ? value.substring(1) : value;
                if (!WorkbenchDialogs.validId(id) || !tag && !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id))) {
                    invalid.setText(Component.literal("请填写已注册的物品 ID 或有效的 #标签"));
                    return;
                }
                var replacement = new JsonObject();
                replacement.addProperty(tag ? "tag" : "item", id);
                picker.close();
                changeStage(() -> setIngredient(index, position, replacement));
            }).addClass("primary").setId("workbench_research_confirm_material"));
            editor.prepareDialog(picker);
            picker.show(editor.getModularUI());
        });
    }

    private void setIngredient(int index, int position, com.google.gson.JsonElement ingredient) {
        array(materialOwner(index), "ingredients").get(position).getAsJsonObject().add("ingredient", ingredient);
        persist();
    }

    private static String ingredientName(Ingredient ingredient) {
        if (ingredient.isCustom()) return "组件或自定义原料（" + ingredient.getItems().length + " 种匹配）";
        var values = ingredient.getValues();
        if (values.length != 1) return "任一原料（" + values.length + " 项）";
        return switch (values[0]) {
            case Ingredient.ItemValue value -> value.item().getHoverName().getString();
            case Ingredient.TagValue value -> "#" + value.tag().location();
            default -> "自定义原料";
        };
    }
}
