package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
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

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_mass_injection", modID = "anvilcraft")
public final class MassInjectionEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("anvilcraft", "mass_inject");
    private static final ResourceLocation WORKSTATION = ResourceLocation.withDefaultNamespace("anvil");
    private static final String TITLE = "recipe_canvas.anvilcraft.mass_inject";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, TITLE, "anvilcraft", TYPE, WORKSTATION));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, TITLE, InjectionData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var recipe = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var data = new InjectionData();
        data.input = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, recipe.get("ingredient")).getOrThrow());
        data.mass = recipe.get("mass").getAsInt();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class InjectionData implements RecipeBody {
        @Persisted private RecipeIngredient input = RecipeIngredient.item(Items.IRON_INGOT);
        @Persisted private int mass = 100;

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (input.isEmpty()) throw new IllegalArgumentException("Mass injection requires an input");
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var recipe = new JsonObject();
            recipe.addProperty("type", TYPE.toString());
            recipe.add("ingredient", Ingredient.CODEC_NONEMPTY.encodeStart(ops, input.compile()).getOrThrow());
            recipe.addProperty("mass", mass);
            return Recipe.CODEC.parse(ops, recipe).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<InjectionData> {
        private Label massLabel;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("anvilcraft_mass_injection_canvas", 140, 55);
            massLabel = StationLayout.label(Component.literal(Integer.toString(getData().mass)), 83, 22, 53);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "anvilcraft_mass_injection_input", 22, 18),
                    StationLayout.arrow(53, 19), massLabel);
            return StationLayout.centered(panel);
        }

        @Override public void load() { loadIngredientSlot(0, getData().input); }

        @Override public void save() { getData().input = getVisualIngredient(0); }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            content.addChild(intField("recipe_canvas.anvilcraft.mass", data.mass, 1, Integer.MAX_VALUE, value -> {
                data.mass = value;
                massLabel.setText(Component.literal(Integer.toString(value)));
            }));
        }
    }
}
