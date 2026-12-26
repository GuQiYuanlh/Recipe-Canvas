package dev.recipecanvas.recipe.compat.sfm;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "sfm_printing_press", modID = "sfm")
public final class PrintingPressEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("sfm:printing_press");
    private static final List<String> MATERIALS = List.of("form", "ink", "paper");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "印刷机", TYPE.getNamespace(), TYPE, TYPE));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "印刷", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var data = new Data();
        data.form = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("form")).getOrThrow());
        data.ink = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("ink")).getOrThrow());
        data.paper = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("paper")).getOrThrow());
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient form = RecipeIngredient.item(Items.WRITTEN_BOOK);
        @Persisted private RecipeIngredient ink = RecipeIngredient.tag("c:dyes/black");
        @Persisted private RecipeIngredient paper = RecipeIngredient.item(Items.BOOK);

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", TYPE.toString());
            var inputs = List.of(form, ink, paper);
            for (int index = 0; index < inputs.size(); index++) {
                json.add(MATERIALS.get(index), Ingredient.CODEC_NONEMPTY.encodeStart(ops, inputs.get(index).compile()).getOrThrow());
            }
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("sfm_printing_press_canvas", 140, 54);
            var labels = List.of("原稿", "油墨", "纸张");
            for (int index = 0; index < labels.size(); index++) {
                var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
                var label = Component.literal(labels.get(index));
                slot.style(style -> style.tooltips(label));
                panel.addChild(StationLayout.standardSlot(slot, "sfm_printing_" + MATERIALS.get(index), 24 + index * 36, 19));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            loadIngredientSlot(0, getData().form);
            loadIngredientSlot(1, getData().ink);
            loadIngredientSlot(2, getData().paper);
        }

        @Override public void save() {
            getData().form = getVisualIngredient(0);
            getData().ink = getVisualIngredient(1);
            getData().paper = getVisualIngredient(2);
        }
    }
}
