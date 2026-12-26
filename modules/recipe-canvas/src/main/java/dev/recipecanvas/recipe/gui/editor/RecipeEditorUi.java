package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventListener;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.recipe.data.RecipeEditorTypes;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.recipe.data.RecipeRemovalMode;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

public final class RecipeEditorUi {
    private RecipeEditorUi() {}
    private static UIElement box(FlexDirection direction) {
        var box = new UIElement();
        box.layout(shape -> shape.flexDirection(direction).minWidth(0));
        return box;
    }
    public static UIElement column() { return box(FlexDirection.COLUMN); }
    public static UIElement row() { return box(FlexDirection.ROW); }
    public static UIElement panelRoot() {
        return column().layout(box -> box.gapAll(5).paddingAll(4).heightPercent(100).widthPercent(100));
    }
    private static Component text(String key) {
        if (key == null) return Component.empty();
        if (!key.contains(".")) return Component.literal(key);
        return Component.translatableWithFallback(key,key.substring(key.lastIndexOf('.')+1).replace('_',' '));
    }
    public static Label label(Component value) {
        var line = new Label();
        line.setText(value);
        line.textStyle(font -> font.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL).textAlignHorizontal(Horizontal.LEFT));
        line.layout(size -> size.minWidth(0).widthPercent(100).height(13));
        return line;
    }
    public static Label sectionTitle(String title) {
        var line=label(text(title));
        line.layout(box->box.height(16));
        return line;
    }
    public static UIElement fieldGroup(String title, UIElement input, Component... help) {
        var group=column().layout(size->size.gapAll(2).widthPercent(100));
        if (title!=null && !title.isBlank()) group.addChild(label(text(title)));
        group.addChild(input);
        if (help.length!=0) group.style(options->options.tooltips(help));
        return group;
    }
    public static Button textButton(Component caption,IGuiTexture image,UIEventListener click) {
        var control=new Button().setOnClick(click).setText(caption);
        if (image!=null && image!=IGuiTexture.EMPTY) control.addPreIcon(image);
        control.textStyle(line->line.textWrap(TextWrap.HOVER_ROLL).textAlignHorizontal(Horizontal.LEFT));
        return control;
    }
    public static Button iconButton(IGuiTexture image,String help,UIEventListener handler) {
        var control=textButton(Component.empty(),image,handler);
        control.layout(size->size.width(18).height(18));
        control.style(options->options.tooltips(text(help)));
        return control;
    }
    public static <T> Selector<T> selector(List<T> values,T current,Function<T,Component> title,Consumer<T> picked) {
        var choices = new Selector<T>();
        choices.layout(shape->shape.height(18).widthPercent(100).minWidth(0));
        choices.setCandidateUIProvider(value->label(value==null?Component.literal("请选择"):title.apply(value)));
        choices.setCandidates(values);
        choices.setSelected(current,false);
        choices.setOnValueChanged(picked);
        return choices;
    }
    private static TextField initTextField(TextField input,String current,Consumer<String> listener) {
        input.layout(shape->shape.height(17).widthPercent(100).minWidth(0));
        input.setText(current==null?"":current,false);
        input.setTextResponder(listener);
        return input;
    }
    public static TextField textField(String initial,Consumer<String> write) { return initTextField(new TextField(),initial,write); }
    public static TextField resourceLocationField(ResourceLocation initial,Consumer<ResourceLocation> write) {
        var input=textField(initial==null?"":initial.toString(), raw->{
            var key=ResourceLocation.tryParse(raw);
            if (key!=null) write.accept(key);
        });
        input.setResourceLocationOnly();
        return input;
    }
    private static TextField number(Number value,Number min,Number max,boolean integer,Consumer<java.math.BigDecimal> commit) {
        var input=new SlotNumberField(integer,min.toString(),max.toString());
        return initTextField(input,value.toString(),raw -> {
            java.math.BigDecimal n;
            try { n=input.checkedValue(); }
            catch (IllegalArgumentException error) { return; }
            commit.accept(n);
        });
    }
    public static TextField intField(int current,int low,int high,Consumer<Integer> write) {
        return number(current,low,high,true,n->write.accept(n.intValue()));
    }
    public static TextField longField(long current,long low,long high,Consumer<Long> write) {
        return number(current,low,high,true,n->write.accept(n.longValue()));
    }
    public static TextField floatField(float current,float low,float high,Consumer<Float> write) {
        return number(current,low,high,false,n->write.accept(n.floatValue()));
    }
    public static TextField doubleField(double current,double low,double high,Consumer<Double> write) {
        return number(current,low,high,false,n->write.accept(n.doubleValue()));
    }
    public static Component productName(ItemStack result, String product) {
        return result.isEmpty() ? productName(product) : result.getHoverName();
    }

    public static Component removalName(RecipeEntry entry) {
        String target = entry.removalTarget();
        if (entry.getRemovalMode() == RecipeRemovalMode.ID) {
            var result = removalResult(entry);
            String original = dev.recipecanvas.kubejs.WorkbenchKubePlugin.originalProduct(entry.getRecipeId());
            if (!original.isEmpty()) return productName(original);
            return result.isEmpty() ? Component.literal("产物未知") : result.getHoverName();
        }
        if (target.startsWith("#")) return Component.literal(target);
        return productName(target);
    }

    public static IGuiTexture removalIcon(RecipeEntry entry) {
        if (entry.getRemovalMode() == RecipeRemovalMode.ID) {
            String original = dev.recipecanvas.kubejs.WorkbenchKubePlugin.originalProduct(entry.getRecipeId());
            return original.isEmpty() ? productIcon(removalResult(entry), "") : productIcon(ItemStack.EMPTY, original);
        }
        return productIcon(removalItem(entry.removalTarget()), "");
    }

    private static ItemStack removalResult(RecipeEntry entry) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return ItemStack.EMPTY;
        return level.getRecipeManager().byKey(entry.getRecipeId()).map(holder ->
                dev.recipecanvas.recipe.runtime.importer.RecipeImporter.copyResult(holder.value(), level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    public static ItemStack removalItem(String target) {
        var id = ResourceLocation.tryParse(target);
        return id == null ? ItemStack.EMPTY : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id)
                .map(net.minecraft.world.item.Item::getDefaultInstance).orElse(ItemStack.EMPTY);
    }

    public static Component productName(String product) {
        if (product.isEmpty()) return Component.empty();
        var id = ResourceLocation.tryParse(product.replaceFirst("^\\d+x\\s*", ""));
        if (id != null) {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id);
            if (item.isPresent()) return item.get().getDefaultInstance().getHoverName();
            var fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.getOptional(id);
            if (fluid.isPresent()) return fluid.get().getFluidType().getDescription();
        }
        return Component.literal(product);
    }

    public static IGuiTexture productIcon(ItemStack result, String product) {
        if (!result.isEmpty()) return new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(result.copyWithCount(1));
        if (product.isEmpty()) return null;
        var id = ResourceLocation.tryParse(product.replaceFirst("^\\d+x\\s*", ""));
        if (id == null) return null;
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id);
        if (item.isPresent()) return new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(item.get().getDefaultInstance());
        var fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.getOptional(id);
        return fluid.map(value -> new com.lowdragmc.lowdraglib2.gui.texture.FluidStackTexture(
                new net.neoforged.neoforge.fluids.FluidStack(value, 1000))).orElse(null);
    }
    public static <T> UIElement optionButtons(String labelKey, List<T> options, T selected,
                                              Function<T, Component> name, Consumer<T> change) {
        var buttons = row().layout(layout -> layout.widthPercent(100).gapAll(4)
                .flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
        for (var option : options) {
            var button = textButton(name.apply(option), null, event -> {
                if (!java.util.Objects.equals(selected, option)) change.accept(option);
            });
            button.layout(layout -> layout.minWidth(48).height(20));
            if (java.util.Objects.equals(selected, option)) button.addClass("selected");
            buttons.addChild(button);
        }
        return fieldGroup(labelKey, buttons);
    }
    public static Button recipeRow(Component text, @Nullable IGuiTexture icon, @Nullable ResourceLocation type, Component tooltip, Runnable action, Component... details) {
        var button = textButton(text, icon == null ? Icons.FILE : icon, event -> {
            if (event.button != 1) action.run();
        });
        button.addClass("workbench-recipe-row");
        button.layout(layout -> layout.widthPercent(100).height(22).minWidth(0).paddingHorizontal(4));
        button.setOverflowVisible(false);
        button.textStyle(style -> style.adaptiveWidth(false));
        button.text.layout(layout -> layout.flex(1).minWidth(0));
        button.text.setOverflowVisible(false);
        var tooltips = new java.util.ArrayList<Component>();
        tooltips.add(tooltip);
        tooltips.addAll(List.of(details));
        var title = type == null ? Component.empty() : RecipeEditorTypes.get(type).flatMap(value -> RecipeEditorTypes.getCategory(value.category()))
                .map(category -> category.displayName())
                .orElseGet(() -> Component.literal(net.neoforged.fml.ModList.get().getModContainerById(type.getNamespace())
                        .map(mod -> mod.getModInfo().getDisplayName()).orElse(type.getNamespace())));
        if (!title.getString().isBlank())
            tooltips.add(Component.translatable("recipe_canvas.editor.workstation").append(": ").append(title));
        button.style(style -> style.tooltips(tooltips.toArray(Component[]::new)));
        return button;
    }

    public static UIElement recipeRowActions(RecipeEditor editor, Button recipe, RecipeOperation operation, @Nullable Runnable duplicate, Runnable delete) {
        var row = row().addClass("recipe_entry_row").layout(layout -> layout.widthPercent(100).height(22).gapAll(2));
        row.addChild(recipe.layout(layout -> layout.flex(1).widthAuto().minWidth(0).heightPercent(100)));
        var more = dev.recipecanvas.client.WorkbenchTheme.icon(dev.recipecanvas.client.WorkbenchTheme.Glyph.MORE, "更多操作", () -> {});
        more.setId("workbench_recipe_more").layout(layout -> layout.width(22).heightPercent(100).paddingHorizontal(0).flexShrink(0));
        more.setDisplay(recipe.hasClass("selected"));
        more.style(style -> style.tooltips(Component.literal("更多操作 · 右键或 Shift+F10"),
                Component.translatable(operation.translatePrefix() + operation.name().toLowerCase(java.util.Locale.ROOT))));
        more.setOnClick(event -> editor.openRecipeMenu(more, operation, duplicate, delete));
        recipe.setFocusable(true);
        recipe.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            if (event.button != 1) return;
            event.stopPropagation();
            editor.openRecipeMenu(recipe, operation, duplicate, delete);
        });
        row.addEventListener(UIEvents.KEY_DOWN, event -> {
            if (event.keyCode != org.lwjgl.glfw.GLFW.GLFW_KEY_F10 || (event.modifiers & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) == 0) return;
            event.stopPropagation();
            editor.openRecipeMenu(recipe, operation, duplicate, delete);
        });
        return row.addChild(more);
    }

    public static TextField searchField(String value, Consumer<String> changed) {
        var field = textField(value, changed);
        return field.textFieldStyle(style -> style.placeholder(Component.literal("名称、拼音、ID 或 @模组")));
    }

    public static Button recipeTypeButton(dev.recipecanvas.recipe.data.RecipeEditorType initial,
            Consumer<dev.recipecanvas.recipe.data.RecipeEditorType> selected) {
        return recipeTypeButton(initial, false, selected);
    }

    public static Button recipeTypeButton(dev.recipecanvas.recipe.data.RecipeEditorType initial, boolean script,
            Consumer<dev.recipecanvas.recipe.data.RecipeEditorType> selected) {
        var button = dev.recipecanvas.client.WorkbenchTheme.button(RecipeEditorTypes.displayName(initial.id()), () -> {});
        button.setId("workbench_recipe_type_picker");
        button.setOnClick(event -> {
            var server = net.minecraft.client.Minecraft.getInstance().getSingleplayerServer();
            var scripts = script ? dev.recipecanvas.files.RecipeScriptDocument.recipeEvent(server) : null;
            var types = RecipeEditorTypes.availableCategories().stream()
                    .flatMap(category -> RecipeEditorTypes.availableInCategory(category.id()).stream())
                    .filter(type -> !dev.recipecanvas.RecipeCanvasMod.isResearchType(type.id()))
                    .filter(type -> scripts == null || scripts.getRecipeFunction(RecipeEditorTypes.serializerId(type.id()).toString()) != null)
                    .toList();
            dev.recipecanvas.recipe.gui.editor.MaterialPicker.showChoices(button.getModularUI(), "选择配方类型", types,
                    type -> {
                        var label = RecipeEditorTypes.displayName(type.id());
                        return "example".equals(dev.recipecanvas.recipe.data.RecipeTemplates.mode(type))
                                ? label.copy().append(" · 使用样例") : label;
                    }, type -> {
                        var category = RecipeEditorTypes.requireCategory(type.category());
                        return type.displayName().getString() + " " + type.id() + " " + category.displayName().getString()
                                + " " + category.ownerModId() + " " + category.ownerName().getString();
                    }, type -> new com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture(
                            RecipeEditorTypes.requireCategory(type.category()).workstationStack()), type -> {
                        button.setText(RecipeEditorTypes.displayName(type.id()));
                        selected.accept(type);
                    });
        });
        return button;
    }
    public static TextField checkedDecimal(String value, boolean integer, String max,
            Consumer<java.math.BigDecimal> check, Consumer<java.math.BigDecimal> changed) {
        var field = new SlotNumberField(integer, "0", max);
        field.check = check == null ? number -> {} : check;
        return initTextField(field, value, text -> {
            java.math.BigDecimal parsed;
            try { parsed = field.checkedValue(); }
            catch (IllegalArgumentException | IllegalStateException invalid) {
                field.style(style -> style.tooltips(Component.literal(String.valueOf(invalid.getMessage()))));
                return;
            }
            field.style(style -> style.tooltips(Component.empty()));
            changed.accept(parsed);
        });
    }

    public static void validateSlotNumbers(UIElement root) {
        root.selfAndAllChildren().filter(SlotNumberField.class::isInstance).map(SlotNumberField.class::cast)
                .filter(UIElement::isDisplayed).forEach(SlotNumberField::validate);
    }

    private static final class SlotNumberField extends TextField {
        private final java.math.BigDecimal min;
        private final java.math.BigDecimal max;
        private final boolean integer;
        private Consumer<java.math.BigDecimal> check;

        private SlotNumberField(boolean integer, String min, String max) {
            this.min = new java.math.BigDecimal(min);
            this.max = new java.math.BigDecimal(max);
            this.integer = integer;
        }

        private void validate() {
            checkedValue();
        }

        private java.math.BigDecimal checkedValue() {
            try {
                var raw = getRawText();
                if (check != null && !raw.matches("[+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) throw new NumberFormatException();
                var value = new java.math.BigDecimal(raw);
                if ((!integer || (check == null ? raw.matches("[+-]?\\d+") : value.stripTrailingZeros().scale() <= 0))
                        && value.compareTo(min) >= 0 && value.compareTo(max) <= 0) {
                    if (check != null) check.accept(value);
                    return value;
                }
            } catch (NumberFormatException ignored) { }
            catch (IllegalStateException invalid) { throw new IllegalArgumentException(invalid.getMessage(), invalid); }
            throw new IllegalArgumentException("请输入" + min + " ～ " + max + " 范围内的" + (integer ? "整数" : "数字"));
        }
    }

}
