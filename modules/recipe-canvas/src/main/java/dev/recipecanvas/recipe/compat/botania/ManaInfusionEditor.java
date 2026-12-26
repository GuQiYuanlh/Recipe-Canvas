package dev.recipecanvas.recipe.compat.botania;

import com.google.gson.JsonParser;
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
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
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
import net.minecraft.world.level.block.Blocks;
import velrondevs.botania.common.crafting.ManaInfusionRecipe;
import velrondevs.botania.common.crafting.StateIngredientHelper;

@LDLRegister(registry = RecipeAdapter.ID, name = "botania_mana_infusion", modID = "botania")
public final class ManaInfusionEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("botania", "mana_infusion");
    private static final ResourceLocation WORKSTATION = ResourceLocation.fromNamespaceAndPath("botania", "mana_pool");
    private static final String TITLE = "recipe_canvas.botania.mana_infusion";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, TITLE, "botania", TYPE, WORKSTATION));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, TITLE, InfusionData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof ManaInfusionRecipe
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = (ManaInfusionRecipe) holder.value();
        var data = new InfusionData();
        data.input = RecipeImporter.importIngredient(recipe.getIngredients().getFirst());
        data.output = recipe.getResultItem(provider).copy();
        data.mana = recipe.getManaToConsume();
        data.group = recipe.getGroup();
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var definition = Recipe.CODEC.encodeStart(ops, recipe).getOrThrow().getAsJsonObject();
        if (definition.has("catalyst")) data.catalyst = definition.get("catalyst").toString();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(data));
    }

    public static final class InfusionData implements RecipeBody {
        @Persisted private RecipeIngredient input = RecipeIngredient.item(Items.IRON_INGOT);
        @Persisted private ItemStack output = new ItemStack(Items.GOLD_INGOT);
        @Persisted private int mana = 3000;
        @Persisted private String group = "";
        @Persisted private String catalyst = "";

        private velrondevs.botania.api.recipe.StateIngredient catalyst() {
            if (catalyst.isEmpty()) return null;
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            return StateIngredientHelper.CODEC.parse(ops, JsonParser.parseString(catalyst)).getOrThrow();
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (input.isEmpty() || output.isEmpty()) throw new IllegalArgumentException("Mana infusion requires input and output items");
            return new ManaInfusionRecipe(output.copy(), input.compile(), mana, group, catalyst());
        }
    }

    public static final class Canvas extends RecipeCanvas<InfusionData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("botania_mana_infusion_canvas", 146, 75);
            var catalyst = createExtraItemSlot(JEI_SLOT_SIZE, net.minecraft.network.chat.Component.translatable("recipe_canvas.botania.catalyst"));
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "botania_mana_input", 25, 19),
                    StationLayout.standardSlot(catalyst, "botania_mana_catalyst", 64, 45), StationLayout.arrow(62, 20),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "botania_mana_output", 103, 19));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            loadIngredientSlot(0, getData().input);
            setVisualOutput(0, getData().output);
            showCatalyst();
        }

        private void showCatalyst() {
            var catalyst = getData().catalyst();
            var stacks = catalyst == null ? java.util.List.<ItemStack>of() : catalyst.getDisplayedStacks();
            extraItemSlots[0].setItem(stacks.isEmpty() ? ItemStack.EMPTY : stacks.getFirst().copy(), false);
        }

        @Override public void save() {
            getData().input = getVisualIngredient(0);
            getData().output = getVisualOutput(0).getItem();
        }

        @Override public void buildExtraItemProperties(UIElement content) {
            var data = getData();
            content.addChildren(PropertiesView.createBlockConfigurator("recipe_canvas.botania.catalyst",
                    () -> {
                        var catalyst = data.catalyst();
                        return catalyst == null ? Blocks.AIR : catalyst.getDisplayed().stream().findFirst().map(state -> state.getBlock()).orElse(Blocks.AIR);
                    }, block -> {
                        var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
                        data.catalyst = block == Blocks.AIR ? "" : StateIngredientHelper.CODEC.encodeStart(ops, StateIngredientHelper.of(block)).getOrThrow().toString();
                        showCatalyst();
                    }), RecipeEditorUi.textButton(net.minecraft.network.chat.Component.translatable("recipe_canvas.botania.remove_catalyst"), null, event -> {
                        data.catalyst = "";
                        showCatalyst();
                        reloadProperties();
                    }));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            content.addChildren(intField("recipe_canvas.botania.mana", data.mana, 0, Integer.MAX_VALUE, value -> data.mana = value),
                    RecipeEditorUi.fieldGroup("recipe_canvas.botania.group", RecipeEditorUi.textField(data.group, value -> data.group = value)));
        }
    }
}
