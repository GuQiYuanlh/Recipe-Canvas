package dev.recipecanvas.recipe.compat.apotheosis;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.data.vanilla.ShapedKeyEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.ShapedGridHelper;
import dev.recipecanvas.recipe.gui.canvas.vanilla.BasicRecipeCanvasFactory;
import dev.recipecanvas.recipe.gui.editor.RecipeGridFactory;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.shadowsoffire.apotheosis.item.PotionCharmItem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "apotheosis_potion_charm", modID = "apotheosis")
public final class PotionCharmEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("apotheosis:potion_charm_crafting");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "药水护符", TYPE.getNamespace(), TYPE, ResourceLocation.withDefaultNamespace("crafting_table")));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "药水护符", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            document(JsonParser.parseString("""
                    {"type":"apotheosis:potion_charm_crafting","pattern":["BBB","PPP","BBB"],
                    "key":{"B":{"item":"minecraft:blaze_powder"},"P":{"item":"minecraft:potion"}}}
                    """).getAsJsonObject());
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        private ItemSlot preview;
        private Holder<Potion> potion = Potions.STRENGTH;
        private ShapedGridHelper.Grid original;
        private List<ItemStack> lastSample = List.of();

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var grid = RecipeGridFactory.borderedGrid(3, 3, SLOT_SIZE, (index, row, column) -> createIngredientSlot(index, SLOT_SIZE));
            preview = new ItemSlot();
            preview.setId("apotheosis_charm_preview");
            preview.slotStyle(style -> style.showItemTooltips(true));
            preview.layout(layout -> layout.width(OUTPUT_SLOT_SIZE).height(OUTPUT_SLOT_SIZE));
            return BasicRecipeCanvasFactory.createCraftingCanvas(grid, preview).setId("apotheosis_charm_canvas");
        }

        @Override public void load() {
            var json = getData().document();
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var keys = new ArrayList<ShapedKeyEntry>();
            for (var entry : json.getAsJsonObject("key").entrySet()) {
                var nativeIngredient = Ingredient.CODEC_NONEMPTY.parse(ops, entry.getValue()).getOrThrow();
                RecipeIngredient ingredient;
                try { ingredient = RecipeImporter.importIngredient(nativeIngredient); }
                catch (RecipeImportException unsupported) { ingredient = RecipeIngredient.fromPredicate(nativeIngredient); }
                keys.add(ShapedKeyEntry.of(entry.getKey().charAt(0), ingredient));
            }
            var rows = json.getAsJsonArray("pattern").asList().stream().map(value -> value.getAsString()).toList();
            original = new ShapedGridHelper.Grid(rows, keys);
            ShapedGridHelper.loadGrid(this, rows, keys, 3, 3, 3);
            lastSample = List.of();
        }

        private JsonObject editedPattern() {
            var json = getData().document();
            if (ShapedGridHelper.matchesGrid(this, original.pattern(), original.key(), 3, 3, 3)) return json;
            var pattern = ShapedGridHelper.saveGrid(this, 3, 3, 3);
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var rows = new JsonArray();
            pattern.pattern().forEach(rows::add);
            var key = new JsonObject();
            pattern.key().forEach(entry -> key.add(entry.getSymbol(), Ingredient.CODEC_NONEMPTY.encodeStart(ops, entry.compileIngredient()).getOrThrow()));
            var updated = json.deepCopy();
            updated.add("pattern", rows);
            updated.add("key", key);
            return updated;
        }

        @Override public void save() {
            var updated = editedPattern();
            if (updated == getData().document()) return;
            original = ShapedGridHelper.saveGrid(this, 3, 3, 3);
            getData().document(updated);
        }

        @Override public void screenTick() {
            super.screenTick();
            var level = Minecraft.getInstance().level;
            if (level == null || original == null) return;
            var sample = new ArrayList<ItemStack>(9);
            var potionStack = PotionContents.createItemStack(Items.POTION, potion);
            boolean changed = lastSample.isEmpty();
            for (int index = 0; index < 9; index++) {
                var ingredient = getVisualIngredient(index);
                var stack = ingredient.isEmpty() ? ItemStack.EMPTY : ingredient.compile().test(potionStack) ? potionStack : ingredient.toStack();
                sample.add(stack);
                if (!changed && !ItemStack.matches(stack, lastSample.get(index))) changed = true;
            }
            if (!changed) return;
            lastSample = sample;
            var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
            var recipe = Recipe.CODEC.parse(ops, editedPattern()).result().orElse(null);
            var input = CraftingInput.ofPositioned(3, 3, sample).input();
            preview.setItem(recipe instanceof CraftingRecipe crafting && crafting.matches(input, level)
                    ? crafting.assemble(input, level.registryAccess()) : ItemStack.EMPTY, false);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var registry = BuiltInRegistries.POTION;
            var fallback = Potions.STRENGTH.unwrapKey().orElseThrow().location();
            var choices = registry.holders().filter(PotionCharmItem::isValidPotion).map(holder -> holder.key().location()).toList();
            content.addChild(RecipeSearchComponents.catalog("预览用药水", () -> potion.unwrapKey().orElseThrow().location(),
                    value -> potion = registry.getHolder(value).orElseThrow(), () -> lastSample = List.of(), choices,
                    value -> Component.translatable(Potion.getName(registry.getHolder(value).map(holder -> (Holder<Potion>) holder),
                            "item.minecraft.potion.effect.")), fallback));
        }
    }
}
