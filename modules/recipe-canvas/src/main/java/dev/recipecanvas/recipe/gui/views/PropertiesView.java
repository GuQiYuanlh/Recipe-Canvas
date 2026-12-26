package dev.recipecanvas.recipe.gui.views;

import com.lowdragmc.lowdraglib2.configurator.ui.*;
import dev.recipecanvas.client.WorkbenchWorkspace;
import com.lowdragmc.lowdraglib2.gui.texture.FluidStackTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class PropertiesView extends UIElement {
    private final NavigationView navigationView;
    private final WorkBenchView workBenchView;
    private final UIElement summary = RecipeEditorUi.column();
    private final UIElement content = RecipeEditorUi.column();
    private final com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView parameters = new com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView();
    private boolean rebuilding;

    PropertiesView(NavigationView selection,WorkBenchView area) {
        navigationView=selection;
        workBenchView=area;
        setId("workbench_recipe_overview");
        WorkbenchWorkspace.inspectorSurface(this);
        layout(shape->shape.width(228).heightPercent(100).minHeight(0).flexShrink(0));
        summary.layout(box->box.gapAll(4).widthPercent(100));
        parameters.layout(box->box.flex(1).widthPercent(100).minHeight(0));
        parameters.horizontalScroller.setDisplay(false);
        content.layout(box->box.gapAll(5).widthPercent(100).flexShrink(0));
        parameters.addScrollViewChild(content);
        addChildren(summary,parameters);
    }
    void refresh() {
        if(rebuilding) return;
        rebuilding=true;
        try {
            content.clearAllChildren();
            summary.clearAllChildren();
            var entry=navigationView.getSelectedEntry();
            if(entry==null || entry.getOperation()==RecipeOperation.REMOVE) return;
            var selection=navigationView.getSlotSelection();
            if(selection.kind()==dev.recipecanvas.recipe.gui.editor.SlotSelection.Kind.RECIPE) {
                buildRecipeProperties(entry);
            } else if(workBenchView.getCanvas()!=null) {
                    var back = WorkbenchTheme.icon(WorkbenchTheme.Glyph.BACK, "返回配方属性", navigationView::selectRecipe);
                    back.setId("workbench_inspector_back");
                    var title = selection.kind() == dev.recipecanvas.recipe.gui.editor.SlotSelection.Kind.RESULT ? "产物" : "材料";
                    summary.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(6)
                            .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER)).addChildren(back,
                            RecipeEditorUi.sectionTitle(title + "槽 " + (selection.index() + 1))));
                    workBenchView.getCanvas().buildSlotProperties(content, selection);
            }
            parameters.setDisplay(!content.getChildren().isEmpty());
        } finally { rebuilding=false; }
    }
    private void buildRecipeProperties(RecipeEntry entry) {
        if (workBenchView.getCanvas() != null && !workBenchView.getCanvas().usesSharedProperties()) return;
        var identity = RecipeEditorUi.column().layout(layout -> layout.gapAll(6).widthPercent(100));
        var title = RecipeEditorUi.sectionTitle(entry.getOperation() == RecipeOperation.REPLACE ? "覆盖配方" : "配方属性")
                .layout(layout -> layout.flex(1));
        var header = RecipeEditorUi.row().layout(layout -> layout.gapAll(6).widthPercent(100)).addChild(title);
        summary.addChild(header);
        content.addChild(identity);
        UIElement type;
        if (entry.getData() instanceof RawRecipeData) {
            var serializer = RecipeEditorTypes.displayName(entry.getType());
            type = RecipeEditorUi.label(serializer).style(style -> style.tooltips(serializer))
                    .layout(layout -> layout.widthPercent(100).minWidth(0)).setOverflowVisible(false);
        } else {
            var current = navigationView.getSelectedRecipeType();
            type = RecipeEditorUi.recipeTypeButton(current, navigationView.editsScriptSource(), navigationView::setSelectedRecipeType);
        }
        identity.addChild(RecipeEditorUi.fieldGroup("recipe_canvas.config.entry.type", type)
                .layout(layout -> layout.widthPercent(100).minWidth(0)));
        if (entry.getOperation() == RecipeOperation.REPLACE) {
            var originalId = Component.literal(entry.getRecipeId().toString());
            identity.addChild(RecipeEditorUi.fieldGroup("继承的配方 ID", RecipeEditorUi.label(originalId)
                    .textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).adaptiveWidth(false))
                    .setId("workbench_recipe_inherited_id")
                    .layout(layout -> layout.widthPercent(100).minWidth(0)).setOverflowVisible(false)
                    .style(style -> style.tooltips(originalId))).layout(layout -> layout.widthPercent(100).minWidth(0)));
        }
        if (entry.getOperation() == RecipeOperation.REPLACE || entry.hasRemovalFilter()) {
            var condition = Component.literal(entry.getRemovalMode().label()
                    + (entry.hasRemovalFilter() ? " · " + entry.removalTarget() : ""));
            var removal = WorkbenchTheme.button("修改删除条件", () -> navigationView.editRemoval(entry));
            removal.setId("workbench_replace_removal");
            removal.layout(layout -> layout.width(78).flexShrink(0));
            removal.style(style -> style.tooltips(condition));
            header.addChild(removal);
        }
        if (entry.getOperation() == RecipeOperation.ADD) {
            var id = RecipeEditorUi.resourceLocationField(entry.isImplicitId() ? null : entry.getRecipeId(), value -> {});
            if (entry.isImplicitId()) id.textFieldStyle(style -> style.placeholder(Component.literal(entry.displayId())));
            id.setId("recipe_entry_id");
            Runnable commitId = () -> {
                var next = ResourceLocation.tryParse(id.getRawText());
                if (next != null) navigationView.renameEntry(entry, next);
                else if (!entry.isImplicitId() || !id.getRawText().isBlank()) navigationView.getProject().getEditor().notifyStatus("配方 ID 无效，已保留原 ID", true);
                id.setText(entry.isImplicitId() ? "" : entry.getRecipeId().toString(), false);
            };
            id.addEventListener(UIEvents.BLUR, event -> commitId.run());
            id.addEventListener(UIEvents.KEY_DOWN, event -> {
                if (event.keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                    id.setText(entry.isImplicitId() ? "" : entry.getRecipeId().toString(), false);
                    id.getModularUI().requestFocus(navigationView.getProject().getEditor());
                    event.stopPropagation();
                    return;
                }
                if (event.keyCode != org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && event.keyCode != org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) return;
                commitId.run();
                event.stopPropagation();
            });
            identity.addChild(RecipeEditorUi.fieldGroup("recipe_canvas.config.entry.recipe_id", id)
                    .layout(layout -> layout.widthPercent(100).minWidth(0)));
        }
        var canvas = workBenchView.getCanvas();
        if (canvas != null) {
            var editor = navigationView.getProject().getEditor();
            if (editor != null && entry.supportsResearch())
                content.addChild(WorkbenchTheme.button("研究关系…", () -> editor.showResearch(entry)).setId("workbench_research_links"));
            canvas.buildRecipeOverview(content);
            if (canvas.inlineRecipeProperties()) canvas.buildRecipeProperties(content);
            else if (canvas.hasAdvancedProperties()) content.addChild(WorkbenchTheme.button("更多属性…", () ->
                    workBenchView.editSlot(dev.recipecanvas.recipe.gui.editor.SlotSelection.ADVANCED))
                    .setId("workbench_recipe_advanced"));
        }
        if (entry.getType().toString().equals("minecraft:smelting") && dev.recipecanvas.RecipeCanvasMod.isMmcrLoaded()) {
            content.addChild(WorkbenchTheme.button("转为机器配方", () -> navigationView.convertSmelting(entry)));
        }
    }

    public static ItemSlot createItemStackConfigurator(String nameKey, Supplier<ItemStack> supplier, Consumer<ItemStack> consumer) {
        return createItemStackConfigurator(nameKey, supplier, stack -> true, consumer);
    }

    public static ItemSlot createItemStackConfigurator(String nameKey, Supplier<ItemStack> supplier,
            java.util.function.Predicate<ItemStack> filter, Consumer<ItemStack> consumer) {
        return createItemStackConfigurator(nameKey, supplier, filter, consumer, Runnable::run, true);
    }

    public static ItemSlot createItemStackConfigurator(String nameKey, Supplier<ItemStack> supplier,
            java.util.function.Predicate<ItemStack> filter, Consumer<ItemStack> consumer, Consumer<Runnable> activate, boolean clearable) {
        var slot = new ItemSlot().xeiPhantom().slotStyle(style -> style.showItemTooltips(true));
        var initial = supplier.get();
        slot.setItem(initial == null ? ItemStack.EMPTY : initial.copy(), false);
        slot.registerValueListener(stack -> {
            var chosen = stack == null ? ItemStack.EMPTY : stack;
            if (chosen.isEmpty() ? clearable : filter.test(chosen)) consumer.accept(chosen.copy());
            else slot.setItem(supplier.get(), false);
        });
        slot.layout(layout -> layout.width(24).height(24));
        slot.style(style -> style.tooltips(Component.translatable(nameKey), clearable
            ? Component.translatable("recipe_canvas.editor.material_picker.item_hint") : Component.literal("点击选择物品")));
        slot.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_DOWN, event -> {
            if (event.button == 0) {
                activate.accept(() -> MaterialPicker.showItems(slot.getModularUI(), filter, stack -> {
                    if (ItemStack.matches(slot.getValue(), stack)) consumer.accept(stack.copy());
                    else slot.setItem(stack, true);
                }));
                event.stopPropagation();
            }
            if (event.button == 1) {
                if (clearable) slot.setItem(ItemStack.EMPTY, true);
                event.stopPropagation();
            }
        });
        return slot;
    }

    public static UIElement createRecipeStackPicker(String name, Supplier<ItemStack> current,
                                                   Consumer<ItemStack> consumer) {
        var components = dev.recipecanvas.client.WorkbenchTheme.button("组件修改…", () -> {});
        components.setDisplay(!current.get().getComponentsPatch().isEmpty());
        components.setOnClick(event -> {
            var stack = current.get();
            var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                    com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
            var codec = net.minecraft.core.component.DataComponentPatch.CODEC;
            var json = codec.encodeStart(ops, stack.getComponentsPatch()).getOrThrow();
            dev.recipecanvas.client.WorkbenchDialogs.text(components, "物品组件修改", new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json), text -> {
                if (!ItemStack.matches(stack, current.get())) throw new IllegalStateException("物品已变化，请重新打开组件修改");
                var patch = codec.parse(ops, com.google.gson.JsonParser.parseString(text)).getOrThrow();
                var changed = new ItemStack(stack.getItem().builtInRegistryHolder(), stack.getCount(), patch);
                consumer.accept(changed);
                components.setDisplay(!patch.isEmpty());
            });
        });
        var slot = createItemStackConfigurator(name, current, stack -> {
            var previous = current.get();
            var updated = stack.isEmpty() ? stack : stack.copyWithCount(Math.max(1, previous.getCount()));
            consumer.accept(updated);
            components.setDisplay(!current.get().getComponentsPatch().isEmpty());
        });
        slot.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(current));
        return RecipeEditorUi.fieldGroup(name, RecipeEditorUi.row()
                .layout(layout -> layout.gapAll(4).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER))
                .addChildren(slot, components));
    }

    public static UIElement createCountedRecipeStackPicker(String name, Supplier<ItemStack> supplier,
                                                          Consumer<ItemStack> consumer, int max, String countId) {
        var initial = supplier.get();
        var count = RecipeEditorUi.intField(Math.max(1, initial.getCount()), 1, max,
                value -> consumer.accept(supplier.get().copyWithCount(value)));
        count.setId(countId);
        count.setActive(!initial.isEmpty());
        var picker = createRecipeStackPicker(name, supplier, value -> {
            consumer.accept(value);
            var stack = supplier.get();
            count.setText(Integer.toString(Math.max(1, stack.getCount())), false);
            count.setActive(!stack.isEmpty());
        });
        return RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(4)).addChildren(
                picker, RecipeEditorUi.fieldGroup("ldlib.gui.editor.configurator.count", count));
    }
    public static UIElement createBlockConfigurator(String nameKey, Supplier<Block> supplier, Consumer<Block> consumer) {
        return MaterialPicker.blockField(nameKey, () -> java.util.Objects.requireNonNullElse(supplier.get(), Blocks.AIR),
                block -> true, consumer);
    }

    public static UIElement createFluidStackConfigurator(String nameKey, Supplier<FluidStack> supplier, Consumer<FluidStack> consumer) {
        return createFluidStackConfigurator(nameKey, supplier, consumer, Runnable::run, true);
    }

    public static UIElement createFluidStackConfigurator(String nameKey, Supplier<FluidStack> supplier, Consumer<FluidStack> consumer,
                                                        Consumer<Runnable> activate, boolean clearable) {
        var slot = new FluidSlot().xeiPhantom().setAllowClickFilled(false).setAllowClickDrained(false)
                .slotStyle(style -> style.showFluidTooltips(true));
        var initial = supplier.get();
        slot.setFluid(initial == null ? FluidStack.EMPTY : initial.copy(), false);
        slot.registerValueListener(stack -> {
            if (!clearable && (stack == null || stack.isEmpty())) slot.setFluid(supplier.get(), false);
            else consumer.accept(stack == null ? FluidStack.EMPTY : stack.copy());
        });
        slot.layout(layout -> layout.width(24).height(24));
        slot.style(style -> style.tooltips(Component.translatable(nameKey), clearable
            ? Component.translatable("recipe_canvas.editor.material_picker.fluid_hint") : Component.literal("点击选择流体")));
        slot.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_DOWN, event -> {
            if (event.button == 0) {
                activate.accept(() -> MaterialPicker.showFluids(slot.getModularUI(), stack -> {
                    var previous = supplier.get();
                    slot.setFluid(previous == null || previous.isEmpty() ? stack : stack.copyWithAmount(previous.getAmount()), true);
                }));
                event.stopPropagation();
            }
            if (event.button == 1) {
                if (clearable) slot.setFluid(FluidStack.EMPTY, true);
                event.stopPropagation();
            }
        });
        return slot;
    }

    public static UIElement createItemTagConfigurator(ResourceLocation tagId, Consumer<TagKey<Item>> onUpdate) {
        return RecipeEditorUi.fieldGroup("recipe_canvas.config.ingredient.value.tag", MaterialPicker.tagField(
                "选择物品标签", BuiltInRegistries.ITEM, () -> itemTag(tagId), tag -> BuiltInRegistries.ITEM.getTag(tag)
                        .flatMap(items -> items.stream().findFirst()).map(item -> (IGuiTexture) new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(
                                item.value().getDefaultInstance())).orElse(IGuiTexture.EMPTY), onUpdate));
    }

    public static UIElement createFluidTagConfigurator(FluidIngredientData ingredient, Consumer<TagKey<Fluid>> onUpdate) {
        return RecipeEditorUi.fieldGroup("recipe_canvas.config.create.fluid_ingredient.tag", MaterialPicker.tagField(
                "选择流体标签", BuiltInRegistries.FLUID, () -> fluidTag(ingredient.getTag()), PropertiesView::fluidTagIcon, onUpdate));
    }
    public static TagKey<Item> itemTag(ResourceLocation key) { return TagKey.create(Registries.ITEM,key==null?defaultTag():key); }
    public static TagKey<Fluid> fluidTag(ResourceLocation key) { return TagKey.create(Registries.FLUID,key==null?defaultFluidTag():key); }
    public static ResourceLocation defaultTag() { return net.minecraft.tags.ItemTags.PLANKS.location(); }
    public static ResourceLocation defaultFluidTag() { return net.minecraft.tags.FluidTags.WATER.location(); }
    public static IGuiTexture fluidTagIcon(TagKey<Fluid> tag) {
        var values=FluidIngredientData.tag(tag.location()).getFluidStacks();
        return values.length==0?IGuiTexture.EMPTY:new FluidStackTexture(values[0]);
    }
    public static Block ingredientBlock(RecipeIngredient value) {
        return value.toStack().getItem() instanceof BlockItem block ? block.getBlock() : Blocks.AIR;
    }
    public static UIElement createItemAbilityConfigurator(String ability,Consumer<String> change) {
        return RecipeEditorUi.fieldGroup("工具能力",RecipeEditorUi.textField(ability,change));
    }
    public static <T extends UIElement> T removeCountConfig(T picker) {
        picker.selfAndAllChildren().filter(widget->"recipe_result_count".equals(widget.getId())).forEach(widget->widget.setDisplay(false));
        return picker;
    }
    public static UIElement createRgbColorConfigurator(String title,Supplier<Integer> value,Consumer<Integer> save) {
        return RecipeEditorUi.fieldGroup(title,RecipeEditorUi.textField(String.format("#%06X",value.get()&0xffffff),input->{
            if(input.matches("#?[a-fA-F0-9]{6}")) save.accept(Integer.parseInt(input.replace("#",""),16));
        }));
    }
}
