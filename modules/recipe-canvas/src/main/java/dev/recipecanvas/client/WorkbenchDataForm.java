package dev.recipecanvas.client;

import com.google.gson.*;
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

/** Typed editing of ordinary recipes. Optional integrations provide their own field controls. */
public class WorkbenchDataForm extends UIElement {
    protected JsonElement value;
    private final Consumer<JsonElement> changed;
    public WorkbenchDataForm(JsonElement value, Consumer<JsonElement> changed) {
        this(value,changed,false);
    }
    protected WorkbenchDataForm(JsonElement data, Consumer<JsonElement> listener, boolean defer) {
        value=data.deepCopy();
        changed=listener;
        layout(box->box.widthPercent(100).flexShrink(0).gapAll(5));
        if(!defer) rebuild();
    }
    protected void addMember(UIElement body, JsonElement data, java.util.Map.Entry<String,JsonElement> entry) {
        body.addChild(field(entry.getKey(),entry.getValue(),next->data.getAsJsonObject().add(entry.getKey(),next)));
    }
    protected final void rebuild() {
        clearAllChildren();
        addChild(field("", value, next -> value = next));
    }
    protected final void notifyChange() { changed.accept(value.deepCopy()); }

    private UIElement field(String name, JsonElement data, Consumer<JsonElement> set) {
        if (data.isJsonObject()) {
            var body = column().layout(layout -> layout.widthPercent(100).gapAll(5));
            data.getAsJsonObject().entrySet().forEach(entry -> {
                addMember(body, data, entry);
            });
            return name.isEmpty() || name.equals("item") || name.equals("stack") ? body : fieldGroup(caption(name), body);
        }
        if (data.isJsonArray()) {
            var array = data.getAsJsonArray();
            var body = column().layout(layout -> layout.widthPercent(100).gapAll(5));
            for (int i = 0; i < array.size(); i++) {
                int index = i;
                body.addChild(column().layout(layout -> layout.widthPercent(100).gapAll(3)).addChildren(
                    row().layout(layout -> layout.gapAll(4)).addChildren(label(Component.translatable("recipe_canvas.machine.pool.array_entry", i + 1)).layout(layout -> layout.flex(1).minWidth(40)),
                        WorkbenchTheme.icon(WorkbenchTheme.Glyph.COPY, Component.translatable("recipe_canvas.machine.action.copy"), () -> { array.add(array.get(index).deepCopy()); notifyChange(); rebuild(); }),
                        WorkbenchTheme.icon(WorkbenchTheme.Glyph.DELETE, Component.translatable("recipe_canvas.machine.action.delete"), () -> { array.remove(index); notifyChange(); rebuild(); })),
                    field(name.equals("items") ? "items" : "", array.get(i), next -> array.set(index, next))));
            }
            body.addChild(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.pool.add_array_entry"), () -> {
                array.add(array.isEmpty() ? new JsonPrimitive("") : array.get(array.size() - 1).deepCopy()); notifyChange(); rebuild();
            }));
            return name.isEmpty() ? body : fieldGroup(caption(name), body);
        }
        if (data.isJsonNull()) return fieldGroup(caption(name), textField("", text -> {
            if (text.isBlank()) { set.accept(JsonNull.INSTANCE); notifyChange(); return; }
            try { set.accept(new JsonPrimitive(new java.math.BigDecimal(text))); notifyChange(); } catch (NumberFormatException ignored) { }
        }).setNumbersOnlyDouble(-Double.MAX_VALUE, Double.MAX_VALUE));
        var primitive = data.getAsJsonPrimitive();
        UIElement input;
        if (primitive.isBoolean()) return dev.recipecanvas.recipe.gui.canvas.RecipeCanvas.switchField(caption(name), primitive.getAsBoolean(), next -> { set.accept(new JsonPrimitive(next)); notifyChange(); });
        else if (primitive.isNumber()) input = textField(primitive.getAsString(), text -> {
            if (text.isBlank()) { set.accept(JsonNull.INSTANCE); notifyChange(); return; }
            try { set.accept(new JsonPrimitive(new java.math.BigDecimal(text))); notifyChange(); } catch (NumberFormatException ignored) { }
        }).setNumbersOnlyDouble(-Double.MAX_VALUE, Double.MAX_VALUE);
        else if (name.equals("type")) return new UIElement().setDisplay(false);
        else if (name.equals("io")) input = selector(List.of("input", "output"), primitive.getAsString(), io -> Component.translatable("recipe_canvas.machine.value." + io), next -> { set.accept(new JsonPrimitive(next)); notifyChange(); });
        else if (name.equals("fluid") || name.equals("id") && isFluid(primitive.getAsString())) {
            String[] selected = {primitive.getAsString()};
            input = PropertiesView.createFluidStackConfigurator("recipe_canvas.machine.field.select_fluid", () -> {
                var id = ResourceLocation.tryParse(selected[0]);
                return id == null ? net.neoforged.neoforge.fluids.FluidStack.EMPTY : new net.neoforged.neoforge.fluids.FluidStack(BuiltInRegistries.FLUID.get(id), 1);
            }, stack -> { if (!stack.isEmpty()) { selected[0] = BuiltInRegistries.FLUID.getKey(stack.getFluid()).toString(); set.accept(new JsonPrimitive(selected[0])); notifyChange(); } }, Runnable::run, false);
        }
        else if (name.equals("items") || name.equals("item") || name.equals("id") && isItem(primitive.getAsString())) {
            String[] selected = {primitive.getAsString()};
            input = PropertiesView.createItemStackConfigurator("recipe_canvas.machine.field.select_item", () -> {
                var id = ResourceLocation.tryParse(selected[0]);
                return id == null ? net.minecraft.world.item.ItemStack.EMPTY : BuiltInRegistries.ITEM.get(id).getDefaultInstance();
            }, stack -> true, stack -> { if (!stack.isEmpty()) { selected[0] = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); set.accept(new JsonPrimitive(selected[0])); notifyChange(); } }, Runnable::run, false);
        } else if (primitive.getAsString().contains("\n") || primitive.getAsString().length() > 80 || name.toLowerCase(java.util.Locale.ROOT).matches(".*(description|tooltip|comment|message|lore|text).*")) {
            String[] draft = {primitive.getAsString()};
            input = WorkbenchDialogs.textButton("recipe_canvas.machine.action.edit_text", () -> draft[0], text -> {
                draft[0] = text; set.accept(new JsonPrimitive(text)); notifyChange();
            });
        } else input = textField(primitive.getAsString(), text -> { set.accept(new JsonPrimitive(text)); notifyChange(); });
        return name.isEmpty() || name.equals("item") || name.equals("items") || name.equals("fluid") || name.equals("id") ? input : fieldGroup(caption(name), input);
    }

    private static boolean isItem(String value) {
        var id = ResourceLocation.tryParse(value); return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }
    protected static boolean isFluid(String value) {
        var id = ResourceLocation.tryParse(value); return id != null && BuiltInRegistries.FLUID.containsKey(id);
    }
    public static String caption(String key) {
        String mmcr = "recipe_canvas.machine.field." + key, common = "recipe_canvas.field." + key;
        return net.minecraft.client.resources.language.I18n.exists(mmcr) ? mmcr
                : net.minecraft.client.resources.language.I18n.exists(common) ? common : key;
    }
}
