package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lowdragmc.lowdraglib2.configurator.ui.TagKeySearchComponent;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.List;

import static dev.recipecanvas.recipe.gui.canvas.StationLayout.arrow;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.centered;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.label;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.panel;
import static dev.recipecanvas.recipe.gui.canvas.StationLayout.standardSlot;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_block_processing", modID = "anvilcraft")
public final class BlockProcessEditor implements RecipeAdapter, RecipeImportHandler {
    private static final String MOD_ID = "anvilcraft";
    private static final String PREFIX = "recipe_canvas.anvilcraft.block_process.";
    private static final ResourceLocation SMEAR = ResourceLocation.fromNamespaceAndPath(MOD_ID, "block_smear");
    private static final ResourceLocation COMPRESS = ResourceLocation.fromNamespaceAndPath(MOD_ID, "block_compress");
    private static final ResourceLocation CRUSH = ResourceLocation.fromNamespaceAndPath(MOD_ID, "block_crush");
    private static final List<ResourceLocation> TYPES = List.of(SMEAR, COMPRESS, CRUSH);
    private static final String DEFAULT_BLOCK = "minecraft:stone";
    private static final String DEFAULT_TAG = "minecraft:logs";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var type : TYPES) {
            var title = PREFIX + type.getPath();
            registerCategory(RecipeEditorCategory.of(type, title, MOD_ID, type, ResourceLocation.withDefaultNamespace("anvil")));
            registerEditorType(RecipeEditorType.of(type, type, title, ProcessData.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type != null && TYPES.contains(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new ProcessData().document(json)));
    }

    public static final class ProcessData extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            var input = new JsonObject();
            input.addProperty("blocks", DEFAULT_BLOCK);
            if (CRUSH.equals(type)) json.add("input", input);
            else {
                var inputs = new JsonArray();
                inputs.add(input);
                inputs.add(input.deepCopy());
                json.add("inputs", inputs);
            }
            var result = new JsonObject();
            result.addProperty("block", "minecraft:cobblestone");
            json.add("result", result);
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<ProcessData> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var canvas = panel("anvilcraft_" + entry.getType().getPath() + "_canvas", 145, 77);
            var anvil = createEditorSlot(JEI_SLOT_SIZE).setItem(Blocks.ANVIL.asItem().getDefaultInstance(), false);
            canvas.addChild(standardSlot(anvil, "anvilcraft_block_process_trigger", 43, 4));
            for (int index = 0; index < inputCount(); index++) {
                var predicate = input(index);
                canvas.addChildren(label(Component.translatable(PREFIX + "offset", -index - 1), 8, 28 + index * 23, 32),
                        blockSlot(resolveBlocks(predicate).stream().findFirst().orElse(Blocks.AIR), SlotSelection.ingredient(index),
                                "anvilcraft_block_input_" + index, 43, 24 + index * 23));
            }
            canvas.addChildren(arrow(73, 26), blockSlot(block(result().get("block")), SlotSelection.result(0),
                    "anvilcraft_block_result", 111, 24 + (CRUSH.equals(entry.getType()) ? 0 : 23)));
            return centered(canvas);
        }

        private UIElement blockSlot(Block block, SlotSelection selection, String id, int x, int y) {
            var stack = block.asItem().getDefaultInstance();
            var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(stack, false);
            bindSlotSelection(slot, selection);
            return standardSlot(slot, id, x, y);
        }

        @Override public void load() {}
        @Override public void save() {}

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0) return false;
            if (navigationView.getSlotSelection().kind() == SlotSelection.Kind.RESULT) resultProperties(content);
            else if (index < inputCount()) inputProperties(content, input(index), this::refresh);
            else return false;
            return true;
        }

        @Override public void buildRecipeOverview(UIElement content) {
            content.addChild(RecipeEditorUi.label(Component.translatable(PREFIX + entry.getType().getPath() + "_trigger")));
        }

        static void inputProperties(UIElement content, JsonObject predicate, Runnable refresh) {
            var encoded = predicate.get("blocks");
            boolean tagged = encoded != null && encoded.isJsonPrimitive() && encoded.getAsString().startsWith("#");
            content.addChildren(sectionTitle(PREFIX + "input"), selector(PREFIX + "match", List.of(false, true), tagged,
                    tag -> Component.translatable(PREFIX + (tag ? "tag" : "blocks")), tag -> {
                        predicate.addProperty("blocks", tag ? "#" + DEFAULT_TAG : DEFAULT_BLOCK);
                        predicate.remove("properties");
                        refresh.run();
                    }));
            if (tagged) {
                var selected = TagKey.create(Registries.BLOCK, ResourceLocation.parse(encoded.getAsString().substring(1)));
                var search = new TagKeySearchComponent<>(PREFIX + "tag", () -> selected,
                        value -> {
                            predicate.addProperty("blocks", "#" + value.location());
                            predicate.remove("properties");
                            refresh.run();
                        }, selected, true, BuiltInRegistries.BLOCK, UIElementProvider.optionalIconText(
                        value -> BuiltInRegistries.BLOCK.getTag(value).flatMap(blocks -> blocks.stream().findFirst())
                                .map(holder -> (IGuiTexture) new ItemStackTexture(holder.value().asItem())).orElse(IGuiTexture.EMPTY),
                        value -> Component.literal(value.location().toString())));
                content.addChild(search);
            } else {
                var choices = choices(predicate);
                for (int index = 0; index < choices.size(); index++) {
                    int choiceIndex = index;
                    content.addChild(PropertiesView.createBlockConfigurator(PREFIX + "candidate", () -> block(choices.get(choiceIndex)),
                            next -> { setCandidate(predicate, choiceIndex, next); refresh.run(); }));
                    if (choices.size() > 1) content.addChild(button("remove_candidate", () -> {
                        choices.remove(choiceIndex);
                        setChoices(predicate, choices);
                        predicate.remove("properties");
                        refresh.run();
                    }));
                }
                content.addChild(button("add_candidate", () -> {
                    choices.add(DEFAULT_BLOCK);
                    setChoices(predicate, choices);
                    refresh.run();
                }));
            }
            propertyGroups(content, predicate, refresh);
        }

        private static void propertyGroups(UIElement content, JsonObject predicate, Runnable refresh) {
            var blocks = resolveBlocks(predicate);
            if (blocks.isEmpty()) return;
            var properties = blocks.getFirst().getStateDefinition().getProperties().stream().filter(property ->
                    blocks.stream().allMatch(candidate -> property.equals(candidate.getStateDefinition().getProperty(property.getName())))).toList();
            var groups = predicate.has("properties") ? predicate.getAsJsonArray("properties") : new JsonArray();
            for (int index = 0; index < groups.size(); index++) {
                int groupIndex = index;
                var group = groups.get(index).getAsJsonObject();
                content.addChild(RecipeEditorUi.label(Component.translatable(PREFIX + "state_group", index + 1)));
                for (var property : properties) {
                    String name = property.getName();
                    var values = names(property);
                    var matcher = group.get(name);
                    content.addChild(switchField(name, matcher != null, enabled -> {
                        if (enabled) group.addProperty(name, values.getFirst());
                        else group.remove(name);
                        refresh.run();
                    }));
                    if (matcher != null) matcherProperties(content, group, name, matcher, values, refresh);
                }
                content.addChild(button("remove_group", () -> {
                    groups.remove(groupIndex);
                    if (groups.isEmpty()) predicate.remove("properties");
                    refresh.run();
                }));
            }
            if (!properties.isEmpty()) content.addChild(button("add_group", () -> {
                var group = new JsonObject();
                var property = properties.getFirst();
                group.addProperty(property.getName(), names(property).getFirst());
                groups.add(group);
                predicate.add("properties", groups);
                refresh.run();
            }));
        }

        private static void matcherProperties(UIElement content, JsonObject group, String name, JsonElement matcher, List<String> values, Runnable refresh) {
            boolean range = matcher.isJsonObject();
            content.addChild(switchField(PREFIX + "range", range, enabled -> {
                if (enabled) {
                    var bounds = new JsonObject();
                    bounds.addProperty("min", matcher.getAsString());
                    group.add(name, bounds);
                } else group.addProperty(name, values.getFirst());
                refresh.run();
            }));
            if (!range) {
                content.addChild(selector(PREFIX + "state", values, matcher.getAsString(), Component::literal, next -> group.addProperty(name, next)));
                return;
            }
            var bounds = matcher.getAsJsonObject();
            for (String bound : List.of("min", "max")) {
                var options = new java.util.ArrayList<>(values);
                options.addFirst("");
                content.addChild(selector(PREFIX + bound, options, bounds.has(bound) ? bounds.get(bound).getAsString() : "",
                        option -> option.isEmpty() ? Component.translatable(PREFIX + "unbounded") : Component.literal(option), next -> {
                            if (next.isEmpty()) bounds.remove(bound);
                            else bounds.addProperty(bound, next);
                        }));
            }
        }

        private void resultProperties(UIElement content) {
            var result = result();
            var block = block(result.get("block"));
            content.addChildren(sectionTitle(PREFIX + "output"), PropertiesView.createBlockConfigurator(PREFIX + "output", () -> block, this::replaceResult));
            var states = result.has("state") ? result.getAsJsonObject("state") : new JsonObject();
            for (var property : block.getStateDefinition().getProperties()) {
                var values = names(property);
                String name = property.getName();
                var current = states.has(name) ? states.get(name).getAsString() : defaultValue(block, property);
                content.addChild(selector(name, values, current, Component::literal, next -> {
                    states.addProperty(name, next);
                    result.add("state", states);
                }));
            }
            var chance = result.get("chance");
            if (chance == null || chance.isJsonPrimitive()) content.addChild(floatField(PREFIX + "chance",
                    chance == null ? 1 : chance.getAsFloat(), 0, 1, value -> {
                        if (value == 1) result.remove("chance");
                        else result.addProperty("chance", value);
                    }));
        }

        static void setCandidate(JsonObject predicate, int index, Block next) {
            var choices = choices(predicate);
            while (choices.size() <= index) choices.add(DEFAULT_BLOCK);
            choices.set(index, new JsonPrimitive(BuiltInRegistries.BLOCK.getKey(next).toString()));
            setChoices(predicate, choices);
        }

        private void replaceResult(Block next) {
            result().addProperty("block", BuiltInRegistries.BLOCK.getKey(next).toString());
            result().remove("state");
            refresh();
        }

        private int inputCount() { return CRUSH.equals(entry.getType()) ? 1 : getData().document().getAsJsonArray("inputs").size(); }

        private JsonObject input(int index) {
            var json = getData().document();
            return CRUSH.equals(entry.getType()) ? json.getAsJsonObject("input") : json.getAsJsonArray("inputs").get(index).getAsJsonObject();
        }

        private JsonObject result() { return getData().document().getAsJsonObject("result"); }

        private void refresh() {
            clearAllChildren();
            initVisualState();
            reloadProperties();
        }
    }

    private static UIElement button(String key, Runnable action) {
        return RecipeEditorUi.textButton(Component.translatable(PREFIX + key), null, event -> action.run());
    }

    private static JsonArray choices(JsonObject predicate) {
        var value = predicate.get("blocks");
        if (value != null && value.isJsonArray()) return value.getAsJsonArray().deepCopy();
        var choices = new JsonArray();
        if (value != null) choices.add(value);
        return choices;
    }

    private static void setChoices(JsonObject predicate, JsonArray choices) {
        predicate.add("blocks", choices.size() == 1 ? choices.get(0) : choices);
    }

    static List<Block> resolveBlocks(JsonObject predicate) {
        var value = predicate.get("blocks");
        if (value == null) return List.of();
        if (value.isJsonPrimitive() && value.getAsString().startsWith("#")) {
            var tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse(value.getAsString().substring(1)));
            return BuiltInRegistries.BLOCK.getTag(tag).stream().flatMap(net.minecraft.core.HolderSet.Named::stream).map(Holder::value).toList();
        }
        return choices(predicate).asList().stream().map(BlockProcessEditor::block).toList();
    }

    private static Block block(JsonElement value) {
        return value != null && value.isJsonPrimitive() && !value.getAsString().startsWith("#")
                ? BuiltInRegistries.BLOCK.get(ResourceLocation.parse(value.getAsString())) : Blocks.AIR;
    }

    private static <T extends Comparable<T>> List<String> names(Property<T> property) {
        return property.getPossibleValues().stream().map(property::getName).toList();
    }

    private static <T extends Comparable<T>> String defaultValue(Block block, Property<T> property) {
        return property.getName(block.defaultBlockState().getValue(property));
    }
}
