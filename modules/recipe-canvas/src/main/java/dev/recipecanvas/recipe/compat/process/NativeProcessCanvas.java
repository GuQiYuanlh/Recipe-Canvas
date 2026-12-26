package dev.recipecanvas.recipe.compat.process;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.compat.process.NativeProcessEditor.Process;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.FluidIngredientKind;
import dev.recipecanvas.recipe.data.IngredientValueKind;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.NativeIngredientSlots;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.files.RecipeComponentJson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.*;

public final class NativeProcessCanvas extends FluidRecipeCanvas<NativeProcessEditor.Data> {
    private record Field(JsonElement owner, String key, JsonElement original) {
        Field(JsonElement owner, String key) {
            this(owner, key, owner instanceof JsonObject object ? object.get(key) : owner.getAsJsonArray().get(Integer.parseInt(key)));
        }

        JsonElement read() {
            var value = owner instanceof JsonObject object ? object.get(key) : owner.getAsJsonArray().get(Integer.parseInt(key));
            return value.isJsonNull() ? original : value;
        }

        void write(JsonElement value) {
            if (owner instanceof JsonObject object) object.add(key, value);
            else owner.getAsJsonArray().set(Integer.parseInt(key), value);
        }
    }

    private final Process process;
    private final NativeIngredientSlots materials = new NativeIngredientSlots(this, 9);
    private final RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
    private final List<Field> items = new ArrayList<>();
    private final List<Field> products = new ArrayList<>();
    private final List<Field> fluids = new ArrayList<>();
    private final List<Field> liquids = new ArrayList<>();

    public NativeProcessCanvas(NavigationView navigation, RecipeEntry entry) {
        super(navigation, entry);
        process = Process.find(entry.getType());
    }

    private JsonObject recipe() { return getData().document(); }

    @Override public boolean inlineRecipeProperties() { return true; }
    @Override protected boolean inlineSlotProperties(SlotSelection selection) {
        return selection.kind() == SlotSelection.Kind.FLUID || super.inlineSlotProperties(selection)
                || selection.kind() == SlotSelection.Kind.INGREDIENT;
    }

    private void collect(List<Field> fields, String key) {
        var value = recipe().get(key);
        if (value == null || value instanceof JsonObject object && object.size() == 0) return;
        if (value.isJsonArray()) {
            for (int index = 0; index < value.getAsJsonArray().size(); index++) fields.add(new Field(value, Integer.toString(index)));
        } else fields.add(new Field(recipe(), key));
    }

    private void channels() {
        items.clear(); products.clear(); fluids.clear(); liquids.clear();
        switch (process) {
            case PARADOX -> { collect(fluids, "input"); collect(items, "catalyst"); collect(liquids, "output"); }
            case REFORGE -> { collect(items, "catalyst"); collect(items, "input"); collect(products, "output"); }
            case ENDER -> collect(items, "input");
            case MYSTICAL -> collect(items, "ingredients");
            case SPAWNING -> { collect(items, "ingredient"); collect(items, "spawn_item"); }
            default -> { }
        }
    }

