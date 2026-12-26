package dev.recipecanvas.recipe.compat.cucumber;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.vanilla.ShapedCraftingRecipeData;
import dev.recipecanvas.recipe.data.vanilla.ShapelessCraftingRecipeData;
import dev.recipecanvas.recipe.data.vanilla.VanillaRecipeEditorTypes;
import dev.recipecanvas.recipe.gui.canvas.vanilla.ShapedCraftingCanvas;
import dev.recipecanvas.recipe.gui.canvas.vanilla.ShapelessCraftingCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "cucumber_crafting", modID = "cucumber")
public final class CucumberCraftingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation NO_MIRROR = id("shaped_no_mirror");
    private static final ResourceLocation SHAPED_TAG = id("shaped_tag");
    private static final ResourceLocation SHAPELESS_TAG = id("shapeless_tag");
    private static final ResourceLocation TRANSFER_COMPONENTS = id("shaped_transfer_components");
    private static final ResourceLocation TRANSFER_DAMAGE = id("shaped_transfer_damage");
    private static final List<ResourceLocation> SHAPED = List.of(NO_MIRROR, SHAPED_TAG, TRANSFER_COMPONENTS, TRANSFER_DAMAGE);
    private static final ResourceLocation DEFAULT_TAG = ResourceLocation.withDefaultNamespace("planks");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var type : SHAPED) registerEditorType(RecipeEditorType.of(type, VanillaRecipeEditorTypes.CRAFTING_TABLE,
                type.toString(), ShapedData.class, ShapedCanvas.class));
        registerEditorType(RecipeEditorType.of(SHAPELESS_TAG, VanillaRecipeEditorTypes.CRAFTING_TABLE,
                SHAPELESS_TAG.toString(), ShapelessTagData.class, ShapelessTagCanvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return holder.value() instanceof ShapedRecipe && SHAPED.contains(type)
                || holder.value() instanceof ShapelessRecipe && SHAPELESS_TAG.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = holder.value();
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
        var base = RecipeImporter.VANILLA_HANDLER.tryImport(holder, provider).entry();
        var nativeJson = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), recipe).getOrThrow().getAsJsonObject();
        if (SHAPELESS_TAG.equals(type)) {
            ShapelessCraftingRecipeData common = base.getData();
            var data = new ShapelessTagData();
            data.setCategory(common.getCategory()).setGroup(common.getGroup()).setIngredients(common.getIngredients()).setResult(common.getResult());
            data.output.read(nativeJson.getAsJsonObject("result"));
            return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
        }
        ShapedCraftingRecipeData common = base.getData();
        var data = new ShapedData();
        data.setCategory(common.getCategory()).setGroup(common.getGroup()).setPattern(common.getPattern()).setKey(common.getKey())
                .setShowNotification(common.getShowNotification()).setResult(common.getResult());
        if (SHAPED_TAG.equals(type)) data.output.read(nativeJson.getAsJsonObject("result"));
        if (TRANSFER_COMPONENTS.equals(type)) data.transferSlot = nativeJson.get("transfer_slot").getAsInt();
        if (TRANSFER_DAMAGE.equals(type)) data.transferComponents = nativeJson.has("transfer_components")
                && nativeJson.get("transfer_components").getAsBoolean();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("cucumber", path); }

    private static Recipe<?> compile(Recipe<?> vanilla, ResourceLocation type, TagOutput output, ShapedData shaped) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
        var json = Recipe.CODEC.encodeStart(ops, vanilla).getOrThrow().getAsJsonObject();
        json.addProperty("type", type.toString());
        if (output != null && output.tag != null) json.add("result", output.write());
        if (TRANSFER_COMPONENTS.equals(type)) json.addProperty("transfer_slot", shaped.transferSlot);
        if (TRANSFER_DAMAGE.equals(type)) json.addProperty("transfer_components", shaped.transferComponents);
        return Recipe.CODEC.parse(ops, json).getOrThrow();
    }

    private static void buildTagOutput(UIElement content, TagOutput output, Runnable refresh, Runnable plainResult) {
        content.addChild(ShapedCraftingCanvas.switchField("按标签选择产物", output.tag != null,
                enabled -> output.tag = enabled ? DEFAULT_TAG : null, refresh));
        if (output.tag == null) {
            plainResult.run();
        } else {
            content.addChildren(PropertiesView.createItemTagConfigurator(output.tag, tag -> {
                output.tag = tag.location();
                refresh.run();
            }), ShapedCraftingCanvas.intField("ldlib.gui.editor.configurator.count", output.count, 1, 99,
                    count -> { output.count = count; refresh.run(); }));
        }
    }

    public static final class TagOutput implements com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
        @Persisted private ResourceLocation tag;
        @Persisted private int count = 1;

        void read(JsonObject result) {
            tag = result.has("tag") ? ResourceLocation.parse(result.get("tag").getAsString()) : null;
            count = result.has("count") ? result.get("count").getAsInt() : 1;
        }

        JsonObject write() {
            var result = new JsonObject();
            result.addProperty("tag", tag.toString());
            result.addProperty("count", count);
            return result;
        }

        ItemStack basis(ItemStack stack) {
            return stack.isEmpty() && tag != null ? new ItemStack(Items.CRAFTING_TABLE) : stack;
        }

        ItemStack preview(ItemStack stack) {
            return tag == null ? stack : dev.recipecanvas.recipe.data.RecipeIngredient.tag(tag).setCount(count).toStack();
        }
    }

    public static final class ShapedData extends ShapedCraftingRecipeData {
        @Persisted private TagOutput output = new TagOutput();
        @Persisted private int transferSlot;
        @Persisted private boolean transferComponents;

        @Override public Recipe<?> compile(ResourceLocation type) {
            var original = getResult();
            setResult(output.basis(original));
            try { return CucumberCraftingEditor.compile(super.compile(type), type, output, this); }
            finally { setResult(original); }
        }
    }

    public static final class ShapelessTagData extends ShapelessCraftingRecipeData {
        @Persisted private TagOutput output = new TagOutput();

        @Override public Recipe<?> compile(ResourceLocation type) {
            var original = getResult();
            setResult(output.basis(original));
            try { return CucumberCraftingEditor.compile(super.compile(type), type, output, null); }
            finally { setResult(original); }
        }
    }

    public static final class ShapedCanvas extends ShapedCraftingCanvas {
        public ShapedCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void load() {
            super.load();
            refreshOutput();
        }

        private void refreshOutput() {
            var data = (ShapedData) getData();
            setVisualOutput(0, data.output.preview(data.getResult()));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = (ShapedData) getData();
            if (entry.isType(TRANSFER_COMPONENTS)) {
                content.addChild(intField("继承组件的材料槽", data.transferSlot + 1, 1, 9, slot -> data.transferSlot = slot - 1));
            }
            if (entry.isType(TRANSFER_DAMAGE)) {
                content.addChild(switchField("同时继承组件", data.transferComponents, enabled -> data.transferComponents = enabled));
            }
        }

        @Override public void buildResultProperties(UIElement content) {
            if (entry.isType(SHAPED_TAG)) buildTagOutput(content, ((ShapedData) getData()).output,
                    () -> { refreshOutput(); reloadProperties(); }, () -> super.buildResultProperties(content));
            else super.buildResultProperties(content);
        }

        @Override public void buildRemainderProperties(UIElement content) {}
    }

    public static final class ShapelessTagCanvas extends ShapelessCraftingCanvas {
        public ShapelessTagCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void load() {
            super.load();
            refreshOutput();
        }

        private void refreshOutput() {
            var data = (ShapelessTagData) getData();
            setVisualOutput(0, data.output.preview(data.getResult()));
        }

        @Override public void buildResultProperties(UIElement content) {
            buildTagOutput(content, ((ShapelessTagData) getData()).output,
                    () -> { refreshOutput(); reloadProperties(); }, () -> super.buildResultProperties(content));
        }
    }
}
