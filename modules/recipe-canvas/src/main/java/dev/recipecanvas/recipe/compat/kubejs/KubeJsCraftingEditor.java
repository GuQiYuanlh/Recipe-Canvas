package dev.recipecanvas.recipe.compat.kubejs;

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
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.latvian.mods.kubejs.recipe.special.KubeJSCraftingRecipe;
import dev.latvian.mods.kubejs.recipe.special.ShapedKubeJSRecipe;
import dev.latvian.mods.kubejs.recipe.special.ShapelessKubeJSRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

@LDLRegister(registry = RecipeAdapter.ID, name = "kubejs_crafting", modID = "kubejs")
public final class KubeJsCraftingEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation SHAPED = ResourceLocation.fromNamespaceAndPath("kubejs", "shaped");
    private static final ResourceLocation SHAPELESS = ResourceLocation.fromNamespaceAndPath("kubejs", "shapeless");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerEditorType(RecipeEditorType.of(SHAPED, VanillaRecipeEditorTypes.CRAFTING_TABLE,
                "recipe_canvas.editor.type.minecraft.crafting_shaped", ShapedData.class, ShapedCanvas.class));
        registerEditorType(RecipeEditorType.of(SHAPELESS, VanillaRecipeEditorTypes.CRAFTING_TABLE,
                "recipe_canvas.editor.type.minecraft.crafting_shapeless", ShapelessData.class, ShapelessCraftingCanvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return SHAPED.equals(type) && holder.value() instanceof ShapedKubeJSRecipe
                || SHAPELESS.equals(type) && holder.value() instanceof ShapelessKubeJSRecipe;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var base = RecipeImporter.VANILLA_HANDLER.tryImport(holder, provider).entry();
        var recipe = (KubeJSCraftingRecipe) holder.value();
        String actions = modifiers(recipe, provider);
        if (recipe instanceof ShapedKubeJSRecipe shaped) {
            ShapedCraftingRecipeData common = base.getData();
            var data = new ShapedData();
            data.setGroup(common.getGroup()).setCategory(common.getCategory()).setPattern(common.getPattern())
                    .setKey(common.getKey()).setResult(common.getResult()).setShowNotification(common.getShowNotification());
            data.mirror = shaped.kjs$getMirror();
            data.modifiers = actions;
            return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), SHAPED).setData(data));
        }
        ShapelessCraftingRecipeData common = base.getData();
        var data = new ShapelessData();
        data.setGroup(common.getGroup()).setCategory(common.getCategory()).setIngredients(common.getIngredients()).setResult(common.getResult());
        data.modifiers = actions;
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), SHAPELESS).setData(data));
    }

    private static String modifiers(KubeJSCraftingRecipe recipe, HolderLookup.Provider provider) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var source = Recipe.CODEC.encodeStart(ops, (Recipe<?>) recipe).getOrThrow().getAsJsonObject();
        var modifiers = new com.google.gson.JsonObject();
        for (var name : java.util.List.of("kubejs:ingredient_actions", "kubejs:modify_result")) {
            if (source.has(name)) modifiers.add(name, source.get(name));
        }
        return modifiers.toString();
    }

    private static Recipe<?> compileKubeJs(Recipe<?> vanilla, ResourceLocation type, String modifiers, boolean mirror) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
        var source = Recipe.CODEC.encodeStart(ops, vanilla).getOrThrow().getAsJsonObject();
        source.addProperty("type", type.toString());
        if (SHAPED.equals(type)) source.addProperty("kubejs:mirror", mirror);
        com.google.gson.JsonParser.parseString(modifiers).getAsJsonObject().entrySet()
                .forEach(field -> source.add(field.getKey(), field.getValue()));
        return Recipe.CODEC.parse(ops, source).getOrThrow();
    }

    public static final class ShapedData extends ShapedCraftingRecipeData {
        @Persisted private boolean mirror = true;
        @Persisted private String modifiers = "{}";

        @Override public Recipe<?> compile(ResourceLocation type) {
            return compileKubeJs(super.compile(type), type, modifiers, mirror);
        }
    }

    public static final class ShapelessData extends ShapelessCraftingRecipeData {
        @Persisted private String modifiers = "{}";

        @Override public Recipe<?> compile(ResourceLocation type) {
            return compileKubeJs(super.compile(type), type, modifiers, true);
        }
    }

    public static final class ShapedCanvas extends ShapedCraftingCanvas {
        public ShapedCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = (ShapedData) getData();
            content.addChild(switchField("recipe_canvas.kubejs.mirror", data.mirror, value -> data.mirror = value));
        }

        @Override public void buildRemainderProperties(UIElement content) {}
    }
}