    @Override public UIElement createCanvas() {
        channels();
        int rows = Math.max((items.size() + 2) / 3 + fluids.size(), (products.size() + 2) / 3 + liquids.size());
        int height = Math.max(56, rows * 28 + 12);
        var panel = panel("process_" + process.type.getPath(), 202, height);
        int leftTop = (height - ((items.size() + 2) / 3 + fluids.size()) * 28) / 2;
        int rightTop = (height - ((products.size() + 2) / 3 + liquids.size()) * 28) / 2;
        for (int index = 0; index < items.size(); index++) panel.addChild(standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE),
                "process_input_" + index, 64 - index % 3 * 22, leftTop + 5 + index / 3 * 28));
        for (int index = 0; index < fluids.size(); index++) panel.addChild(at(createFluidInputSlot(index).setId("process_fluid_" + index),
                61, leftTop + 2 + (index + (items.size() + 2) / 3) * 28, 24, 24));
        if (process == Process.REFORGE) panel.addChild(standardSlot(createIngredientSlot(2, JEI_SLOT_SIZE), "process_reforge_result", 122, height / 2 - 9));
        else for (int index = 0; index < products.size(); index++) panel.addChild(standardSlot(createOutputSlot(index, JEI_SLOT_SIZE),
                "process_output_" + index, 122 + index % 3 * 22, rightTop + 5 + index / 3 * 28));
        for (int index = 0; index < liquids.size(); index++) panel.addChild(at(createFluidOutputSlot(index, 24).setId("process_liquid_" + index),
                120, rightTop + 2 + (index + (products.size() + 2) / 3) * 28, 24, 24));
        if (!products.isEmpty() || !liquids.isEmpty()) panel.addChild(arrow(91, height / 2 - 8));
        else panel.addChild(label(Component.literal(process.title), 96, height / 2 - 5, 104));
        return centered(panel);
    }

    private ItemStack stack(JsonElement value) {
        if (value.isJsonPrimitive()) return BuiltInRegistries.ITEM.get(ResourceLocation.parse(value.getAsString())).getDefaultInstance();
        return ItemStack.CODEC.parse(ops, value).getOrThrow();
    }

    private void writeStack(Field field, ItemStack next) {
        var previous = field.read();
        if (next.isEmpty()) { field.write(null); return; }
        if (ItemStack.matches(stack(previous), next)) { field.write(previous); return; }
        field.write(previous.isJsonPrimitive() ? new JsonPrimitive(BuiltInRegistries.ITEM.getKey(next.getItem()).toString())
                : RecipeComponentJson.encode(ItemStack.CODEC, ops, next));
    }

    private void loadItemOrTag(int index, Field field) {
        String value = field.read().getAsString();
        setVisualIngredient(index, value.startsWith("#") ? RecipeIngredient.tag(value.substring(1)) : RecipeIngredient.item(stack(field.read())));
    }

    private void saveItemOrTag(int index, Field field) {
        var value = getVisualIngredient(index);
        if (value.isEmpty()) { field.write(null); return; }
        if (value.getNativePredicate() != null || value.getComponentPredicate() != null)
            throw new IllegalArgumentException("重铸只接受物品 ID 或标签");
        field.write(new JsonPrimitive(value.getKind() == IngredientValueKind.TAG ? "#" + value.getTag()
                : BuiltInRegistries.ITEM.getKey(value.getItem().getItem()).toString()));
    }

    @Override public boolean ingredientHasCount(int index) {
        return process == Process.ENDER || process == Process.MYSTICAL;
    }

    private FluidIngredientData fluid(JsonObject source) {
        int amount = source.has("amount") ? source.get("amount").getAsInt() : 1000;
        if (source.has("tag")) return FluidIngredientData.tag(ResourceLocation.parse(source.get("tag").getAsString())).setAmount(amount);
        if (source.has("id")) return FluidIngredientData.fluid(FluidStack.CODEC.parse(ops, source).getOrThrow());
        var id = ResourceLocation.parse(source.get("fluid").getAsString());
        return FluidIngredientData.fluid(new FluidStack(BuiltInRegistries.FLUID.get(id), amount));
    }

    @Override public void load() {
        for (int index = 0; index < items.size(); index++) {
            var node = items.get(index).read();
            if (process == Process.REFORGE && index == 1) loadItemOrTag(index, items.get(index));
            else {
                materials.load(index, node);
                if (ingredientHasCount(index) && node instanceof JsonObject object && object.has("count"))
                    setVisualIngredient(index, getVisualIngredient(index).setCount(object.get("count").getAsInt()));
            }
        }
        if (process == Process.REFORGE) loadItemOrTag(2, products.getFirst());
        else for (int index = 0; index < products.size(); index++) setVisualOutput(index, stack(products.get(index).read()));
        for (int index = 0; index < fluids.size(); index++) setVisualFluidInput(index, fluid(fluids.get(index).read().getAsJsonObject()));
        for (int index = 0; index < liquids.size(); index++) setVisualFluidOutput(index, FluidStack.CODEC.parse(ops, liquids.get(index).read()).getOrThrow());
    }

    @Override public void save() {
        for (int index = 0; index < items.size(); index++) {
            var field = items.get(index);
            if (process == Process.REFORGE && index == 1) { saveItemOrTag(index, field); continue; }
            var node = materials.read(index);
            if (node == null) { field.write(null); continue; }
            if (ingredientHasCount(index)) {
                int count = getVisualIngredient(index).getCount();
                if (!(node instanceof JsonObject object)) throw new IllegalArgumentException("带数量的材料需要单一物品或标签");
                var copy = object.deepCopy();
                if (count != 1 || field.read().getAsJsonObject().has("count")) copy.addProperty("count", count);
                node = copy;
            }
            field.write(node);
        }
        if (process == Process.REFORGE) saveItemOrTag(2, products.getFirst());
        else for (int index = 0; index < products.size(); index++) writeStack(products.get(index), getVisualOutput(index).getItem());
        for (int index = 0; index < fluids.size(); index++) {
            var field = fluids.get(index);
            var previous = field.read().getAsJsonObject();
            var next = getVisualFluidInput(index);
            if (next.isEmpty()) { field.write(null); continue; }
            if (previous.has("id")) {
                field.write(FluidStack.matches(fluid(previous).getFluid(), next.getFluid()) ? previous : FluidStack.CODEC.encodeStart(ops, next.getFluid()).getOrThrow());
            } else {
                var copy = previous.deepCopy();
                if (next.getKind() == FluidIngredientKind.TAG) {
                    copy.remove("fluid"); copy.addProperty("tag", next.getTag().toString());
                } else {
                    copy.remove("tag"); copy.addProperty("fluid", BuiltInRegistries.FLUID.getKey(next.getFluid().getFluid()).toString());
                }
                if (previous.has("amount")) copy.addProperty("amount", next.getAmount());
                field.write(copy);
            }
        }
        for (int index = 0; index < liquids.size(); index++) {
            var field = liquids.get(index);
            var next = getVisualFluidOutput(index);
            if (next.isEmpty()) { field.write(null); continue; }
            field.write(FluidStack.matches(next, FluidStack.CODEC.parse(ops, field.read()).getOrThrow())
                    ? field.read() : FluidStack.CODEC.encodeStart(ops, next).getOrThrow());
        }
    }

    @Override public void buildIngredientProperties(UIElement content) {
        int index = selectedSlotIndex();
        if (process == Process.REFORGE) content.addChild(sectionTitle(index == 2 ? "重铸产物" : index == 1 ? "重铸材料" : "催化剂"));
        super.buildIngredientProperties(content);
    }

    @Override public void buildFluidProperties(UIElement content) {
        int index = selectedSlotIndex();
        if (index >= fluidOutputOffset()) { super.buildFluidProperties(content); return; }
        var source = fluids.get(index).read().getAsJsonObject();
        var value = getSelectedFluidInput();
        if (!source.has("id")) content.addChild(selector("流体匹配", List.of(FluidIngredientKind.values()), value.getKind(),
                FluidIngredientKind::displayName, this::setSelectedFluidIngredientKind));
        if (value.getKind() == FluidIngredientKind.TAG) content.addChild(PropertiesView.createFluidTagConfigurator(value,
                tag -> setSelectedFluidInput(value.setTag(tag.location()))));
        else content.addChild(PropertiesView.createFluidStackConfigurator("流体", value::getFluid,
                stack -> setSelectedFluidInput(FluidIngredientData.fluid(stack.copyWithAmount(value.getAmount()))), Runnable::run, false));
        if (source.has("amount")) content.addChild(intField("用量 (mB)", value.getAmount(), 1, Integer.MAX_VALUE,
                amount -> setSelectedFluidInput(getSelectedFluidInput().setAmount(amount))));
    }

    @Override public void buildRecipeProperties(UIElement content) {
        ProcessProperties.build(content, recipe());
    }
}
