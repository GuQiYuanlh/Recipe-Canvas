package dev.recipecanvas.recipe.compat.ad_astra;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.FluidIngredientData;
import dev.recipecanvas.recipe.data.FluidIngredientKind;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.gui.canvas.FluidRecipeCanvas;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import earth.terrarium.adastra.common.recipes.SpaceStationRecipe;
import earth.terrarium.adastra.common.recipes.base.IngredientHolder;
import earth.terrarium.adastra.common.recipes.machines.AlloyingRecipe;
import earth.terrarium.adastra.common.recipes.machines.CompressingRecipe;
import earth.terrarium.adastra.common.recipes.machines.CryoFreezingRecipe;
import earth.terrarium.adastra.common.recipes.machines.NasaWorkbenchRecipe;
import earth.terrarium.adastra.common.recipes.machines.OxygenLoadingRecipe;
import earth.terrarium.adastra.common.recipes.machines.RefiningRecipe;
import earth.terrarium.common_storage_lib.resources.ResourceStack;
import earth.terrarium.common_storage_lib.resources.fluid.FluidResource;
import earth.terrarium.common_storage_lib.resources.fluid.ingredient.FluidIngredient;
import earth.terrarium.common_storage_lib.resources.fluid.ingredient.SizedFluidIngredient;
import earth.terrarium.common_storage_lib.resources.fluid.ingredient.impl.BaseFluidIngredient;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.arrow;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.at;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.centered;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.panel;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.standardSlot;

