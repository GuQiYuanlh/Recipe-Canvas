package dev.recipecanvas.client;

import com.google.gson.*;
import dev.recipecanvas.mmcr.design.MmcrDurabilityInput;
import com.mojang.serialization.JsonOps;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.files.RecipeComponentJson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.function.Consumer;
import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Machine-only resources and controls are loaded with the machine workspace. */
public final class MachineDataForm extends WorkbenchDataForm {
    private final boolean recipeDetails;
    private final boolean inlineMaterial;
    public MachineDataForm(JsonElement value, Consumer<JsonElement> changed) {
        this(value,changed,false,false);
    }
    private MachineDataForm(JsonElement value, Consumer<JsonElement> changed, boolean details, boolean material) {
        super(value,changed,true);
        recipeDetails=details;
        inlineMaterial=material;
        rebuild();
    }
    @Override protected void addMember(UIElement body, JsonElement data, java.util.Map.Entry<String,JsonElement> entry) {
        if (recipeDetails && !detailField(value.getAsJsonObject(), data.getAsJsonObject(), entry.getKey(), inlineMaterial)) return;
        if (entry.getKey().equals("id") && new JsonPrimitive("tag").equals(data.getAsJsonObject().get("kind"))
                && data.getAsJsonObject().has("type") && data.getAsJsonObject().get("type").getAsString().endsWith(":chemical")
                && WorkbenchRecipeIO.available("chemical")) {
            body.addChild(WorkbenchTheme.button("#" + entry.getValue().getAsString(), () ->
                chooseRecipeTag(this, "chemical", entry.getValue().getAsString(), id -> {
                    data.getAsJsonObject().addProperty("id", id.toString()); notifyChange(); rebuild();
                })));
        } else if (entry.getKey().equals("id") && data.getAsJsonObject().has("type") && data.getAsJsonObject().get("type").getAsString().endsWith(":chemical") && WorkbenchRecipeIO.available("chemical")) {
            var chemical = WorkbenchTheme.button(dev.recipecanvas.recipe.gui.editor.MaterialPicker.chemicalName(ResourceLocation.parse(entry.getValue().getAsString())), () ->
                dev.recipecanvas.recipe.gui.editor.MaterialPicker.showChemicals(getModularUI(), id -> { data.getAsJsonObject().addProperty("id", id.toString()); notifyChange(); rebuild(); }));
            body.addChild(chemical);
        } else super.addMember(body, data, entry);
    }
    public static UIElement recipeIOEditor(JsonArray requirements, JsonArray outputs, UIElement parent, UIElement settings,
                                           UIElement inspector, java.util.function.BiConsumer<JsonArray, JsonArray> changed) {
        var columns = row().layout(layout -> layout.widthPercent(100).gapAll(8).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        var gesture = new WorkbenchSlotGesture<UIElement>();
        UIElement[] selectedRow = {null};
        var feedback = label(Component.empty());
        java.util.function.BooleanSupplier validInspector = () -> {
            try { validateSlotNumbers(inspector); return true; }
            catch (IllegalArgumentException invalid) {
                feedback.setText(Component.literal(invalid.getMessage()));
                feedback.setDisplay(true);
                return false;
            }
        };
        Runnable back = () -> {
            if (selectedRow[0] != null) selectedRow[0].style(style -> style.backgroundTexture(WorkbenchTheme.PANEL));
            selectedRow[0] = null;
            inspector.clearAllChildren();
            inspector.setDisplay(false);
            settings.setDisplay(true);
        };
        Runnable publish = () -> changed.accept(requirements.deepCopy(), outputs.deepCopy());
        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            back.run();
            columns.clearAllChildren();
            for (boolean output : List.of(false, true)) {
                var body = column().layout(layout -> layout.width(200).maxWidthPercent(100).flexGrow(1).gapAll(4));
                var add = WorkbenchTheme.icon(WorkbenchTheme.Glyph.ADD,
                    Component.translatable(output ? "recipe_canvas.machine.pool.add_output" : "recipe_canvas.machine.pool.add_input"),
                    () -> addRecipeEntry(requirements, output, parent, publish, rebuild[0]));
                add.setId(output ? "mmcr_io_add_output" : "mmcr_io_add_input");
                body.addChild(row().layout(layout -> layout.widthPercent(100).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChildren(
                    sectionTitle(output ? "recipe_canvas.machine.pool.outputs" : "recipe_canvas.machine.pool.inputs").layout(layout -> layout.flex(1).minWidth(0)), add));
                int number = 0;
                for (var array : output ? List.of(requirements, outputs) : List.of(requirements)) {
                    for (var entry : List.copyOf(array.asList())) {
                        boolean nativeOutput = array == outputs;
                        if (!nativeOutput && (isCondition(entry) || WorkbenchRecipeIO.output(entry) != output)) continue;
                        JsonElement[] current = {entry};
                        Consumer<JsonElement> update = next -> {
                            array.asList().replaceAll(value -> value == current[0] ? next : value);
                            current[0] = next; publish.run();
                        };
                        var line = row().layout(layout -> layout.widthPercent(100).height(26).gapAll(3).paddingAll(2));
                        line.setId("mmcr_io_" + (output ? "output_" : "input_") + (++number));
                        line.style(style -> style.backgroundTexture(WorkbenchTheme.PANEL));
                        var object = entry.getAsJsonObject();
                        var resource = WorkbenchRecipeIO.resourceOwner(object);
                        String type = object.get("type").getAsString();
                        String kind = type.substring(type.indexOf(':') + 1);
                        Component title = Component.translatable("recipe_canvas.machine.value." + kind);
                        String summary = WorkbenchRecipeIO.ingredientSummary(object, kind);
                        if (!summary.isBlank()) title = Component.literal(summary);
                        String tag = output ? null : WorkbenchRecipeIO.simpleInputTag(object, kind);
                        boolean editableTag = tag != null && WorkbenchRecipeIO.tagRegistry(kind) != null;
                        Runnable details = () -> editRecipeEntry(current[0].getAsJsonObject(), nativeOutput,
                                selectedRow[0] == line, parent, next -> { update.accept(next); rebuild[0].run(); });
                        int index = number;
                        Consumer<Runnable> activate = replace -> {
                            if (!validInspector.getAsBoolean()) return;
                            if (gesture.shouldPick(line, false, true)) { replace.run(); return; }
                            back.run();
                            selectedRow[0] = line;
                            line.style(style -> style.backgroundTexture(WorkbenchTheme.SELECTED_ROW));
                            settings.setDisplay(false);
                            inspector.clearAllChildren();
                            inspector.setDisplay(true);
                            inspector.addChildren(row().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(
                                WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "返回配方设置", () -> { if (validInspector.getAsBoolean()) back.run(); }).setId("mmcr_slot_back"),
                                sectionTitle((output ? "输出" : "输入") + " · " + index).layout(layout -> layout.flex(1).minWidth(0))),
                                label(Component.literal(editableTag ? "#" + tag : summary.isBlank() ? type : summary)),
                                WorkbenchTheme.button(editableTag ? "更换标签" : "替换材料", replace).setId("mmcr_slot_replace"));
                            if (supportsProbability(kind)) {
                                Consumer<JsonElement> accepted = next -> { feedback.setDisplay(false); update.accept(next); };
                                probability(inspector, object, current, "chance", nativeOutput, accepted);
                                if (!output) probability(inspector, object, current, "consume_chance", nativeOutput, accepted);
                            }
                            inspector.addChild(feedback.setDisplay(false));
                            if (!nativeOutput || hasDetails(current[0].getAsJsonObject(), true))
                                inspector.addChild(WorkbenchTheme.button("标签与扩展属性", () -> { if (validInspector.getAsBoolean()) details.run(); }).setId("mmcr_io_details"));
                        };
                        if (editableTag) {
                            line.addChild(WorkbenchDialogs.entry("#" + tag, "#" + tag, () -> activate.accept(() -> chooseRecipeTag(parent, kind, tag, selected -> {
                                var copy = current[0].deepCopy().getAsJsonObject();
                                if (kind.equals("chemical")) copy.addProperty("id", selected.toString());
                                else copy.add(kind, WorkbenchRecipeIO.tagInput(kind, selected).get(kind));
                                WorkbenchRecipeIO.validate(copy, nativeOutput);
                                update.accept(copy); rebuild[0].run();
                            }))).setId("mmcr_io_tag").layout(layout -> layout.width(0).flex(1).minWidth(0).height(20)));
                        } else if (WorkbenchRecipeIO.itemKind(kind)) {
                            var item = WorkbenchRecipeIO.editableItem(object, output);
                            if (!item.isEmpty()) {
                                boolean durability = kind.equals(MmcrDurabilityInput.KIND);
                                var slot = recipeItemSlot(item, durability, selected -> {
                                    var copy = current[0].deepCopy().getAsJsonObject();
                                    WorkbenchRecipeIO.replaceItem(copy, selected, output, durability);
                                    WorkbenchRecipeIO.validate(copy, nativeOutput);
                                    update.accept(copy); rebuild[0].run();
                                }, activate);
                                slot.setId("mmcr_io_item");
                                slot.layout(layout -> layout.width(20).height(20).minHeight(20).flexShrink(0));
                                line.addChild(slot);
                                title = Component.literal(dev.recipecanvas.recipe.gui.editor.MaterialPicker.itemChoiceName(item));
                                if (durability) title = Component.translatable("recipe_canvas.machine.pool.durability_input", title);
                            }
                        } else if (resource != null) {
                            String key = WorkbenchRecipeIO.resourceKey(resource);
                            String id = resource.get(key).getAsString();
                            if (kind.equals("fluid") && isFluid(id)) {
                                var fluid = new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(ResourceLocation.parse(id)), 1);
                                var slot = PropertiesView.createFluidStackConfigurator("recipe_canvas.machine.field.select_fluid", () -> fluid, next -> {
                                    var copy = current[0].deepCopy().getAsJsonObject();
                                    WorkbenchRecipeIO.resourceOwner(copy).addProperty(key, BuiltInRegistries.FLUID.getKey(next.getFluid()).toString());
                                    WorkbenchRecipeIO.validate(copy, nativeOutput); update.accept(copy); rebuild[0].run();
                                }, activate, false);
                                slot.setId("mmcr_io_fluid");
                                slot.layout(layout -> layout.width(20).height(20).minHeight(20).flexShrink(0));
                                line.addChild(slot);
                                title = fluid.getHoverName();
                            } else if (kind.equals("chemical") && WorkbenchRecipeIO.available(kind)) {
                                var chemical = new com.lowdragmc.lowdraglib2.gui.ui.elements.Button().noText()
                                    .addPreIcon(dev.recipecanvas.recipe.gui.editor.MaterialPicker.chemicalIcon(ResourceLocation.parse(id))).setOnClick(event ->
                                    activate.accept(() -> dev.recipecanvas.recipe.gui.editor.MaterialPicker.showChemicals(parent.getModularUI(), selected -> {
                                        var copy = current[0].deepCopy().getAsJsonObject();
                                        WorkbenchRecipeIO.resourceOwner(copy).addProperty(key, selected.toString());
                                        if (copy.has("kind")) copy.addProperty("kind", "chemical");
                                        WorkbenchRecipeIO.validate(copy, nativeOutput); update.accept(copy); rebuild[0].run();
                                    })));
                                chemical.setId("mmcr_io_chemical");
                                chemical.style(style -> style.tooltips(Component.translatable("recipe_canvas.machine.pool.select_chemical")));
                                chemical.layout(layout -> layout.width(20).height(20).flexShrink(0)); line.addChild(chemical);
                                title = dev.recipecanvas.recipe.gui.editor.MaterialPicker.chemicalName(ResourceLocation.parse(id));
                            }
                        }
                        boolean inlineMaterial = !line.getChildren().isEmpty();
                        if (inlineMaterial) line.getChildren().getFirst().style(style ->
                            style.tooltips(Component.literal("单击查看属性 · 双击替换")));
                        if (!editableTag)
                            line.addChild(label(title).layout(layout -> layout.flex(1).minWidth(0).height(20)));
                        String quantity = WorkbenchRecipeIO.quantityKey(object);
                        if (quantity != null) {
                            var owner = WorkbenchRecipeIO.quantityOwner(object);
                            boolean integer = !List.of("stress", "value", "heat").contains(quantity);
                            java.util.function.Function<java.math.BigDecimal, JsonObject> withAmount = amountValue -> {
                                var copy = current[0].deepCopy().getAsJsonObject();
                                var target = WorkbenchRecipeIO.quantityOwner(copy);
                                if (!owner.has(quantity) && amountValue.compareTo(java.math.BigDecimal.ONE) == 0) target.remove(quantity);
                                else target.addProperty(quantity, integer ? amountValue.setScale(0) : amountValue);
                                return copy;
                            };
                            var amount = checkedDecimal(owner.has(quantity) ? owner.get(quantity).getAsBigDecimal().toPlainString() : "1", integer,
                                    integer ? Long.toString(Long.MAX_VALUE) : Double.toString(Double.MAX_VALUE),
                                    amountValue -> WorkbenchRecipeIO.validate(withAmount.apply(amountValue), nativeOutput),
                                    amountValue -> update.accept(withAmount.apply(amountValue)));
                            amount.setId("mmcr_io_quantity").layout(layout -> layout.width(40).height(20).flexShrink(0));
                            amount.style(style -> style.tooltips(Component.translatable(caption(quantity)))); line.addChild(amount);
                        }
                        if (!inlineMaterial && (!nativeOutput || hasDetails(object, false))) line.addChild(
                            WorkbenchTheme.icon(WorkbenchTheme.Glyph.SETTINGS, Component.translatable("recipe_canvas.machine.action.details"), details).setId("mmcr_io_details"));
                        line.addChildren(
                            WorkbenchTheme.icon(WorkbenchTheme.Glyph.COPY, Component.translatable("recipe_canvas.machine.action.copy"), () -> {
                                array.add(current[0].deepCopy()); publish.run(); rebuild[0].run();
                            }).setId("mmcr_io_copy"),
                            WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, Component.translatable("recipe_canvas.machine.action.delete"), () -> {
                                array.asList().removeIf(value -> value == current[0]); publish.run(); rebuild[0].run();
                            }).setId("mmcr_io_delete"));
                        body.addChild(line);
                    }
                }
                if (number == 0) body.addChild(label(Component.translatable(output ? "recipe_canvas.machine.pool.empty_outputs" : "recipe_canvas.machine.pool.empty_inputs")));
                columns.addChild(body);
            }
        };
        rebuild[0].run(); return columns;
    }

    private static boolean supportsProbability(String kind) {
        return List.of("item", "fluid", "chemical", "mana", "source").contains(kind);
    }

    private static void probability(UIElement inspector, JsonObject initial, JsonElement[] current, String key, boolean nativeOutput, Consumer<JsonElement> update) {
        var entry = current[0].getAsJsonObject();
        var value = entry.has(key) ? entry.get(key).getAsBigDecimal() : java.math.BigDecimal.ONE;
        var field = checkedDecimal(value.movePointRight(2).stripTrailingZeros().toPlainString(), false, "100", null, percent -> {
            var copy = current[0].deepCopy().getAsJsonObject();
            if (percent.compareTo(java.math.BigDecimal.valueOf(100)) == 0 && !initial.has(key)) copy.remove(key);
            else copy.addProperty(key, percent.movePointLeft(2).stripTrailingZeros());
            WorkbenchRecipeIO.validate(copy, nativeOutput);
            update.accept(copy);
        });
        field.setId("mmcr_slot_" + key);
        inspector.addChild(fieldGroup(Component.translatable(caption(key)).getString() + " (%)", field));
    }

    private static void editRecipeEntry(JsonObject entry, boolean nativeOutput, boolean inlineMaterial, UIElement parent, Consumer<JsonElement> save) {
        var dialog = WorkbenchDialogs.form(inlineMaterial ? "标签与扩展属性" : Component.translatable("recipe_canvas.machine.action.details").getString());
        dialog.setId("mmcr_io_details_dialog");
        JsonElement[] draft = {entry.deepCopy()};
        var form = WorkbenchDialogs.scrollForm(dialog);
        var fields = entry.deepCopy();
        String type = fields.get("type").getAsString();
        String kind = type.substring(type.indexOf(':') + 1);
        boolean output = nativeOutput || WorkbenchRecipeIO.output(entry);
        if (!inlineMaterial && supportsProbability(kind)) {
            if (!fields.has("chance")) fields.addProperty("chance", 1);
            if (!output && !fields.has("consume_chance")) fields.addProperty("consume_chance", 1);
        }
        if (output && List.of("high_voltage", "extreme_high_voltage").contains(kind) && !fields.has("chance")) fields.addProperty("chance", 1);
        if (!nativeOutput && !fields.has("tags")) fields.add("tags", new JsonArray());
        var defaults = fields.deepCopy();
        var error = label(Component.empty()); error.layout(layout -> layout.widthPercent(100));
        form.addChild(new MachineDataForm(fields, next -> { draft[0] = next; error.setText(Component.empty()); }, true, inlineMaterial));
        form.addChild(error);
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.confirm"), () -> {
            try {
                var saved = draft[0].deepCopy().getAsJsonObject();
                for (String key : List.copyOf(saved.keySet())) if (!entry.has(key) && saved.get(key).equals(defaults.get(key))) saved.remove(key);
                WorkbenchRecipeIO.validate(saved, nativeOutput);
                if (!entry.equals(saved)) save.accept(saved);
                dialog.close();
            }
            catch (IllegalArgumentException | IllegalStateException failure) { error.setText(Component.translatable("recipe_canvas.machine.pool.invalid_entry", failure.getMessage())); }
        }));
        dialog.show(parent.getModularUI());
    }

    public static UIElement recipeConditionsEditor(JsonArray requirements, UIElement parent, Consumer<JsonArray> changed,
                                                   String advancedType, Runnable rebuild, java.util.Map<String, List<String>> levelChoices) {
        var body = column().layout(layout -> layout.widthPercent(100).gapAll(5));
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return body;
        var entries = requirements;
        var ops = net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        List<cn.howxu.mmcr.api.recipe.requirement.MachineRequirement> templates = List.of(
            cn.howxu.mmcr.api.recipe.requirement.StageRequirement.input(1),
             cn.howxu.mmcr.api.recipe.requirement.LevelRequirement.input(ResourceLocation.parse("mmcr:level"), ResourceLocation.parse("mmcr:level")));
         var known = new java.util.HashSet<String>();
         known.add("mmcr:smart_interface"); // Kept in the recipe source for compatibility.
        for (var template : templates) {
            var encoded = cn.howxu.mmcr.api.recipe.requirement.MachineRequirement.CODEC.encodeStart(ops, template).getOrThrow().getAsJsonObject();
            String type = encoded.get("type").getAsString();
            known.add(type);
             boolean advanced = type.equals("mmcr:level");
            if (advancedType == null ? advanced : !advancedType.equals(type)) continue;
            var existing = new java.util.ArrayList<JsonElement>();
            for (var entry : entries) if (entry.isJsonObject() && encoded.get("type").equals(entry.getAsJsonObject().get("type"))) existing.add(entry);
             if (advanced) {
                var section = column().layout(layout -> layout.widthPercent(100).gapAll(3));
                for (var entry : existing) {
                    var condition = entry.getAsJsonObject();
                     String summary = condition.get("level_type").getAsString() + " · 最低等级 " + condition.get("level").getAsString();
                    section.addChild(label(Component.literal(summary)).textStyle(style -> style.textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP)));
                    section.addChild(row().layout(layout -> layout.gapAll(3)).addChildren(
                         WorkbenchTheme.button("编辑条件", () -> editLevelCondition(parent, condition, levelChoices, next -> {
                            entries.asList().replaceAll(value -> value == entry ? next : value);
                            changed.accept(entries.deepCopy()); rebuild.run();
                        })),
                        removeCondition(entries, new JsonElement[]{entry}, changed, rebuild)));
                }
                 if (levelChoices.isEmpty()) section.addChild(label(Component.literal("请先从下方的机器配置添加等级类型和档位。")));
                 else section.addChild(WorkbenchTheme.button("添加等级条件", () ->
                     editLevelCondition(parent, null, levelChoices, next -> {
                        entries.add(next); changed.accept(entries.deepCopy()); rebuild.run();
                    })));
                body.addChild(fieldGroup("recipe_canvas.machine.condition." + type.substring(type.indexOf(':') + 1), section));
                continue;
            }
            if (existing.isEmpty()) {
                var blank = encoded.deepCopy();
                for (var key : List.copyOf(blank.keySet())) {
                    var value = blank.get(key);
                    if (key.equals("type") || key.equals("io") || value.isJsonArray()) continue;
                    blank.add(key, value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? JsonNull.INSTANCE : new JsonPrimitive(""));
                }
                existing.add(blank);
            }
            for (var entry : existing) {
                JsonElement[] current = {entry};
                var condition = column().layout(layout -> layout.widthPercent(100).gapAll(3));
                var remove = removeCondition(entries, current, changed, rebuild)
                    .setDisplay(entries.asList().stream().anyMatch(value -> value == entry));
                condition.addChild(new MachineDataForm(entry, next -> {
                    // An untouched/cleared optional condition must not enter the serialized recipe.
                    boolean complete = next.getAsJsonObject().entrySet().stream().allMatch(field ->
                        !field.getValue().isJsonNull() && !(field.getValue().isJsonPrimitive() && field.getValue().getAsJsonPrimitive().isString() && field.getValue().getAsString().isBlank()));
                    if (!complete) entries.asList().removeIf(value -> value == current[0]);
                    else if (entries.asList().stream().anyMatch(value -> value == current[0]))
                        entries.asList().replaceAll(value -> value == current[0] ? next : value);
                    else entries.add(next);
                    current[0] = next;
                    remove.setDisplay(complete);
                    changed.accept(entries.deepCopy());
                 }));
                condition.addChild(remove);
                body.addChild(fieldGroup("recipe_canvas.machine.condition." + type.substring(type.indexOf(':') + 1), condition));
            }
        }
        if (advancedType != null) return body;
        for (var entry : List.copyOf(entries.asList())) {
            if (!isCondition(entry) || entry.isJsonObject() && entry.getAsJsonObject().has("type") && known.contains(entry.getAsJsonObject().get("type").getAsString())) continue;
            JsonElement[] current = {entry};
            body.addChildren(new MachineDataForm(entry, next -> { entries.asList().replaceAll(value -> value == current[0] ? next : value); current[0] = next; changed.accept(entries.deepCopy()); }),
                removeCondition(entries, current, changed, rebuild));
        }
        return body;
    }

    private static com.lowdragmc.lowdraglib2.gui.ui.elements.Button removeCondition(JsonArray entries, JsonElement[] current,
            Consumer<JsonArray> changed, Runnable rebuild) {
        return WorkbenchTheme.button("删除条件", () -> {
            entries.asList().removeIf(value -> value == current[0]);
            changed.accept(entries.deepCopy());
            rebuild.run();
        });
    }

    private static void editLevelCondition(UIElement parent, JsonObject current, java.util.Map<String, List<String>> levelChoices,
                                           Consumer<JsonObject> save) {
        var dialog = WorkbenchDialogs.form("最低等级条件");
        var form = WorkbenchDialogs.scrollForm(dialog);
        java.util.function.Function<String, String> initial = key -> current == null ? "" : current.get(key).getAsString();
        var choices = new java.util.LinkedHashMap<>(levelChoices);
        if (current != null) {
            var levels = new java.util.ArrayList<>(choices.getOrDefault(initial.apply("level_type"), List.of()));
            if (!levels.contains(initial.apply("level"))) levels.add(initial.apply("level"));
            choices.put(initial.apply("level_type"), levels);
        }
        String selected = current == null ? choices.keySet().iterator().next() : initial.apply("level_type");
        var level = selector(List.<String>of(), "", Component::literal, ignored -> {});
        level.setId("mmcr_recipe_level_tier");
        Consumer<String> updateLevels = type -> {
            var levels = choices.get(type);
            level.setCandidates(levels);
            level.setSelected(levels.contains(initial.apply("level")) ? initial.apply("level") : levels.getFirst(), false);
        };
        var type = selector(List.copyOf(choices.keySet()), selected, Component::literal, updateLevels);
        type.setId("mmcr_recipe_level_type");
        updateLevels.accept(selected);
        form.addChildren(fieldGroup("等级类型", type), fieldGroup("最低等级", level));
        java.util.function.Supplier<cn.howxu.mmcr.api.recipe.requirement.LevelRequirement> value = () -> cn.howxu.mmcr.api.recipe.requirement.LevelRequirement.input(
            ResourceLocation.parse(type.getValue()), ResourceLocation.parse(level.getValue()));
        var error = label(Component.empty());
        dialog.addContent(error);
        dialog.addButton(WorkbenchTheme.button("取消", dialog::close));
        dialog.addButton(WorkbenchTheme.button("确认", () -> {
            try {
                var ops = net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, net.minecraft.client.Minecraft.getInstance().level.registryAccess());
                var encoded = cn.howxu.mmcr.api.recipe.requirement.MachineRequirement.CODEC.encodeStart(ops, value.get()).getOrThrow().getAsJsonObject();
                if (current != null) {
                    var preserved = current.deepCopy(); encoded.entrySet().forEach(field -> preserved.add(field.getKey(), field.getValue())); encoded = preserved;
                }
                dialog.close(); save.accept(encoded);
            } catch (RuntimeException failure) { error.setText(Component.literal(String.valueOf(failure.getMessage()))); }
        }).addClass("primary"));
        dialog.show(parent.getModularUI());
    }
    private static boolean isCondition(JsonElement entry) { return WorkbenchRecipeIO.condition(entry); }

    private static void addRecipeEntry(JsonArray requirements, boolean output, UIElement parent, Runnable changed, Runnable rebuild) {
        var templates = WorkbenchRecipeIO.templates(output);
        var names = new java.util.LinkedHashMap<String, String>();
        templates.keySet().forEach(id -> {
            var material = Component.translatable("recipe_canvas.machine.value." + id);
            names.put(id, material.getString());
            if (WorkbenchRecipeIO.tagRegistry(id) != null) names.put(id + "_tag",
                Component.translatable(output ? "recipe_canvas.machine.pool.output_from_tag" : "recipe_canvas.machine.pool.input_tag", material).getString());
        });
        String title = Component.translatable(output ? "recipe_canvas.machine.pool.add_output" : "recipe_canvas.machine.pool.add_input").getString();
        WorkbenchDialogs.choose(parent, "mmcr_io_type_picker", title, "recipe_canvas.machine.action.next", "", names, "item", choice -> {
            boolean fromTag = choice.endsWith("_tag");
            String kind = fromTag ? choice.substring(0, choice.length() - 4) : choice;
            Consumer<JsonObject> append = entry -> {
                WorkbenchRecipeIO.validate(entry, false);
                requirements.add(entry); changed.run(); rebuild.run();
            };
            Consumer<Object> add = selected -> {
                var entry = templates.get(kind).deepCopy();
                var level = net.minecraft.client.Minecraft.getInstance().level;
                if (level == null) return;
                var ops = net.minecraft.resources.RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
                if (selected instanceof ItemStack stack && !stack.isEmpty()) {
                    if (!output && stack.isDamageableItem()) {
                        chooseItemPayment(parent, stack, durability -> {
                            var input = durability
                                ? RecipeComponentJson.encode(cn.howxu.mmcr.api.recipe.requirement.MachineRequirement.CODEC, ops,
                                    new MmcrDurabilityInput(WorkbenchRecipeIO.durabilityInput(stack), 1, List.of())).getAsJsonObject()
                                : WorkbenchRecipeIO.encodeItemInput(ops, stack);
                            append.accept(input);
                        });
                        return;
                    }
                    entry = output ? WorkbenchRecipeIO.encodeOutput(ops, new cn.howxu.mmcr.api.recipe.MachineOutput.ItemOutput(stack.copyWithCount(1), 1))
                        : WorkbenchRecipeIO.encodeItemInput(ops, stack);
                } else if (selected instanceof net.neoforged.neoforge.fluids.FluidStack stack && !stack.isEmpty()) {
                    entry = output ? WorkbenchRecipeIO.encodeOutput(ops, new cn.howxu.mmcr.api.recipe.MachineOutput.FluidOutput(stack.copy(), 1))
                        : cn.howxu.mmcr.api.recipe.requirement.MachineRequirement.CODEC.encodeStart(ops, new cn.howxu.mmcr.api.recipe.requirement.FluidRequirement(cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType.INPUT, net.neoforged.neoforge.fluids.crafting.FluidIngredient.of(stack.getFluid()), stack.getAmount(), net.neoforged.neoforge.fluids.FluidStack.EMPTY)).getOrThrow().getAsJsonObject();
                } else if (selected instanceof ResourceLocation id) entry.addProperty("id", id.toString());
                else if ((WorkbenchRecipeIO.itemKind(kind) || List.of("fluid", "chemical").contains(kind))) return;
                append.accept(entry);
            };
            if (fromTag) chooseRecipeTag(parent, kind, null, tag -> {
                if (output) chooseTagOutput(parent, kind, tag, add);
                else append.accept(WorkbenchRecipeIO.tagInput(kind, tag));
            });
            else if (kind.equals("fluid")) dev.recipecanvas.recipe.gui.editor.MaterialPicker.showFluids(parent.getModularUI(), add::accept);
            else if (kind.equals("item")) dev.recipecanvas.recipe.gui.editor.MaterialPicker.showItems(parent.getModularUI(), add::accept);
            else if (kind.equals("chemical")) dev.recipecanvas.recipe.gui.editor.MaterialPicker.showChemicals(parent.getModularUI(), add::accept);
            else add.accept(null);
        });
    }

    private static void chooseRecipeTag(UIElement parent, String kind, String current, Consumer<ResourceLocation> accept) {
        var registry = WorkbenchRecipeIO.tagRegistry(kind);
        var names = new java.util.LinkedHashMap<String, String>();
        registry.getTags().filter(entry -> entry.getSecond().size() > 0).map(entry -> entry.getFirst().location())
                .sorted().forEach(id -> names.put(id.toString(), "#" + id));
        WorkbenchDialogs.choose(parent, "mmcr_io_tag_picker", Component.translatable("recipe_canvas.machine.pool.select_tag").getString(),
                "recipe_canvas.machine.action.confirm", "", names, current, id -> accept.accept(ResourceLocation.parse(id)));
    }

    private static void chooseTagOutput(UIElement parent, String kind, ResourceLocation tag, Consumer<Object> accept) {
        var names = new java.util.LinkedHashMap<String, String>();
        for (var id : WorkbenchRecipeIO.tagMembers(WorkbenchRecipeIO.tagRegistry(kind), tag)) {
            var name = switch (kind) {
                case "item" -> BuiltInRegistries.ITEM.get(id).getDefaultInstance().getHoverName();
                case "fluid" -> new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(id), 1000).getHoverName();
                default -> dev.recipecanvas.recipe.gui.editor.MaterialPicker.chemicalName(id);
            };
            names.put(id.toString(), name.getString());
        }
        WorkbenchDialogs.choose(parent, "mmcr_io_tag_output_picker", "#" + tag, "recipe_canvas.machine.action.confirm",
                Component.translatable("recipe_canvas.machine.pool.concrete_tag_output").getString(), names, null, selected -> {
            var id = ResourceLocation.parse(selected);
            accept.accept(switch (kind) {
                case "item" -> BuiltInRegistries.ITEM.get(id).getDefaultInstance();
                case "fluid" -> new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(id), 1000);
                default -> id;
            });
        });
    }
    private static void chooseItemPayment(UIElement parent, ItemStack stack, Consumer<Boolean> accept) {
        var dialog = WorkbenchDialogs.form(Component.translatable("recipe_canvas.machine.pool.item_payment").getString());
        dialog.setId("mmcr_item_payment");
        dialog.addContent(label(stack.getHoverName()));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.pool.pay_durability"), () -> {
            dialog.close(); accept.accept(true);
        }).setId("mmcr_pay_durability"));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.pool.pay_item"), () -> {
            dialog.close(); accept.accept(false);
        }).addClass("primary").setId("mmcr_pay_item"));
        dialog.show(parent.getModularUI());
    }

    private static UIElement recipeItemSlot(ItemStack item, boolean durability, Consumer<ItemStack> set, Consumer<Runnable> activate) {
        return PropertiesView.createItemStackConfigurator("recipe_canvas.machine.field.select_item", () -> item,
                stack -> !durability || stack.isDamageableItem(), stack -> {
                    if (!stack.isEmpty()) set.accept(stack);
                }, activate, false);
    }

    private static boolean hasDetails(JsonObject root, boolean inlineMaterial) {
        return root.keySet().stream().anyMatch(key -> detailField(root, root, key, inlineMaterial));
    }

    private static boolean detailField(JsonObject root, JsonObject owner, String key, boolean inlineMaterial) {
        if (owner == root && (key.equals("type") || key.equals("io"))) return false;
        if (owner == WorkbenchRecipeIO.quantityOwner(root) && key.equals(WorkbenchRecipeIO.quantityKey(root))) return false;
        if (!inlineMaterial) return true;
        if (owner == root) {
            String type = root.get("type").getAsString();
            String kind = type.substring(type.indexOf(':') + 1);
            if (supportsProbability(kind) && (key.equals("chance") || key.equals("consume_chance") && !WorkbenchRecipeIO.output(root) && !root.has("stack"))) return false;
            if (kind.equals("chemical") && key.equals("kind")) return false;
            if (List.of("item", "fluid", "stack").contains(key) && owner.get(key) instanceof JsonObject nested)
                return nested.keySet().stream().anyMatch(child -> detailField(root, nested, child, true));
        }
        if (owner == root || owner == root.get("item") || owner == root.get("fluid") || owner == root.get("stack")) {
            if (List.of("id", "item", "fluid", "tag").contains(key) && owner.get(key).isJsonPrimitive()) return false;
        }
        return true;
    }

}
