package dev.recipecanvas.recipe.compat.jdte;

import com.jdte.common.recipes.BioExtractorRecipe;
import com.jdte.common.recipes.BioFactoryInput;
import com.jdte.common.recipes.BioFactoryOutput;
import com.jdte.common.recipes.BioFactoryRecipe;
import com.jdte.common.recipes.BioGrowthRecipe;
import com.jdte.common.recipes.GreenhouseRecipe;
import com.jdte.common.recipes.LifeSynthesisRecipe;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.data.RecipeOutputData;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@LDLRegister(registry = RecipeAdapter.ID, name = "jdte_biology", modID = "jdte")
public final class JdteBiologyEditors implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation AIR = ResourceLocation.withDefaultNamespace("air");

    private enum Machine {
        GREENHOUSE("greenhouse", "greenhouse", 1, 16, 1, false),
        GROWTH("bio_growth", "bio_mother_rock", 0, 8, 0, false),
        EXTRACTOR("bio_extractor", "advanced_bio_extractor", 0, 16, 0, true),
        FACTORY("bio_factory", "bio_factory", 4, 16, 1, true),
        SYNTHESIS("life_synthesis", "life_synthesis_vat", 9, 0, 2, true),
        MIXER("fluid_mixer", "fluid_mixer", 1, 0, 2, true),
        LIFE("life_extractor", "life_extractor", 0, 0, 0, true),
        LOOT("loot_fabricator", "loot_fabricator", 1, 16, 0, false);

        private final ResourceLocation type;
        private final ResourceLocation workstation;
        private final int itemsIn;
        private final int itemsOut;
        private final int fluidsIn;
        private final boolean fluidOut;

        Machine(String type, String block, int itemsIn, int itemsOut, int fluidsIn, boolean fluidOut) {
            this.type = id(type);
            workstation = id(block);
            this.itemsIn = itemsIn;
            this.itemsOut = itemsOut;
            this.fluidsIn = fluidsIn;
            this.fluidOut = fluidOut;
        }

        private boolean hasEntitySlot() {
            return this == GROWTH || this == EXTRACTOR || this == LIFE;
        }

        private String entityLabel() {
            return this == GROWTH ? "样本物种" : "抽取生物";
        }

        private static Machine of(ResourceLocation type) {
            for (var machine : values()) if (machine.type.equals(type)) return machine;
            return null;
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("jdte", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var machine : Machine.values()) {
            var title = machine.workstation.toLanguageKey("block");
            registerCategory(RecipeEditorCategory.of(machine.type, title, "jdte", machine.type, machine.workstation));
            registerEditorType(RecipeEditorType.of(machine.type, machine.type, title, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Machine.of(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var data = new Data();
        switch (holder.value()) {
            case GreenhouseRecipe recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.seed()));
                recipe.outputs().forEach(stack -> data.outputs.add(RecipeOutputData.of(stack.copy(), 1)));
                data.display = recipe.displayBlock();
                data.harvest = recipe.harvestBlock().orElse(AIR);
                data.useLoot = recipe.useLootTable();
                data.work = recipe.growthWork();
                data.fluids.add(fluid(recipe.fluid(), recipe.timeFluid()));
            }
            case BioGrowthRecipe recipe -> {
                data.entity = recipe.species();
                recipe.products().forEach(stack -> data.outputs.add(RecipeOutputData.of(stack.copy(), 1)));
                data.dyedWool = recipe.dyedWool();
                data.work = recipe.growthTicks();
            }
            case BioExtractorRecipe recipe -> {
                data.entity = recipe.entityType();
                data.fluidOutput = recipe.outputFluid().orElse(FluidStack.EMPTY).copy();
                data.loadProducts(recipe.outputItems());
                data.energy = recipe.energy();
                data.work = recipe.cooldown();
                data.damage = recipe.damage();
            }
            case BioFactoryRecipe recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.specimen()));
                for (var input : recipe.inputs()) {
                    if (input.count() == 0) data.catalystSlots.add(data.inputs.size());
                    data.inputs.add(RecipeImporter.importIngredient(input.ingredient()).setCount(input.count()));
                }
                data.loadProducts(recipe.outputs());
                recipe.processFluid().ifPresent(key -> data.fluids.add(fluid(key, recipe.processFluidAmount())));
                data.fluidOutput = recipe.outputFluid().map(key -> fluid(key, recipe.outputFluidAmount())).orElse(FluidStack.EMPTY);
                data.work = recipe.processTicks();
                data.energy = recipe.energy();
            }
            case LifeSynthesisRecipe recipe -> {
                for (var input : recipe.inputs()) data.inputs.add(RecipeImporter.importIngredient(input.ingredient()).setCount(input.count()));
                recipe.fluidInputs().forEach(stack -> data.fluids.add(stack.copy()));
                data.fluidOutput = recipe.output().copy();
                data.work = recipe.processTicks();
                data.energy = recipe.energy();
                data.tier = recipe.tier();
            }
            case com.jdte.common.recipes.FluidMixerRecipe recipe -> {
                if (recipe.itemInput().isPresent()) {
                    var input = recipe.itemInput().orElseThrow();
                    data.inputs.add(RecipeImporter.importIngredient(input.ingredient()).setCount(input.count()));
                }
                data.fluids.add(recipe.fluidInputA().copy());
                data.fluids.add(recipe.fluidInputB().copy());
                data.fluidOutput = recipe.output().copy();
                data.work = recipe.processTicks();
                data.energy = recipe.energy();
            }
            case com.jdte.common.recipes.LifeExtractorRecipe recipe -> {
                data.entity = recipe.entityType();
                data.fluidOutput = recipe.outputFluid().copy();
                data.energy = recipe.energy();
            }
            case com.jdte.common.recipes.LootFabricatorRecipe recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.input()));
                data.loadProducts(recipe.outputs());
                data.entity = recipe.entityType().orElse(AIR);
                data.lifeFluid = recipe.lifeFluid();
                data.timeFluid = recipe.timeFluid();
                data.work = recipe.processTicks();
                data.energy = recipe.energy();
            }
            default -> throw new IllegalArgumentException(type.toString());
        }
        var machine = Machine.of(type);
        if (data.inputs.size() > machine.itemsIn || data.outputs.size() > machine.itemsOut || data.fluids.size() > machine.fluidsIn) {
            throw new RecipeImportException("recipe_canvas.editor.import_recipe.error.too_many_ingredients", data.inputs.size(), machine.itemsIn);
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static FluidStack fluid(ResourceLocation key, int amount) {
        return new FluidStack(BuiltInRegistries.FLUID.get(key), Math.max(1, amount));
    }

    private static Optional<ResourceLocation> fluidId(FluidStack stack) {
        return stack.isEmpty() ? Optional.empty() : Optional.of(BuiltInRegistries.FLUID.getKey(stack.getFluid()));
    }

    public static final class Data implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>();
        @Persisted private List<Integer> catalystSlots = new ArrayList<>();
        @Persisted private List<RecipeOutputData> outputs = new ArrayList<>();
        @Persisted private List<FluidStack> fluids = new ArrayList<>();
        @Persisted private FluidStack fluidOutput = FluidStack.EMPTY;
        @Persisted private ResourceLocation display = ResourceLocation.withDefaultNamespace("oak_sapling");
        @Persisted private ResourceLocation harvest = AIR;
        @Persisted private ResourceLocation entity = ResourceLocation.withDefaultNamespace("cow");
        @Persisted private boolean dyedWool;
        @Persisted private boolean useLoot = true;
        @Persisted private int work = 600;
        @Persisted private int energy = 1000;
        @Persisted private int lifeFluid = 20;
        @Persisted private int timeFluid = 1;
        @Persisted private float damage;
        @Persisted private String tier = "plant";

        @Override public List<RecipeIngredient> getIngredients() { return inputs; }

        @Override public void describe(ResourceLocation type, ResourceLocation recipeId, RecipeModel.Builder model) {
            if (!Machine.GROWTH.type.equals(type)) return;
            model.field("species", RecipeModel.Resource.REFERENCE, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "", false)
                    .item("products", RecipeModel.Role.OUTPUT, RecipeModel.Slots.COMPACT)
                    .parameter("dyed_wool", RecipeModel.Resource.VALUE, "")
                    .parameter("growth_ticks", RecipeModel.Resource.TIME, "tick");
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            switch (Machine.of(type)) {
                case GREENHOUSE -> {
                    inputs.add(RecipeIngredient.item(Items.OAK_SAPLING));
                    outputs.add(RecipeOutputData.of(new ItemStack(Items.OAK_LOG), 1));
                    fluids.add(fluid(GreenhouseRecipe.DEFAULT_FLUID, 100));
                    work = 32768;
                }
                case GROWTH -> {
                    entity = ResourceLocation.withDefaultNamespace("sheep");
                    dyedWool = true;
                    work = 240;
                }
                case EXTRACTOR -> fluidOutput = new FluidStack(Fluids.WATER, 1000);
                case FACTORY -> {
                    inputs.add(RecipeIngredient.item(Items.FROG_SPAWN_EGG));
                    inputs.add(RecipeIngredient.item(Items.MAGMA_CREAM));
                    outputs.add(RecipeOutputData.of(new ItemStack(Items.OCHRE_FROGLIGHT), 1));
                }
                case SYNTHESIS -> {
                    inputs.add(RecipeIngredient.item(Items.DANDELION));
                    fluids.add(new FluidStack(Fluids.WATER, 1000));
                    fluidOutput = fluid(id("life_fluid_source"), 250);
                }
                case MIXER -> {
                    inputs.add(RecipeIngredient.item(BuiltInRegistries.ITEM.get(id("time_fluid_catalyst"))));
                    fluids.add(new FluidStack(Fluids.WATER, 1000));
                    fluidOutput = fluid(ResourceLocation.parse("justdirethings:time_fluid_source"), 250);
                    work = 100;
                    energy = 5000;
                }
                case LIFE -> {
                    fluidOutput = fluid(id("life_fluid_source"), 20);
                    energy = 300;
                }
                case LOOT -> {
                    inputs.add(RecipeIngredient.item(Items.BONE));
                    outputs.add(RecipeOutputData.of(new ItemStack(Items.BONE_MEAL), 1));
                    entity = AIR;
                    work = 20;
                    energy = 5000;
                }
            }
        }

        private void loadProducts(List<BioFactoryOutput> products) {
            products.forEach(product -> outputs.add(RecipeOutputData.of(product.stack().copy(), product.chance())));
        }

        private List<BioFactoryOutput> products() {
            return outputs.stream().map(value -> new BioFactoryOutput(value.getItem(), value.getChance())).toList();
        }

        private List<BioFactoryInput> factoryInputs() {
            var result = new ArrayList<BioFactoryInput>();
            for (int index = 1; index < inputs.size(); index++) {
                var ingredient = inputs.get(index);
                if (!ingredient.isEmpty()) result.add(new BioFactoryInput(ingredient.compile(), catalystSlots.contains(index) ? 0 : ingredient.getCount()));
            }
            return result;
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            var input = fluids.isEmpty() ? FluidStack.EMPTY : fluids.getFirst();
            return switch (Machine.of(type)) {
                case GREENHOUSE -> new GreenhouseRecipe(ingredient(0).compile(), outputs.stream().map(RecipeOutputData::getItem).toList(),
                        display, AIR.equals(harvest) ? Optional.empty() : Optional.of(harvest), useLoot, work,
                        fluidId(input).orElse(GreenhouseRecipe.DEFAULT_FLUID), input.getAmount());
                case GROWTH -> new BioGrowthRecipe(entity, outputs.stream().map(output -> output.getItem().copy()).toList(), dyedWool, work);
                case EXTRACTOR -> new BioExtractorRecipe(entity, Optional.of(fluidOutput).filter(stack -> !stack.isEmpty()), products(), energy, work, damage);
                case FACTORY -> new BioFactoryRecipe(ingredient(0).compile(), factoryInputs(), products(),
                        fluidId(input), input.getAmount(), fluidId(fluidOutput), fluidOutput.getAmount(), work, energy);
                case SYNTHESIS -> new LifeSynthesisRecipe(inputs.stream().map(value -> new LifeSynthesisRecipe.InputSlot(value.compile(), value.getCount())).toList(),
                        List.copyOf(fluids), fluidOutput, work, energy, tier);
                case MIXER -> new com.jdte.common.recipes.FluidMixerRecipe(input, fluids.size() < 2 ? FluidStack.EMPTY : fluids.get(1),
                        inputs.isEmpty() ? Optional.empty() : Optional.of(new com.jdte.common.recipes.FluidMixerRecipe.InputItem(ingredient(0).compile(), ingredient(0).getCount())),
                        fluidOutput, work, energy);
                case LIFE -> new com.jdte.common.recipes.LifeExtractorRecipe(entity, fluidOutput, energy);
                case LOOT -> new com.jdte.common.recipes.LootFabricatorRecipe(ingredient(0).compile(), products(), Optional.of(entity).filter(value -> !AIR.equals(value)),
                        lifeFluid, timeFluid, energy, work);
            };
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<Data> {
        private final Machine machine;

        public Canvas(NavigationView navigation, RecipeEntry entry) {
            super(navigation, entry);
            machine = Machine.of(entry.getType());
        }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("jdte_" + machine.type.getPath() + "_canvas", 178, 110);
            for (int index = 0; index < machine.itemsIn; index++) {
                var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
                if (machine == Machine.FACTORY && index == 0) slot.style(style -> style.tooltips(Component.literal("标本，不消耗")));
                panel.addChild(StationLayout.standardSlot(slot, "jdte_biology_input_" + index,
                        9 + index % 3 * 18, 11 + index / 3 * 18));
            }
            for (int index = 0; index < machine.itemsOut; index++) {
                panel.addChild(StationLayout.standardSlot(createOutputSlot(index, JEI_SLOT_SIZE), "jdte_biology_output_" + index,
                        97 + index % 4 * 18, (machine == Machine.GROWTH ? 30 : 10) + index / 4 * 18));
            }
            for (int index = 0; index < machine.fluidsIn; index++) {
                panel.addChild(StationLayout.at(createFluidInputSlot(index), 9 + 25 * index, 83, 24, 24));
            }
            if (machine.fluidOut) panel.addChild(StationLayout.at(createFluidOutputSlot(0, 24), 97, 83, 24, 24));
            if (machine == Machine.GREENHOUSE) {
                for (int index = 0; index < 2; index++) {
                    boolean harvest = index == 1;
                    var slot = createExtraItemSlotAt(index, JEI_SLOT_SIZE, Component.literal(harvest ? "收获方块" : "生长方块"));
                    panel.addChild(StationLayout.standardSlot(slot, harvest ? "jdte_harvest_block" : "jdte_display_block", 9 + index * 23, 48));
                }
            } else if (machine.hasEntitySlot()) {
                var slot = createExtraItemSlot(JEI_SLOT_SIZE, Component.literal(machine.entityLabel()));
                boolean growth = machine == Machine.GROWTH;
                panel.addChild(StationLayout.standardSlot(slot, growth ? "jdte_growth_species" : "jdte_extractor_entity", 36, 39));
                if (growth) {
                    panel.addChildren(StationLayout.label(Component.literal("样本物种"), 22, 24, 48),
                            StationLayout.label(Component.literal("固定产物"), 112, 70, 50));
                }
            }
            panel.addChild(StationLayout.arrow(70, 41));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var data = getData();
            loadIngredients(data.inputs);
            for (int index = 0; index < data.outputs.size(); index++) setVisualOutput(index, data.outputs.get(index).copy());
            for (int index = 0; index < data.fluids.size(); index++) setVisualFluidInput(index, FluidIngredientData.fluid(data.fluids.get(index)));
            if (machine.fluidOut) setVisualFluidOutput(0, data.fluidOutput);
            if (machine == Machine.GREENHOUSE) {
                refreshPlant(false);
                refreshPlant(true);
            }
            if (machine.hasEntitySlot()) refreshEntity();
        }

        @Override public void save() {
            var data = getData();
            if (machine == Machine.FACTORY) {
                data.inputs = getIngredientsThroughLastOccupied(machine.itemsIn, 0);
            } else data.inputs = getIngredients(machine.itemsIn);
            data.outputs = new ArrayList<>();
            for (int index = 0; index < machine.itemsOut; index++) {
                var output = getVisualOutput(index);
                if (!output.getItem().isEmpty()) data.outputs.add(output.copy());
            }
            data.fluids = new ArrayList<>();
            for (int index = 0; index < machine.fluidsIn; index++) {
                var stack = getVisualFluidInput(index).getFluid();
                if (!stack.isEmpty() || machine == Machine.MIXER) data.fluids.add(stack);
            }
            if (machine.fluidOut) data.fluidOutput = getVisualFluidOutput(0);
        }

        @Override public boolean ingredientHasCount(int index) { return machine == Machine.MIXER || machine == Machine.SYNTHESIS || machine == Machine.FACTORY && index > 0 && !getData().catalystSlots.contains(index); }

        @Override public void buildIngredientProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (machine == Machine.FACTORY && index > 0) {
                var catalysts = getData().catalystSlots;
                content.addChild(switchField("加工时消耗", !catalysts.contains(index), enabled -> {
                    if (enabled) catalysts.remove(Integer.valueOf(index));
                    else catalysts.add(index);
                    reloadProperties();
                }));
            }
            super.buildIngredientProperties(content);
        }

        @Override public void buildResultProperties(UIElement content) {
            super.buildResultProperties(content);
            if (machine == Machine.FACTORY || machine == Machine.EXTRACTOR || machine == Machine.LOOT) {
                int index = selectedSlotIndex();
                content.addChild(floatField("产出概率 (%)", getVisualOutput(index).getChance() * 100, 0, 100,
                        chance -> setVisualOutput(index, chance / 100)));
            }
        }

        @Override public void buildFluidProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index >= 2) { super.buildFluidProperties(content); return; }
            var stack = getVisualFluidInput(index).getFluid();
            content.addChild(field(machine == Machine.GREENHOUSE ? "生长流体" : "处理流体",
                    PropertiesView.createFluidStackConfigurator("处理流体", () -> getVisualFluidInput(index).getFluid(), selected -> {
                        setVisualFluidInput(index, FluidIngredientData.fluid(selected));
                        reloadProperties();
                    })));
            if (!stack.isEmpty()) content.addChild(intField("流体用量 (mB)", stack.getAmount(), 1, Integer.MAX_VALUE,
                    amount -> setVisualFluidInput(index, FluidIngredientData.fluid(stack.copyWithAmount(amount)))));
        }

        @Override public void buildExtraItemProperties(UIElement content) {
            var data = getData();
            if (machine == Machine.GREENHOUSE) {
                boolean harvest = selectedSlotIndex() == 1;
                content.addChild(PropertiesView.createBlockConfigurator(harvest ? "收获方块" : "生长方块",
                        () -> BuiltInRegistries.BLOCK.get(harvest ? data.harvest : data.display), block -> setPlantBlock(harvest, block)));
                if (harvest) content.addChild(switchField("指定收获方块", !AIR.equals(data.harvest), use -> {
                    setPlantBlock(true, use ? BuiltInRegistries.BLOCK.get(data.display) : Blocks.AIR);
                    reloadProperties();
                }));
            } else if (machine.hasEntitySlot()) {
                content.addChild(RecipeSearchComponents.entityType(machine.entityLabel(), () -> data.entity,
                        key -> data.entity = key, this::refreshEntity, machine == Machine.GROWTH ? EntityType.SHEEP : EntityType.COW));
            }
        }

        private void setPlantBlock(boolean harvest, Block block) {
            if (harvest) getData().harvest = BuiltInRegistries.BLOCK.getKey(block);
            else if (block != Blocks.AIR) getData().display = BuiltInRegistries.BLOCK.getKey(block);
            refreshPlant(harvest);
        }

        private void refreshPlant(boolean harvest) {
            var data = getData();
            extraItemSlots[harvest ? 1 : 0].setItem(new ItemStack(BuiltInRegistries.BLOCK.get(harvest ? data.harvest : data.display)), false);
        }

        private void refreshEntity() {
            var egg = BuiltInRegistries.ENTITY_TYPE.getOptional(getData().entity).map(SpawnEggItem::byId).orElse(null);
            extraItemSlots[0].setItem(egg == null ? ItemStack.EMPTY : new ItemStack(egg), false);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            if (machine == Machine.GROWTH) {
                content.addChildren(intField("生长时间 (tick)", data.work, 20, 72000, value -> data.work = value),
                        switchField("按样本颜色追加羊毛", data.dyedWool, value -> data.dyedWool = value));
                return;
            }
            if (machine != Machine.LIFE) content.addChild(intField(switch (machine) {
                case GREENHOUSE -> "生长工作量";
                case EXTRACTOR -> "抽取冷却刻数";
                default -> "加工刻数";
            }, data.work, 1, Integer.MAX_VALUE, value -> data.work = value));
            if (machine != Machine.GREENHOUSE) content.addChild(intField("能量消耗 (FE)", data.energy, machine == Machine.MIXER ? 1 : 0, Integer.MAX_VALUE, value -> data.energy = value));
            if (machine == Machine.GREENHOUSE) content.addChild(switchField("使用方块战利品表", data.useLoot, value -> data.useLoot = value));
            if (machine == Machine.EXTRACTOR) content.addChild(floatField("抽取伤害", data.damage, 0, Float.MAX_VALUE, value -> data.damage = value));
            if (machine == Machine.LOOT) {
                content.addChildren(intField("生命流体 (mB)", data.lifeFluid, 0, Integer.MAX_VALUE, value -> data.lifeFluid = value),
                        intField("时间流体 (mB)", data.timeFluid, 0, Integer.MAX_VALUE, value -> data.timeFluid = value),
                        switchField("限定生物类型", !AIR.equals(data.entity), value -> {
                            data.entity = value ? ResourceLocation.withDefaultNamespace("cow") : AIR; reloadProperties();
                        }));
                if (!AIR.equals(data.entity)) content.addChild(RecipeSearchComponents.entityType("来源生物", () -> data.entity,
                        value -> data.entity = value, this::reloadProperties, EntityType.COW));
            }
            if (machine == Machine.SYNTHESIS) {
                var tiers = new ArrayList<>(List.of("plant", "protein", "enriched"));
                if (!tiers.contains(data.tier)) tiers.add(data.tier);
                content.addChild(selector("生命合成等级", tiers, data.tier, Component::literal, value -> data.tier = value));
            }
        }
    }
}