@LDLRegister(registry = RecipeAdapter.ID, name = "ad_astra_workstations", modID = "ad_astra")
public final class AdAstraMachineEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "ad_astra";
    private static final String PREFIX = "recipe_canvas.ad_astra.";
    private static final ResourceLocation ALLOY = id("alloying");
    private static final ResourceLocation PRESS = id("compressing");
    private static final ResourceLocation CRYO = id("cryo_freezing");
    private static final ResourceLocation OXYGEN = id("oxygen_loading");
    private static final ResourceLocation REFINERY = id("refining");
    private static final ResourceLocation NASA = id("nasa_workbench");
    private static final ResourceLocation STATION = id("space_station_recipe");
    private static final String PLANETS = "adastraplanets";
    private static final List<ResourceLocation> PLANET_WORKBENCHES = List.of(
            ResourceLocation.fromNamespaceAndPath(PLANETS, "advanced_nasa_workbench"),
            ResourceLocation.fromNamespaceAndPath(PLANETS, "stellar_nasa_workbench"));
    private static final int NASA_SLOTS = 14;
    private static final List<ResourceLocation> TYPES = List.of(ALLOY, PRESS, CRYO, OXYGEN, REFINERY, NASA, STATION);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(ALLOY, "etrionic_blast_furnace");
        register(PRESS, "compressor");
        register(CRYO, "cryo_freezer");
        register(OXYGEN, "oxygen_loader");
        register(REFINERY, "fuel_refinery");
        register(NASA, "nasa_workbench");
        register(STATION, "nasa_workbench");
        if (ModList.get().isLoaded(PLANETS)) {
            for (var type : PLANET_WORKBENCHES) {
                String title = type.toLanguageKey("block");
                registerCategory(RecipeEditorCategory.of(type, title, PLANETS, type, type));
                registerEditorType(RecipeEditorType.fromSource(type, type, title, MachineData.class, Canvas.class));
            }
        }
    }

    private void register(ResourceLocation type, String icon) {
        String title = STATION.equals(type) ? PREFIX + "station" : id(icon).toLanguageKey("block");
        registerCategory(RecipeEditorCategory.of(type, title, MOD_ID, type, id(icon)));
        registerEditorType(RecipeEditorType.of(type, type, title, MachineData.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && (TYPES.contains(type) || PLANET_WORKBENCHES.contains(type));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var data = new MachineData();
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        if (PLANET_WORKBENCHES.contains(type)) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
            var json = RecipeDocuments.encodeNativeRecipe(ops, holder.value());
            if (json.getAsJsonArray("ingredients").size() != NASA_SLOTS)
                throw new IllegalArgumentException("火箭工作台需要 14 个固定材料位");
            for (var node : json.getAsJsonArray("ingredients")) {
                var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, node).getOrThrow();
                try { data.inputs.add(RecipeImporter.importIngredient(ingredient)); }
                catch (RecipeImportException unsupported) { data.inputs.add(RecipeIngredient.fromPredicate(ingredient)); }
            }
            data.itemOutput = ItemStack.STRICT_CODEC.parse(ops, json.get("result")).getOrThrow();
            return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
        }
        switch (holder.value()) {
            case AlloyingRecipe recipe -> {
                data.inputs.addAll(RecipeImporter.importIngredientList(recipe.ingredients(), 2));
                data.itemOutput = recipe.result().copy();
                data.time = recipe.cookingTime();
                data.energy = recipe.energy();
            }
            case CompressingRecipe recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.ingredient()));
                data.itemOutput = recipe.result().copy();
                data.time = recipe.cookingTime();
                data.energy = recipe.energy();
            }
            case CryoFreezingRecipe recipe -> {
                data.inputs.add(RecipeImporter.importIngredient(recipe.input()));
                data.fluidOutput = stack(recipe.result());
                data.time = recipe.cookingTime();
                data.energy = recipe.energy();
            }
            case OxygenLoadingRecipe recipe -> data.importFluidMachine(recipe.input(), recipe.result(), recipe.cookingTime(), recipe.energy());
            case RefiningRecipe recipe -> data.importFluidMachine(recipe.input(), recipe.result(), recipe.cookingTime(), recipe.energy());
            case NasaWorkbenchRecipe recipe -> {
                for (var value : recipe.ingredients()) data.inputs.add(value.isEmpty() ? RecipeIngredient.empty() : RecipeImporter.importIngredient(value));
                data.itemOutput = recipe.result().copy();
            }
            case SpaceStationRecipe recipe -> {
                for (var input : recipe.ingredients()) data.inputs.add(RecipeImporter.importIngredient(input.ingredient()).setCount(input.count()));
                data.dimension = recipe.dimension().location();
                data.structure = recipe.structure();
            }
            default -> throw new IllegalArgumentException("Unsupported Ad Astra recipe " + holder.id());
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static FluidStack stack(ResourceStack<FluidResource> value) {
        return new FluidStack(value.resource().asHolder(), Math.toIntExact(value.amount()), value.resource().getDataPatch());
    }

    private static FluidResource resource(FluidStack value) {
        return FluidResource.of(value.getFluid(), value.getComponentsPatch());
    }

    private static boolean nasa(ResourceLocation type) { return NASA.equals(type) || PLANET_WORKBENCHES.contains(type); }

    private static boolean fluidIn(ResourceLocation type) { return OXYGEN.equals(type) || REFINERY.equals(type); }

    private static boolean fluidOut(ResourceLocation type) { return CRYO.equals(type) || fluidIn(type); }

    public static final class MachineData implements RecipeBody {
        @Persisted private List<RecipeIngredient> inputs = new ArrayList<>();
        @Persisted private ItemStack itemOutput = ItemStack.EMPTY;
        @Persisted private FluidIngredientData fluidInput = FluidIngredientData.empty();
        @Persisted private FluidStack fluidOutput = FluidStack.EMPTY;
        @Persisted private int time = 100;
        @Persisted private int energy = 20;
        @Persisted private ResourceLocation dimension = id("moon_orbit");
        @Persisted private ResourceLocation structure = id("space_station");

        @Override public List<RecipeIngredient> getIngredients() { return inputs; }

        private void importFluidMachine(SizedFluidIngredient input, ResourceStack<FluidResource> output, int time, int energy) {
            if (!(input.ingredient() instanceof BaseFluidIngredient base) || base.values().size() != 1)
                throw new IllegalArgumentException("Ad Astra fluid input requires a single fluid or tag");
            int amount = Math.toIntExact(input.getAmount());
            fluidInput = switch (base.values().getFirst()) {
                case BaseFluidIngredient.TagValue tag -> FluidIngredientData.tag(tag.tag().location()).setAmount(amount);
                case BaseFluidIngredient.ItemValue item -> FluidIngredientData.fluid(stack(item.fluid().toStack(amount)));
                default -> throw new IllegalArgumentException("Unsupported Ad Astra fluid matcher");
            };
            fluidOutput = stack(output);
            this.time = time;
            this.energy = energy;
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            if (fluidIn(type)) {
                fluidInput = FluidIngredientData.tag(OXYGEN.equals(type) ? ResourceLocation.withDefaultNamespace("water") : id("oil")).setAmount(5);
            } else if (ALLOY.equals(type)) {
                inputs.addAll(List.of(RecipeIngredient.item(Items.IRON_INGOT), RecipeIngredient.item(Items.COAL)));
            } else if (NASA.equals(type)) {
                for (String part : List.of("rocket_nose_cone", "steel_block", "steel_block", "steel_block", "steel_block", "steel_block", "steel_block",
                        "rocket_fin", "steel_tank", "steel_tank", "rocket_fin", "rocket_fin", "steel_engine", "rocket_fin")) {
                    inputs.add(RecipeIngredient.item(BuiltInRegistries.ITEM.get(id(part))));
                }
            } else inputs.add(RecipeIngredient.item(CRYO.equals(type) ? Items.ICE : Items.IRON_INGOT));

            if (fluidOut(type)) {
                var output = id(CRYO.equals(type) ? "cryo_fuel" : OXYGEN.equals(type) ? "oxygen" : "fuel");
                fluidOutput = new FluidStack(BuiltInRegistries.FLUID.get(output), 5);
            } else if (!STATION.equals(type)) {
                var output = id(NASA.equals(type) ? "tier_1_rocket" : ALLOY.equals(type) ? "steel_ingot" : "iron_plate");
                itemOutput = BuiltInRegistries.ITEM.get(output).getDefaultInstance();
            }
        }

        @Override public void describe(ResourceLocation type, ResourceLocation recipeId, RecipeModel.Builder model) {
            if (PLANET_WORKBENCHES.contains(type))
                model.item("ingredients", RecipeModel.Role.INPUT, RecipeModel.Slots.FIXED).result();
        }

        @Override public Recipe<?> compile(ResourceLocation type) {
            if (PLANET_WORKBENCHES.contains(type)) {
                var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
                var json = new JsonObject();
                var ingredients = new JsonArray();
                for (var ingredient : requiredInputs(NASA_SLOTS))
                    ingredients.add(Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).getOrThrow());
                json.addProperty("type", type.toString());
                json.add("ingredients", ingredients);
                json.add("result", ItemStack.STRICT_CODEC.encodeStart(ops, itemOutput).getOrThrow());
                return Recipe.CODEC.parse(ops, json).getOrThrow();
            }
            if (STATION.equals(type)) {
                var materials = inputs.stream().filter(input -> !input.isEmpty())
                        .map(input -> IngredientHolder.of(input.compile(), input.getCount())).toList();
                return new SpaceStationRecipe(materials, ResourceKey.create(Registries.DIMENSION, dimension), structure);
            }
            if (fluidOut(type)) {
                if (fluidOutput.isEmpty()) throw new IllegalArgumentException("Missing Ad Astra output fluid");
                var output = resource(fluidOutput).toStack(fluidOutput.getAmount());
                if (CRYO.equals(type)) return new CryoFreezingRecipe(time, energy, requiredInputs(1).getFirst(), output);
                if (fluidInput.isEmpty()) throw new IllegalArgumentException("Missing Ad Astra input fluid");
                var ingredient = fluidInput.getKind() == FluidIngredientKind.TAG
                        ? FluidIngredient.of(TagKey.create(Registries.FLUID, fluidInput.getTag()))
                        : FluidIngredient.of(resource(fluidInput.getFluid()));
                var input = new SizedFluidIngredient(ingredient, fluidInput.getAmount());
                if (OXYGEN.equals(type)) return new OxygenLoadingRecipe(time, energy, input, output);
                if (REFINERY.equals(type)) return new RefiningRecipe(time, energy, input, output);
            }
            if (itemOutput.isEmpty()) throw new IllegalArgumentException("Missing Ad Astra output item");
            if (ALLOY.equals(type)) return new AlloyingRecipe(time, energy, requiredInputs(2), itemOutput.copy());
            if (PRESS.equals(type)) return new CompressingRecipe(time, energy, requiredInputs(1).getFirst(), itemOutput.copy());
            if (NASA.equals(type)) {
                if (inputs.size() != 14 || inputs.stream().allMatch(RecipeIngredient::isEmpty))
                    throw new IllegalArgumentException("NASA workbench requires 14 positions and at least one ingredient");
                return new NasaWorkbenchRecipe(inputs.stream().map(RecipeIngredient::compile).toList(), itemOutput.copy());
            }
            throw new IllegalArgumentException("Unsupported Ad Astra recipe " + type);
        }

        private List<Ingredient> requiredInputs(int size) {
            if (inputs.size() != size || inputs.stream().anyMatch(RecipeIngredient::isEmpty))
                throw new IllegalArgumentException("Ad Astra workstation requires " + size + " filled input slots");
            return inputs.stream().map(RecipeIngredient::compile).toList();
        }
    }

    public static final class Canvas extends FluidRecipeCanvas<MachineData> {
        private static final int STATION_PAGE = 12;
        private static final int[] NASA_X = {56, 47, 65, 47, 65, 47, 65, 29, 47, 65, 83, 29, 56, 83};
        private static final int[] NASA_Y = {20, 38, 38, 56, 56, 74, 74, 92, 92, 92, 92, 110, 110, 110};
        private int page;

        @Override public void copyViewState(RecipeCanvas<?> source) {
            page = ((Canvas) source).page;
        }
        private int slots;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var type = entry.getType();
            boolean nasa = nasa(type);
            boolean station = STATION.equals(type);
            var canvas = panel("ad_astra_" + type.getPath() + "_canvas", nasa ? 150 : 145, nasa ? 113 : 77);
            slots = nasa ? NASA_SLOTS : station ? STATION_PAGE : fluidIn(type) ? 0 : ALLOY.equals(type) ? 2 : 1;
            for (int index = 0; index < slots; index++) {
                var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
                int x = nasa ? NASA_X[index] - 13 : station ? 19 + index % 6 * 18 : 20 + index * 21;
                int y = nasa ? NASA_Y[index] - 13 : station ? 13 + index / 6 * 18 : 28;
                canvas.addChild(standardSlot(slot, "ad_astra_input_" + index, x, y));
            }
            if (fluidIn(type)) canvas.addChild(at(createFluidInputSlot(0), 23, 23, 27, 27));
            if (!station) canvas.addChild(arrow(nasa ? 92 : 76, nasa ? 44 : 29));
            if (fluidOut(type)) canvas.addChild(at(createFluidOutputSlot(0), 109, 23, 27, 27));
            else if (!station) canvas.addChild(standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "ad_astra_output", nasa ? 116 : 110, nasa ? 43 : 28));
            if (station) canvas.addChild(at(RecipeEditorUi.label(Component.literal(getData().structure.toString())), 19, 53, 108, 18));
            return centered(canvas);
        }

        @Override public void load() {
            var data = getData();
            int offset = page * STATION_PAGE;
            for (int index = 0; index < slots; index++) loadIngredientSlot(index, data.ingredient(index + offset));
            if (fluidIn(entry.getType())) setVisualFluidInput(0, data.fluidInput);
            if (fluidOut(entry.getType())) setVisualFluidOutput(0, data.fluidOutput);
            else if (!STATION.equals(entry.getType())) setVisualOutput(0, data.itemOutput);
        }

        @Override public void save() {
            var data = getData();
            if (STATION.equals(entry.getType())) {
                int offset = page * STATION_PAGE;
                for (int index = 0; index < slots; index++) {
                    while (data.inputs.size() <= index + offset) data.inputs.add(RecipeIngredient.empty());
                    data.inputs.set(index + offset, getVisualIngredient(index));
                }
                while (!data.inputs.isEmpty() && data.inputs.getLast().isEmpty()) data.inputs.removeLast();
                return;
            }
            data.inputs = getIngredients(slots, true);
            if (fluidIn(entry.getType())) data.fluidInput = getVisualFluidInput(0);
            if (fluidOut(entry.getType())) data.fluidOutput = getVisualFluidOutput(0);
            else data.itemOutput = getVisualOutput(0).getItem();
        }

        @Override public boolean ingredientHasCount(int index) { return STATION.equals(entry.getType()); }

        @Override public void buildRecipeProperties(UIElement content) {
            var type = entry.getType();
            var data = getData();
            if (STATION.equals(type)) {
                var connection = Minecraft.getInstance().getConnection();
                var dimensions = connection == null ? List.of(data.dimension)
                        : connection.levels().stream().map(ResourceKey::location).sorted().toList();
                content.addChild(RecipeSearchComponents.catalog(PREFIX + "dimension", () -> data.dimension,
                        value -> data.dimension = value, this::reloadCanvas, dimensions,
                        id -> Component.literal(id.toString()), data.dimension));
                var server = Minecraft.getInstance().getSingleplayerServer();
                if (server != null) {
                    var available = new ArrayList<>(server.getStructureManager().listTemplates().sorted().toList());
                    if (!available.contains(data.structure)) available.addFirst(data.structure);
                    content.addChild(selector(PREFIX + "structure", available, data.structure, value -> Component.literal(value.toString()),
                            value -> { data.structure = value; reloadCanvas(); }));
                } else content.addChild(resourceField(PREFIX + "structure", data.structure, value -> { data.structure = value; reloadCanvas(); }));
            }
        }

        @Override public boolean hasAdvancedProperties() { return STATION.equals(entry.getType()); }

        @Override public void buildRecipeOverview(UIElement content) {
            var data = getData();
            var type = entry.getType();
            if (STATION.equals(type)) {
                content.addChild(intField(PREFIX + "materials_page", page + 1, 1, Math.max(page + 1, data.inputs.size() / STATION_PAGE + 1),
                        value -> { save(); page = value - 1; load(); reloadProperties(); }));
            } else if (!nasa(type)) {
                content.addChildren(intField(PREFIX + "time", data.time, 1, Integer.MAX_VALUE, value -> data.time = value),
                        intField(PREFIX + "energy", data.energy, 0, Integer.MAX_VALUE, value -> data.energy = value));
            }
        }
    }
}
