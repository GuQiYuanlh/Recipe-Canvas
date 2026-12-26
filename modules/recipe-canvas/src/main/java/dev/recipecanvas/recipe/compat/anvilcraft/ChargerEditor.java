package dev.recipecanvas.recipe.compat.anvilcraft;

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

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_charger", modID = "anvilcraft")
public final class ChargerEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("anvilcraft:charger_charging");
    private static final ResourceLocation CHARGER = ResourceLocation.parse("anvilcraft:charger");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "铁砧充放电", TYPE.getNamespace(), TYPE, CHARGER));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "铁砧充放电", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var data = new Data();
        data.input = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("ingredient")).getOrThrow());
        data.result = ItemStack.CODEC.parse(ops, json.get("result")).getOrThrow();
        data.power = json.get("power").getAsInt();
        data.time = json.get("time").getAsInt();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient input = RecipeIngredient.item(Items.REDSTONE);
        @Persisted private ItemStack result = new ItemStack(Items.GLOWSTONE_DUST);
        @Persisted private int power = -64;
        @Persisted private int time = 200;

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("ingredient", Ingredient.CODEC_NONEMPTY.encodeStart(ops, input.compile()).getOrThrow());
            json.add("result", ItemStack.CODEC.encodeStart(ops, result).getOrThrow());
            json.addProperty("power", power);
            json.addProperty("time", time);
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("anvilcraft_charger_canvas", 130, 50);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "anvilcraft_charger_input", 23, 16),
                    StationLayout.arrow(54, 16), StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "anvilcraft_charger_result", 91, 16));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            loadIngredientSlot(0, getData().input);
            setVisualOutput(0, getData().result);
        }

        @Override public void save() {
            getData().input = getVisualIngredient(0);
            getData().result = getVisualOutput(0).getItem();
        }

        @Override public void buildRecipeOverview(UIElement content) {
            var data = getData();
            content.addChildren(intField("电网功率", data.power, Integer.MIN_VALUE, Integer.MAX_VALUE, value -> data.power = value),
                    intField("处理时间（刻）", data.time, 1, Integer.MAX_VALUE, value -> data.time = value));
        }
    }
}
