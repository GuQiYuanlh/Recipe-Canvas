package dev.recipecanvas.recipe.compat.farmingforblockheads;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.blay09.mods.farmingforblockheads.api.FarmingForBlockheadsAPI;
import net.blay09.mods.farmingforblockheads.api.Payment;
import net.blay09.mods.farmingforblockheads.recipe.MarketRecipe;
import net.blay09.mods.farmingforblockheads.registry.MarketCategoryRegistry;
import net.blay09.mods.farmingforblockheads.registry.MarketPresetRegistry;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.Optional;

@LDLRegister(registry = RecipeAdapter.ID, name = "market_recipe", modID = "farmingforblockheads")
public final class MarketEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("farmingforblockheads:market");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        var title = TYPE.toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(TYPE, title, TYPE.getNamespace(), TYPE, TYPE));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && holder.value().getType() == FarmingForBlockheadsAPI.getMarketRecipeType()
                && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var recipe = new MarketRecipe(new ItemStack(Items.WHEAT_SEEDS), ResourceLocation.parse("farmingforblockheads:other"),
                    ResourceLocation.withDefaultNamespace("crops"), Optional.empty(), Optional.empty(), 0);
            document(Recipe.CODEC.encodeStart(ops(), recipe).getOrThrow().getAsJsonObject());
        }

        private boolean usesPresetPrice() {
            return !document().has("payment");
        }

        private void setPrice(RecipeIngredient price) {
            var payment = usesPresetPrice() ? new JsonObject() : document().getAsJsonObject("payment").deepCopy();
            payment.add("ingredient", Ingredient.CODEC_NONEMPTY.encodeStart(ops(), price.compile()).getOrThrow());
            payment.addProperty("count", price.getCount());
            document().add("payment", payment);
        }

        private Optional<ItemStack> icon() {
            return document().has("icon") ? Optional.of(ItemStack.CODEC.parse(ops(), document().get("icon")).getOrThrow()) : Optional.empty();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("farmingforblockheads_market_canvas", 140, 55);
            var icon = createExtraItemSlot(JEI_SLOT_SIZE, Component.literal("商品图标"));
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "market_payment", 18, 17),
                    StationLayout.arrow(49, 17),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "market_product", 82, 17),
                    StationLayout.standardSlot(icon, "market_cover", 107, 17));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var market = (MarketRecipe) getData().compile(TYPE);
            setVisualOutput(0, market.getResultItem(Platform.getFrozenRegistry()));
            extraItemSlots[0].setItem(getData().icon().orElse(ItemStack.EMPTY), false);
            loadPayment(market.getPaymentOrDefault());
        }

        private void loadPayment(Payment payment) {
            if (payment == null || payment.ingredient().isEmpty()) { setVisualIngredient(0, RecipeIngredient.empty()); return; }
            try { loadIngredientSlot(0, RecipeImporter.importIngredient(payment.ingredient()).setCount(payment.count())); }
            catch (RecipeImportException ignored) { loadIngredientSlot(0, RecipeIngredient.fromPredicate(payment.ingredient()).setCount(payment.count())); }
        }

        @Override public void save() {
            var json = getData().document();
            var output = getVisualOutput(0).getItem();
            if (output.isEmpty()) throw new IllegalArgumentException("请选择商品");
            var result = new JsonObject();
            result.addProperty("item", BuiltInRegistries.ITEM.getKey(output.getItem()).toString());
            result.addProperty("count", output.getCount());
            json.add("result", result);
            if (json.has("payment")) {
                var payment = getVisualIngredient(0);
                if (payment.isEmpty()) throw new IllegalArgumentException("请选择付款材料");
                getData().setPrice(payment);
            }
        }

        private void setIcon(ItemStack stack) {
            var json = getData().document();
            if (stack.isEmpty()) json.remove("icon");
            else json.add("icon", ItemStack.CODEC.encodeStart(ops(), stack.copyWithCount(1)).getOrThrow());
            extraItemSlots[0].setItem(stack.copyWithCount(1), false);
        }

        @Override public boolean ingredientHasCount(int index) { return true; }

        @Override public void buildIngredientProperties(UIElement content) {
            if (!getData().usesPresetPrice()) { super.buildIngredientProperties(content); return; }
            content.addChild(switchField("使用商品预设的价格", true, usePreset -> { if (!usePreset) overridePayment(); }));
        }

        @Override public void buildExtraItemProperties(UIElement content) {
            content.addChild(PropertiesView.createItemStackConfigurator("商品图标", () -> getData().icon().orElse(ItemStack.EMPTY), this::setIcon));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            var market = (MarketRecipe) getData().compile(TYPE);
            var categories = MarketCategoryRegistry.INSTANCE;
            var categoryIds = new ArrayList<>(categories.getAll().keySet().stream().sorted().toList());
            if (!categoryIds.contains(market.getCategory())) categoryIds.add(market.getCategory());
            var presets = new ArrayList<>(MarketPresetRegistry.INSTANCE.getEntries().stream().map(java.util.Map.Entry::getKey).sorted().toList());
            if (!presets.contains(market.getPreset())) presets.add(market.getPreset());
            content.addChildren(selector("市场分类", categoryIds, market.getCategory(), key -> FarmingForBlockheadsAPI.getMarketCategory(key).map(category -> category.tooltip())
                            .orElseGet(() -> Component.literal(key.toString())), key -> json.addProperty("category", key.toString())),
                    selector("商品预设", presets, market.getPreset(), key -> Component.literal(key.toString()), key -> {
                        json.addProperty("preset", key.toString());
                        if (getData().usesPresetPrice()) loadPayment(((MarketRecipe) getData().compile(TYPE)).getPaymentOrDefault());
                    }),
                    intField("排序位置", market.getSortIndex(), Integer.MIN_VALUE, Integer.MAX_VALUE, value -> json.addProperty("sortIndex", value)),
                    switchField("使用商品预设的价格", getData().usesPresetPrice(), usePreset -> {
                        if (!usePreset) overridePayment();
                        else {
                            json.remove("payment");
                            loadPayment(((MarketRecipe) getData().compile(TYPE)).getPaymentOrDefault());
                            reloadProperties();
                        }
                    }));
        }

        private void overridePayment() {
            var selected = getVisualIngredient(0);
            if (selected.isEmpty()) selected = RecipeIngredient.item(Items.EMERALD);
            getData().setPrice(selected);
            loadPayment(((MarketRecipe) getData().compile(TYPE)).getPaymentOrDefault());
            reloadProperties();
        }
    }
}
