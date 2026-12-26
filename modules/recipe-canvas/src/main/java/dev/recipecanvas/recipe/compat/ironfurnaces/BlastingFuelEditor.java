package dev.recipecanvas.recipe.compat.ironfurnaces;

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
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

@LDLRegister(registry = RecipeAdapter.ID, name = "ironfurnaces_blasting_fuel", modID = "ironfurnaces")
public final class BlastingFuelEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("ironfurnaces:generator_blasting");
    private static final ResourceLocation AUGMENT = ResourceLocation.parse("ironfurnaces:augment_generator");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "高炉发电", TYPE.getNamespace(), TYPE, AUGMENT));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "高炉发电燃料", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var data = new Data();
        data.fuel = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("ingredient")).getOrThrow());
        data.energy = json.get("energy").getAsInt();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient fuel = RecipeIngredient.item(Items.REDSTONE);
        @Persisted private int energy = 10000;

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("ingredient", Ingredient.CODEC_NONEMPTY.encodeStart(ops, fuel.compile()).getOrThrow());
            json.addProperty("energy", energy);
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("ironfurnaces_blasting_fuel_canvas", 134, 50);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "ironfurnaces_blasting_fuel", 24, 16),
                    StationLayout.arrow(55, 16), StationLayout.at(createItemIcon(new ItemStack(BuiltInRegistries.ITEM.get(AUGMENT)), JEI_SLOT_SIZE), 92, 16, 18, 18));
            return StationLayout.centered(panel);
        }

        @Override public void load() { loadIngredientSlot(0, getData().fuel); }
        @Override public void save() { getData().fuel = getVisualIngredient(0); }

        @Override public void buildRecipeProperties(UIElement content) {
            content.addChild(intField("单份燃料产能", getData().energy, 1, Integer.MAX_VALUE, value -> getData().energy = value));
        }
    }
}
