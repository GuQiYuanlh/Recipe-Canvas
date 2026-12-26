package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.texture.FluidStackTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import dev.recipecanvas.recipe.compat.jei.JeiPickerBridge;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.Minecraft;
import dev.recipecanvas.client.WorkbenchSearch;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class MaterialPicker {
    private MaterialPicker() {}

    public static boolean isReady() {
        return dev.recipecanvas.recipe.RecipeRuntime.isModLoaded("jei") && JeiPickerBridge.ready();
    }

    public static boolean hasSearchFocus() {
        return isReady() && JeiPickerBridge.hasSearchFocus();
    }

    public static boolean isRecipeScreen(net.minecraft.client.gui.screens.Screen screen) {
        return isReady() && JeiPickerBridge.isRecipeScreen(screen);
    }

    public static void showRecipes(ItemStack stack) {
        if (isReady()) JeiPickerBridge.showRecipes(stack);
    }

    public static void showItems(ModularUI ui, Consumer<ItemStack> selected) {
        showItems(ui, stack -> true, selected);
    }

    public static void showItems(ModularUI ui, Predicate<ItemStack> filter, Consumer<ItemStack> selected) {
        showItemPicker(ui, isReady() ? "从配方侧栏选择物品" : "选择物品", filter, selected);
    }

    public static void showBlocks(ModularUI ui, Consumer<ItemStack> selected) {
        showBlocks(ui, block -> true, selected);
    }

    private static void showBlocks(ModularUI ui, Predicate<Block> allowed, Consumer<ItemStack> selected) {
        showItemPicker(ui, Component.translatable("recipe_canvas.editor.material_picker.block_title").getString(),
                stack -> stack.getItem() instanceof BlockItem item && allowed.test(item.getBlock()), selected);
    }

    private static void showItemPicker(ModularUI ui, String title, Predicate<ItemStack> allowed, Consumer<ItemStack> selected) {
        Predicate<ItemStack> valid = stack -> !stack.isEmpty() && allowed.test(stack);
        Function<ItemStack, ResourceLocation> id = stack -> BuiltInRegistries.ITEM.getKey(stack.getItem());
        Function<ItemStack, String> searchText = stack -> id.apply(stack) + " " + itemChoiceName(stack);
        boolean useJei = isReady();
        var choices = useJei ? List.<ItemStack>of()
                : BuiltInRegistries.ITEM.stream().map(item -> item.getDefaultInstance()).filter(valid).toList();
        show(ui, title, useJei, query -> useJei && isReady() ? JeiPickerBridge.items(valid)
                        : localMatches(choices, searchText, query),
                query -> {
                    var player = Minecraft.getInstance().player;
                    if (player == null) return List.of();
                    var items = player.getInventory();
                    var stacks = java.util.stream.IntStream.range(0, items.getContainerSize())
                            .mapToObj(items::getItem).filter(valid).map(ItemStack::copy).toList();
                    return localMatches(stacks, searchText, query);
                }, stack -> Component.literal(itemChoiceName(stack)), id, stack -> new ItemStackTexture(stack.copyWithCount(1)),
                stack -> selected.accept(stack.copy()));
    }

    private static final ResourceLocation HNN_DATA = ResourceLocation.parse("hostilenetworks:data");

    public static String itemChoiceName(ItemStack stack) {
        var name = stack.getHoverName().getString();
        if (dev.recipecanvas.recipe.RecipeRuntime.isModLoaded("ars_nouveau")) {
            var entity = ArsMaterialName.entityType(stack);
            if (entity != null) {
                return name + " · " + BuiltInRegistries.ENTITY_TYPE.getOptional(entity)
                        .map(type -> type.getDescription().getString()).orElse(entity.toString());
            }
        }
        var dataType = BuiltInRegistries.DATA_COMPONENT_TYPE.get(HNN_DATA);
        if (dataType == null || !stack.has(dataType)) return name;
        String model = stack.getItem().getName(stack).getString();
        if (!model.equals(name)) name += " · " + model;
        return name + " · " + Component.translatable("hostilenetworks.info.data", stack.get(dataType)).getString();
    }

    private static final class ArsMaterialName {
        private static ResourceLocation entityType(ItemStack stack) {
            var jar = stack.get(com.hollingsworth.arsnouveau.setup.registry.DataComponentRegistry.MOB_JAR.get());
            return jar == null ? null : jar.entityTag()
                    .map(tag -> ResourceLocation.tryParse(tag.getString("id"))).orElse(null);
        }
    }

    public static <T> void showChoices(ModularUI ui, String title, List<T> choices, Function<T, Component> name,
            Function<T, String> searchText, Function<T, IGuiTexture> icon, Consumer<T> selected) {
        show(ui, title, query -> localMatches(choices, searchText, query), null, name, null, icon, selected);
    }

    public static <T> List<T> localMatches(List<T> values, Function<T, String> searchText, String query) {
        return query.isBlank() ? values : values.stream().filter(value -> WorkbenchSearch.matchesQuery(searchText.apply(value), query)).toList();
    }

    public static <T> UIElement tagField(String title, net.minecraft.core.Registry<T> registry,
            Supplier<net.minecraft.tags.TagKey<T>> current, Function<net.minecraft.tags.TagKey<T>, IGuiTexture> icon,
            Consumer<net.minecraft.tags.TagKey<T>> selected) {
        return fieldButton(() -> Component.literal("#" + current.get().location()), (ui, accept) -> {
            var tags = registry.getTagNames().sorted(java.util.Comparator.comparing(tag -> tag.location().toString())).toList();
            showChoices(ui, title, tags, tag -> Component.literal("#" + tag.location()), tag -> "#" + tag.location(), icon, accept);
        }, selected);
    }

    public static UIElement blockField(String label, Supplier<Block> current, Predicate<Block> allowed, Consumer<Block> selected) {
        var registry = BuiltInRegistries.BLOCK;
        Supplier<Component> display = () -> current.get().getName();
        var choose = fieldButton(display, (ui, accept) -> showBlocks(ui, allowed,
                stack -> accept.accept(((BlockItem) stack.getItem()).getBlock())), selected);
        // Blocks without an item (such as portals and fire) have no JEI entry.
        var id = new Button().setText(Component.literal("ID")).setOnClick(event ->
                Dialog.stringEditorDialog("输入方块 ID", registry.getKey(current.get()).toString(), text -> {
                    var key = ResourceLocation.tryParse(text);
                    return key != null && registry.getOptional(key).filter(allowed).isPresent();
                }, text -> {
                    selected.accept(registry.get(ResourceLocation.parse(text)));
                    choose.setText(display.get());
                }).show(choose.getModularUI()));
        var row = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(3));
        row.addChildren(choose.layout(layout -> layout.widthAuto().flex(1)), id);
        return label == null || label.isBlank() ? row : RecipeEditorUi.fieldGroup(label, row);
    }

    public static <T> Button fieldButton(Supplier<Component> display, BiConsumer<ModularUI, Consumer<T>> picker, Consumer<T> selected) {
        var button = WorkbenchTheme.button(display.get(), () -> {});
        button.layout(layout -> layout.widthPercent(100).minWidth(0));
        button.textStyle(style -> style.textAlignHorizontal(com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL).adaptiveWidth(false));
        button.text.layout(layout -> layout.flex(1).minWidth(0));
        button.setOnClick(event -> picker.accept(button.getModularUI(), value -> {
            selected.accept(value);
            button.setText(display.get());
        }));
        return button;
    }

    public static void showFluids(ModularUI ui, Consumer<FluidStack> selected) {
        Function<FluidStack, ResourceLocation> id = stack -> BuiltInRegistries.FLUID.getKey(stack.getFluid());
        Function<FluidStack, String> searchable = stack -> id.apply(stack) + " " + stack.getHoverName().getString();
        boolean useJei = isReady();
        var choices = useJei ? List.<FluidStack>of() : BuiltInRegistries.FLUID.stream()
                .filter(fluid -> fluid.isSource(fluid.defaultFluidState()))
                .map(fluid -> new FluidStack(fluid, 1000)).filter(stack -> !stack.isEmpty()).toList();
        show(ui, useJei ? "从配方侧栏选择流体" : "选择流体", useJei, query -> useJei && isReady() ? JeiPickerBridge.fluids()
                        : localMatches(choices, searchable, query), null, FluidStack::getHoverName, id,
                stack -> new FluidStackTexture(stack.copyWithAmount(1000)), stack -> selected.accept(stack.copy()));
    }

    public static void showChemicals(ModularUI ui, Consumer<ResourceLocation> selected) {
        if (!dev.recipecanvas.recipe.RecipeRuntime.isModLoaded("mekanism")) return;
        if (isReady() && JeiPickerBridge.showChemicals(ui, selected)) return;
        var ids = Chemicals.choices();
        showChoices(ui, "选择化学品", ids, Chemicals::name, id -> id + " " + Chemicals.name(id).getString(),
                MaterialPicker::chemicalIcon, selected);
    }

    public static IGuiTexture chemicalIcon(ResourceLocation id) {
        return isReady() ? JeiPickerBridge.chemicalIcon(id) : com.lowdragmc.lowdraglib2.gui.texture.Icons.RESOURCE;
    }

    public static Component chemicalName(ResourceLocation id) {
        if (dev.recipecanvas.recipe.RecipeRuntime.isModLoaded("mekanism")) return Chemicals.name(id);
        return Component.literal(id.toString());
    }

    private static final class Chemicals {
        static List<ResourceLocation> choices() {
            var registry = mekanism.api.MekanismAPI.CHEMICAL_REGISTRY;
            return registry.keySet().stream().filter(id -> !id.equals(mekanism.api.MekanismAPI.EMPTY_CHEMICAL_KEY.location())).sorted().toList();
        }

        static Component name(ResourceLocation id) {
            return mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.getOptional(id)
                    .map(mekanism.api.chemical.Chemical::getTextComponent).orElse(Component.literal(id.toString()));
        }
    }

    public static <T> void show(ModularUI ui, String title, Function<String, List<T>> find,
            Function<String, List<T>> inventory, Function<T, Component> name, Function<T, ResourceLocation> id,
            Function<T, IGuiTexture> icon, Consumer<T> selected) {
        show(ui, title, false, find, inventory, name, id, icon, selected);
    }

    public static <T> void showJei(ModularUI ui, String title, Function<String, List<T>> find,
            Function<String, List<T>> inventory, Function<T, Component> name, Function<T, ResourceLocation> id,
            Function<T, IGuiTexture> icon, Consumer<T> selected) {
        show(ui, title, true, find, inventory, name, id, icon, selected);
    }

    private static <T> void show(ModularUI ui, String title, boolean useJei, Function<String, List<T>> find,
            Function<String, List<T>> inventory, Function<T, Component> name, Function<T, ResourceLocation> id,
            Function<T, IGuiTexture> icon, Consumer<T> selected) {
        var results = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).gapAll(2));
        var scroll = dev.recipecanvas.client.WorkbenchWorkspace.list(results);
        var progress = RecipeEditorUi.label(Component.literal(""));
        var dialog = new PickerDialog<>(useJei, find, inventory, name, id, icon, selected, results, progress, scroll);
        dialog.setTitle(title);
        dialog.setId("workbench_material_picker");
        dialog.overlay.layout(layout -> layout.heightPercent(86).maxHeight(320));
        dialog.contentContainer.layout(layout -> layout.flex(1).minHeight(0));
        dialog.searchField.setId("workbench_picker_search");
        dialog.addContent(dialog.searchField);
        var tools = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER).gapAll(4));
        tools.addChild(progress.layout(layout -> layout.flex(1).minWidth(0)));
        if (inventory != null) {
            var chest = RecipeEditorUi.iconButton(new ItemStackTexture(new ItemStack(Items.CHEST)), "从玩家背包选择", event -> {
                dialog.toggleInventory();
                if (dialog.inventoryOnly) event.currentElement.addClass("selected");
                else event.currentElement.removeClass("selected");
            });
            chest.setId("workbench_picker_inventory").layout(layout -> layout.width(22).height(20));
            tools.addChild(chest);
        }
        dialog.addContent(tools);
        dialog.addContent(scroll);
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("上一页", () -> dialog.page(-1)));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("下一页", () -> dialog.page(1)));
        dialog.addButton(dev.recipecanvas.client.WorkbenchTheme.button("关闭", dialog::close));
        dialog.setSearch(useJei ? dialog.readJeiSearch() : "");
        dialog.show(ui);
    }

    /** Render only the current page of the active ingredient source. */
    private static final class PickerDialog<T> extends Dialog {
        private static final int PAGE_SIZE = 48;
        private final boolean useJei;
        private final TextField searchField = RecipeEditorUi.searchField("", this::search);
        private final Function<String, List<T>> find;
        private final Function<String, List<T>> inventory;
        private final Function<T, Component> name;
        private final Function<T, ResourceLocation> id;
        private final ScrollerView scroll;
        private boolean inventoryOnly;
        private String inventoryQuery = "";
        private String lastJeiQuery;
        private final Function<T, com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture> icon;
        private final Consumer<T> selected;
        private final UIElement results;
        private final com.lowdragmc.lowdraglib2.gui.ui.elements.Label progress;
        private List<T> matches = List.of();
        private String query;
        private long startAt;
        private int page;
        private boolean pending;

        PickerDialog(boolean useJei, Function<String, List<T>> find, Function<String, List<T>> inventory,
                     Function<T, Component> name, Function<T, ResourceLocation> id,
                     Function<T, IGuiTexture> icon, Consumer<T> selected, UIElement results,
                     com.lowdragmc.lowdraglib2.gui.ui.elements.Label progress, ScrollerView scroll) {
            this.useJei = useJei;
            this.find = find;
            this.inventory = inventory;
            this.name = name;
            this.id = id;
            this.icon = icon;
            this.selected = selected;
            this.results = results;
            this.progress = progress;
            this.scroll = scroll;
        }

        void toggleInventory() {
            if (inventoryOnly) inventoryQuery = query;
            inventoryOnly = !inventoryOnly;
            if (useJei) setSearch(inventoryOnly ? inventoryQuery : readJeiSearch());
            else requestSearch(0);
        }

        private void setSearch(String text) {
            searchField.setText(text, false);
            query = text;
            requestSearch(0);
        }

        private String readJeiSearch() {
            lastJeiQuery = JeiPickerBridge.searchText();
            return lastJeiQuery;
        }

        private void search(String text) {
            if (text.equals(query)) return;
            query = text;
            requestSearch(text.isEmpty() ? 0 : 50_000_000L);
        }

        private boolean usesJei() { return useJei && !inventoryOnly && isReady(); }
        private void requestSearch(long delay) {
            pending = true;
            page = 0;
            startAt = System.nanoTime() + delay;
            progress.setText(Component.literal("检索中…"));
            results.setActive(false);
        }
        @Override public void screenTick() {
            super.screenTick();
            boolean sharedSearch = usesJei();
            if (sharedSearch) {
                String previous = lastJeiQuery;
                String current = readJeiSearch();
                if (!current.equals(previous)) setSearch(current);
            }
            if (!pending || System.nanoTime() < startAt) return;
            pending = false;
            try {
                if (sharedSearch) {
                    JeiPickerBridge.setSearchText(query);
                    readJeiSearch();
                }
                matches = (inventoryOnly ? inventory : find).apply(query);
            } catch (RuntimeException error) {
                matches = List.of(); results.clearAllChildren(); results.setActive(false);
                progress.setText(Component.literal("搜索失败：" + error.getMessage()));
                return;
            }
            publish();
        }

        private void page(int delta) {
            if (pending) return;
            int next = Math.max(0, Math.min(page + delta, Math.max(0, (matches.size() - 1) / PAGE_SIZE)));
            if (next != page) { page = next; publish(); }
        }
        private void publish() {
            results.clearAllChildren();
            scroll.verticalScroller.setValue(0f);
            int from = page * PAGE_SIZE, to = Math.min(matches.size(), from + PAGE_SIZE);
            for (T value : matches.subList(from, to)) {
                var button = new Button().addPreIcon(icon.apply(value)).setText(name.apply(value))
                    .setOnClick(event -> { if (!pending) { close(); selected.accept(value); } })
                    .textStyle(style -> style.textAlignHorizontal(com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal.LEFT)
                            .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL).adaptiveWidth(false));
                button.text.layout(layout -> layout.flex(1).minWidth(0));
                button.text.setOverflowVisible(false);
                if (id != null) button.style(style -> style.tooltips(Component.literal(id.apply(value).toString())));
                button.setId("workbench_material_picker_result").layout(layout -> layout.widthPercent(100).height(20));
                results.addChild(button);
            }
            if (matches.isEmpty()) results.addChild(RecipeEditorUi.label(Component.literal("没有匹配条目")));
            progress.setText(Component.literal((inventoryOnly ? "背包 · " : "") + matches.size() + " 项 · 第 " + (page + 1) + "/" + Math.max(1, (matches.size() + PAGE_SIZE - 1) / PAGE_SIZE) + " 页"));
            results.setActive(true);
        }
    }
}
