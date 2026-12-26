package dev.recipecanvas.recipe.compat.botania;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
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
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import velrondevs.botania.api.BotaniaAPI;
import velrondevs.botania.common.crafting.BotanicalBreweryRecipe;
import velrondevs.botania.common.crafting.ElvenTradeRecipe;
import velrondevs.botania.common.crafting.LexiconElvenTradeRecipe;
import velrondevs.botania.common.crafting.PetalsRecipe;
import velrondevs.botania.common.crafting.RecipeTerraPlate;
import velrondevs.botania.common.crafting.RunicAltarRecipe;
import velrondevs.botania.common.crafting.recipe.HeadRecipe;
import velrondevs.botania.module.botaniaextras.crafting.TreeSuffusionRecipe;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "botania_workshops", modID = "botania")
public final class BotaniaWorkshopEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "botania";
    private static final ResourceLocation RUNIC = id("runic_altar");
    private static final ResourceLocation PETAL = id("petal_apothecary");
    private static final ResourceLocation TERRA = id("terra_plate");
    private static final ResourceLocation TRADE = id("elven_trade");
    private static final ResourceLocation HEAD = id("runic_altar_head");
    private static final ResourceLocation BREW = id("brew");
    private static final ResourceLocation TREE = id("tree_suffusion");
    private static final ResourceLocation LEXICON = id("elven_trade_lexicon");
    private static final int INPUT_SLOTS = 16;
    private static final int TRADE_OUTPUTS = 8;

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(RUNIC, RUNIC);
        register(PETAL, id("apothecary_default"));
        register(TERRA, TERRA);
        register(TRADE, id("alfheim_portal"));
        register(BREW, id("brewery"));
        register(TREE, id("tree_suffusion"));
        registerEditorType(RecipeEditorType.of(HEAD, RUNIC, "符文祭坛头颅", WorkshopData.class, Canvas.class));
        registerEditorType(RecipeEditorType.of(LEXICON, TRADE, "精灵辞典交易", WorkshopData.class, Canvas.class));
    }

    private void register(ResourceLocation type, ResourceLocation workstation) {
        var title = workstation.toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(type, title, MOD_ID, type, workstation));
        registerEditorType(RecipeEditorType.of(type, type, title, WorkshopData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return RUNIC.equals(type) && holder.value() instanceof RunicAltarRecipe
                || PETAL.equals(type) && holder.value() instanceof PetalsRecipe
                || TERRA.equals(type) && holder.value() instanceof RecipeTerraPlate
                || TRADE.equals(type) && holder.value() instanceof ElvenTradeRecipe
                || HEAD.equals(type) && holder.value() instanceof HeadRecipe
                || BREW.equals(type) && holder.value() instanceof BotanicalBreweryRecipe
                || TREE.equals(type) && holder.value() instanceof TreeSuffusionRecipe
                || LEXICON.equals(type) && holder.value() instanceof LexiconElvenTradeRecipe;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var recipe = holder.value();
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
        var data = new WorkshopData();
        if (LEXICON.equals(type)) return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
        data.inputs = new ArrayList<>(RecipeImporter.importIngredientList(recipe.getIngredients(), INPUT_SLOTS));
        if (recipe instanceof ElvenTradeRecipe trade) {
            if (trade.getOutputs().size() > TRADE_OUTPUTS) throw new IllegalArgumentException("Trade outputs exceed canvas capacity");
            data.outputs = new ArrayList<>(trade.getOutputs().stream().map(ItemStack::copy).toList());
        } else {
            data.outputs = new ArrayList<>(List.of(recipe.getResultItem(provider).copy()));
        }
        if (recipe instanceof RunicAltarRecipe altar) {
            data.mana = altar.getManaUsage();
            data.returnRunes = altar.returnsRunes();
        } else if (recipe instanceof RecipeTerraPlate plate) {
            data.mana = plate.getMana();
        } else if (recipe instanceof PetalsRecipe petals) {
            data.reagent = RecipeImporter.importIngredient(petals.getReagent());
        } else if (recipe instanceof BotanicalBreweryRecipe brewery) {
            data.brew = BotaniaAPI.instance().getBrewRegistry().getKey(brewery.getBrew());
        } else if (recipe instanceof TreeSuffusionRecipe tree) {
            data.treeOutput = tree.getOutputState();
            data.mana = tree.getMana();
            data.throttle = tree.getThrottle();
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    public static final class WorkshopData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>(List.of(RecipeIngredient.item(Items.IRON_INGOT)));
        @Persisted private List<ItemStack> outputs = new ArrayList<>(List.of(new ItemStack(Items.GOLD_INGOT)));
        @Persisted private RecipeIngredient reagent = RecipeIngredient.tag("botania:seed_apothecary_reagent");
        @Persisted private int mana = 2000;
        @Persisted private boolean returnRunes = true;
        @Persisted private ResourceLocation brew = id("speed");
        @Persisted private BlockState treeOutput = Blocks.OAK_SAPLING.defaultBlockState();
        @Persisted private int throttle = 70;

        @Override public void applyDefaultData(ResourceLocation type) {
            if (HEAD.equals(type)) outputs = new ArrayList<>(List.of(new ItemStack(Items.PLAYER_HEAD)));
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (LEXICON.equals(type)) return new LexiconElvenTradeRecipe();
            if (inputs.isEmpty()) throw new IllegalArgumentException("至少需要一种加工材料");
            var ingredients = inputs.stream().map(RecipeIngredient::compile).toArray(Ingredient[]::new);
            if (BREW.equals(type)) return new BotanicalBreweryRecipe(BotaniaAPI.instance().getBrewRegistry().getOptional(brew).orElseThrow(), ingredients);
            if (TREE.equals(type)) return new TreeSuffusionRecipe(treeOutput, mana, throttle, List.of(ingredients));
            if (outputs.isEmpty()) throw new IllegalArgumentException("至少需要一个加工产物");
            var result = outputs.getFirst().copy();
            if (RUNIC.equals(type)) return new RunicAltarRecipe(result, mana, ingredients).setReturnRunes(returnRunes);
            if (HEAD.equals(type)) return new HeadRecipe(result, mana, ingredients);
            if (TERRA.equals(type)) return new RecipeTerraPlate(mana, NonNullList.of(Ingredient.EMPTY, ingredients), result);
            if (PETAL.equals(type)) return new PetalsRecipe(result, reagent.compile(), ingredients);
            if (TRADE.equals(type)) return new ElvenTradeRecipe(outputs.stream().map(ItemStack::copy).toArray(ItemStack[]::new), ingredients);
            throw new IllegalArgumentException("Unsupported Botania workshop " + type);
        }
    }

    public static final class Canvas extends RecipeCanvas<WorkshopData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            boolean trade = TRADE.equals(entry.getType());
            var panel = StationLayout.panel("botania_" + entry.getType().getPath() + "_canvas", 190, 91);
            if (entry.isType(LEXICON)) {
                var recipe = new LexiconElvenTradeRecipe();
                var input = recipe.getIngredients().getFirst().getItems();
                var output = recipe.getOutputs();
                if (input.length > 0) panel.addChild(StationLayout.at(createItemIcon(input[0], JEI_SLOT_SIZE), 42, 36, 18, 18));
                if (!output.isEmpty()) panel.addChild(StationLayout.at(createItemIcon(output.getFirst(), JEI_SLOT_SIZE), 139, 36, 18, 18));
                panel.addChild(StationLayout.arrow(89, 36));
                return StationLayout.centered(panel);
            }
            for (int index = 0; index < inputSlots(); index++) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(index, JEI_SLOT_SIZE), "botania_workshop_input_" + index,
                        6 + index % 4 * JEI_SLOT_SIZE, 9 + index / 4 * JEI_SLOT_SIZE));
            }
            panel.addChild(StationLayout.arrow(88, 36));
            if (PETAL.equals(entry.getType())) {
                panel.addChild(StationLayout.standardSlot(createIngredientSlot(INPUT_SLOTS, JEI_SLOT_SIZE), "botania_apothecary_reagent", 90, 60));
            }
            if (entry.isType(BREW)) {
                var vial = new ItemStack(BuiltInRegistries.ITEM.get(id("vial")));
                var brew = BotaniaAPI.instance().getBrewRegistry().get(getData().brew);
                if (brew != null) {
                    var sample = new BotanicalBreweryRecipe(brew).getOutput(vial);
                    panel.addChild(StationLayout.at(createItemIcon(sample, JEI_SLOT_SIZE), 145, 35, 18, 18));
                }
                return StationLayout.centered(panel);
            }
            int outputSlots = trade ? TRADE_OUTPUTS : 1;
            for (int index = 0; index < outputSlots; index++) {
                panel.addChild(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "botania_workshop_output_" + index,
                        trade ? 122 + index % 2 * JEI_SLOT_SIZE : 145, trade ? 9 + index / 2 * JEI_SLOT_SIZE : 35));
            }
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            if (entry.isType(LEXICON)) return;
            loadIngredients(data.inputs);
            if (PETAL.equals(entry.getType())) loadIngredientSlot(INPUT_SLOTS, data.reagent);
            if (entry.isType(TREE)) {
                setVisualOutput(0, new ItemStack(data.treeOutput.getBlock()));
                return;
            }
            if (entry.isType(BREW)) return;
            for (int index = 0; index < data.outputs.size(); index++) setVisualOutput(index, data.outputs.get(index));
        }

        @Override public void save() {
            var data = getData();
            if (entry.isType(LEXICON)) return;
            data.inputs = getIngredients(inputSlots());
            if (PETAL.equals(entry.getType())) data.reagent = getVisualIngredient(INPUT_SLOTS);
            if (entry.isType(TREE)) {
                var block = Block.byItem(getVisualOutput(0).getItem().getItem());
                if (block != Blocks.AIR && block != data.treeOutput.getBlock()) data.treeOutput = block.defaultBlockState();
                return;
            }
            if (entry.isType(BREW)) return;
            data.outputs.clear();
            int count = TRADE.equals(entry.getType()) ? TRADE_OUTPUTS : 1;
            for (int index = 0; index < count; index++) {
                var result = getVisualOutput(index).getItem();
                if (!result.isEmpty()) data.outputs.add(result);
            }
        }

        @Override public boolean hasAdvancedProperties() { return entry.isType(RUNIC) || entry.isType(BREW); }

        @Override public void buildRecipeOverview(UIElement content) {
            var type = entry.getType();
            var data = getData();
            if (RUNIC.equals(type) || TERRA.equals(type) || HEAD.equals(type) || TREE.equals(type))
                content.addChild(intField("recipe_canvas.botania.mana", data.mana, 1, Integer.MAX_VALUE, value -> data.mana = value));
            if (TREE.equals(type)) content.addChild(intField("转化间隔", data.throttle, 1, Integer.MAX_VALUE, value -> data.throttle = value));
            if (HEAD.equals(type)) content.addChild(sectionTitle("头颅资料由命名牌或成书决定"));
            if (LEXICON.equals(type)) content.addChild(sectionTitle("精灵门解锁原辞典中的精灵知识"));
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var type = entry.getType();
            var data = getData();
            if (RUNIC.equals(type)) {
                content.addChild(switchField("recipe_canvas.botania.return_runes", data.returnRunes, value -> data.returnRunes = value));
            }
            if (BREW.equals(type)) {
                var registry = BotaniaAPI.instance().getBrewRegistry();
                content.addChild(selector("酿造效果", registry.keySet().stream().sorted().toList(), data.brew,
                        value -> Component.translatable(registry.get(value).getTranslationKey()), value -> {
                            data.brew = value;
                            reloadCanvas();
                        }));
            }
        }

        private int inputSlots() { return entry.isType(TREE) ? TreeSuffusionRecipe.MAX_INGREDIENTS : entry.isType(BREW) ? 6 : INPUT_SLOTS; }

        @Override public void buildResultProperties(UIElement content) {
            if (!entry.isType(TREE)) {
                super.buildResultProperties(content);
                return;
            }
            var data = getData();
            var block = Block.byItem(getVisualOutput(0).getItem().getItem());
            if (block != Blocks.AIR && block != data.treeOutput.getBlock()) data.treeOutput = block.defaultBlockState();
            content.addChild(PropertiesView.createBlockConfigurator("转化产物", () -> data.treeOutput.getBlock(), next -> {
                data.treeOutput = next.defaultBlockState();
                setVisualOutput(0, new ItemStack(next));
                reloadProperties();
            }));
            for (var property : data.treeOutput.getProperties()) stateProperty(content, property);
        }

        private <T extends Comparable<T>> void stateProperty(UIElement content, Property<T> property) {
            var data = getData();
            content.addChild(selector(property.getName(), List.copyOf(property.getPossibleValues()), data.treeOutput.getValue(property),
                    value -> Component.literal(property.getName(value)), value -> data.treeOutput = data.treeOutput.setValue(property, value)));
        }
    }
}
