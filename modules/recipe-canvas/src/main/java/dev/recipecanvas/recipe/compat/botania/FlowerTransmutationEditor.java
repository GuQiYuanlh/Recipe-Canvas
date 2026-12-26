package dev.recipecanvas.recipe.compat.botania;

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
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import velrondevs.botania.api.recipe.StateIngredient;
import velrondevs.botania.common.crafting.BlockStateIngredient;
import velrondevs.botania.common.crafting.BlockStateStateIngredient;
import velrondevs.botania.common.crafting.BlocksStateIngredient;
import velrondevs.botania.common.crafting.CompoundStateIngredient;
import velrondevs.botania.common.crafting.StateIngredientHelper;
import velrondevs.botania.common.crafting.TagExcludingStateIngredient;
import velrondevs.botania.common.crafting.TagStateIngredient;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "botania_flower_transmutation", modID = "botania")
public final class FlowerTransmutationEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation DAISY = id("pure_daisy");
    private static final ResourceLocation COPYING_DAISY = id("state_copying_pure_daisy");
    private static final ResourceLocation ORECHID = id("orechid");
    private static final ResourceLocation IGNEM = id("orechid_ignem");
    private static final ResourceLocation MARIMORPHOSIS = id("marimorphosis");
    private static final List<ResourceLocation> TYPES = List.of(DAISY, COPYING_DAISY, ORECHID, IGNEM, MARIMORPHOSIS);

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(DAISY, DAISY.toLanguageKey("block"), "botania", DAISY, DAISY));
        for (var type : List.of(ORECHID, IGNEM, MARIMORPHOSIS)) {
            registerCategory(RecipeEditorCategory.of(type, type.toLanguageKey("block"), "botania", type, type));
        }
        for (var type : TYPES) {
            var category = type.equals(COPYING_DAISY) ? DAISY : type;
            var title = type.equals(COPYING_DAISY) ? "白雏菊（复制方块状态）" : type.toLanguageKey("block");
            registerEditorType(RecipeEditorType.of(type, category, title, Data.class, Canvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPES.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var document = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(document)));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("botania", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    private static JsonElement encode(StateIngredient state) {
        return StateIngredientHelper.CODEC.encodeStart(ops(), state).getOrThrow();
    }

    private static StateIngredient decode(JsonElement value) {
        return StateIngredientHelper.CODEC.parse(ops(), value).getOrThrow();
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            json.add("input", encode(StateIngredientHelper.of(Blocks.STONE)));
            if (type.equals(DAISY)) {
                json.add("output", StateIngredientHelper.BLOCK_STATE_CODEC.encodeStart(ops(), Blocks.COBBLESTONE.defaultBlockState()).getOrThrow());
            } else if (type.equals(COPYING_DAISY)) {
                json.addProperty("output", "minecraft:cobblestone");
            } else {
                json.add("output", encode(StateIngredientHelper.of(Blocks.COAL_ORE)));
                json.addProperty("weight", 1);
                if (type.equals(MARIMORPHOSIS)) {
                    json.addProperty("biome_bonus", 0);
                    json.addProperty("biome_bonus_tag", "minecraft:is_overworld");
                }
            }
            document(json);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        private boolean daisy() { return entry.isType(DAISY) || entry.isType(COPYING_DAISY); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("botania_flower_transmutation_canvas", 140, 52);
            panel.addChildren(StationLayout.standardSlot(createIngredientSlot(0, JEI_SLOT_SIZE), "botania_flower_block_input", 22, 16),
                    StationLayout.arrow(58, 16),
                    StationLayout.standardSlot(createOutputSlot(0, JEI_SLOT_SIZE), "botania_flower_block_output", 102, 16));
            return StationLayout.centered(panel);
        }

        @Override public void load() {
            var json = getData().document();
            super.setVisualIngredient(0, RecipeIngredient.item(display(decode(json.get("input")))));
            var result = !daisy() ? display(decode(json.get("output"))) : outputState().getBlock().asItem().getDefaultInstance();
            super.setVisualOutput(0, result);
        }

        @Override public void save() {}

        @Override public void setVisualIngredient(int index, RecipeIngredient ingredient) {
            var stack = ingredient.toStack();
            if (stack.getItem() instanceof BlockItem item) updateIngredient("input", StateIngredientHelper.of(item.getBlock()));
        }

        @Override public void setVisualOutput(int index, ItemStack stack) {
            if (!(stack.getItem() instanceof BlockItem item)) return;
            if (daisy()) updateOutputState(item.getBlock().defaultBlockState());
            else updateIngredient("output", StateIngredientHelper.of(item.getBlock()));
        }

        private void updateIngredient(String field, StateIngredient state) {
            getData().document().add(field, encode(state));
            load();
        }

        private BlockState outputState() {
            var value = getData().document().get("output");
            return entry.isType(COPYING_DAISY) ? BuiltInRegistries.BLOCK.get(ResourceLocation.parse(value.getAsString())).defaultBlockState()
                    : StateIngredientHelper.BLOCK_STATE_CODEC.parse(ops(), value).getOrThrow();
        }

        private void updateOutputState(BlockState state) {
            var json = getData().document();
            if (entry.isType(COPYING_DAISY)) json.addProperty("output", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            else json.add("output", StateIngredientHelper.BLOCK_STATE_CODEC.encodeStart(ops(), state).getOrThrow());
            load();
        }

        @Override public void buildIngredientProperties(UIElement content) {
            buildStateIngredient(content, decode(getData().document().get("input")), state -> {
                updateIngredient("input", state);
                reloadProperties();
            });
        }

        @Override public void buildResultProperties(UIElement content) {
            if (daisy()) {
                buildState(content, outputState(), !entry.isType(COPYING_DAISY), state -> {
                    updateOutputState(state);
                    reloadProperties();
                });
            } else {
                buildStateIngredient(content, decode(getData().document().get("output")), state -> {
                    updateIngredient("output", state);
                    reloadProperties();
                });
            }
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (daisy()) {
                content.addChild(intField("转换刻数", json.has("time") ? json.get("time").getAsInt() : 150,
                        1, Integer.MAX_VALUE, value -> json.addProperty("time", value)));
            } else {
                content.addChild(intField("生成权重", json.get("weight").getAsInt(), 1, Integer.MAX_VALUE,
                        value -> json.addProperty("weight", value)));
            }
            if (entry.isType(MARIMORPHOSIS)) {
                content.addChild(intField("群系权重加成", json.get("biome_bonus").getAsInt(), 0, Integer.MAX_VALUE,
                        value -> json.addProperty("biome_bonus", value)));
                var tag = ResourceLocation.parse(json.get("biome_bonus_tag").getAsString());
                var tags = Platform.getFrozenRegistry().lookupOrThrow(Registries.BIOME).listTagIds().map(TagKey::location).toList();
                content.addChild(selector("加成群系标签", tags, tag, value -> Component.literal("#" + value),
                        value -> json.addProperty("biome_bonus_tag", value.toString())));
            }
            if (!entry.isType(COPYING_DAISY)) {
                var function = json.has("success_function") ? json.get("success_function").getAsString() : "";
                content.addChild(textField("转换后运行的函数", function, value -> {
                    if (value.isBlank()) json.remove("success_function");
                    else if (ResourceLocation.tryParse(value) != null) json.addProperty("success_function", value);
                }));
            }
        }
    }

    public static ItemStack display(StateIngredient ingredient) {
        var candidates = ingredient.getDisplayedStacks();
        return candidates.isEmpty() ? ItemStack.EMPTY : candidates.getFirst().copy();
    }

    private enum Rule {
        BLOCK("方块"), STATE("精确状态"), TAG("方块标签"), BLOCKS("多个方块"), ANY("候选条件"), EXCLUDE("标签排除");

        private final Component label;
        Rule(String label) { this.label = Component.literal(label); }
    }

    public static void buildStateIngredient(UIElement content, StateIngredient state, Consumer<StateIngredient> update) {
        Rule mode = switch (state) {
            case TagExcludingStateIngredient ignored -> Rule.EXCLUDE;
            case TagStateIngredient ignored -> Rule.TAG;
            case BlockStateStateIngredient ignored -> Rule.STATE;
            case BlockStateIngredient ignored -> Rule.BLOCK;
            case BlocksStateIngredient ignored -> Rule.BLOCKS;
            case CompoundStateIngredient ignored -> Rule.ANY;
            default -> throw new IllegalArgumentException("未知的植物魔法方块条件");
        };
        var base = state.getDisplayed().stream().findFirst().orElse(Blocks.STONE.defaultBlockState());
        content.addChild(RecipeCanvas.selector("方块匹配", List.of(Rule.values()), mode, value -> value.label, value -> {
            var defaultTag = TagKey.create(Registries.BLOCK, ResourceLocation.withDefaultNamespace("logs"));
            update.accept(switch (value) {
                case BLOCK -> StateIngredientHelper.of(base.getBlock());
                case STATE -> StateIngredientHelper.of(base);
                case TAG -> StateIngredientHelper.of(defaultTag);
                case BLOCKS -> StateIngredientHelper.of(List.of(base.getBlock(), Blocks.COBBLESTONE));
                case ANY -> StateIngredientHelper.compound(List.of(state, StateIngredientHelper.of(Blocks.COBBLESTONE)));
                case EXCLUDE -> StateIngredientHelper.tagExcluding(defaultTag, StateIngredientHelper.of(Blocks.OAK_LOG));
            });
        }));
        switch (state) {
            case TagExcludingStateIngredient excluded -> {
                var definition = encode(excluded).getAsJsonObject();
                var tag = ResourceLocation.parse(definition.get("tag").getAsString());
                var children = definition.getAsJsonArray("exclude").asList().stream().map(FlowerTransmutationEditor::decode).toList();
                tagControl(content, tag, value -> update.accept(StateIngredientHelper.tagExcluding(TagKey.create(Registries.BLOCK, value), children.toArray(StateIngredient[]::new))));
                buildChildren(content, children, values -> update.accept(StateIngredientHelper.tagExcluding(TagKey.create(Registries.BLOCK, tag), values.toArray(StateIngredient[]::new))));
            }
            case TagStateIngredient tag -> tagControl(content, tag.getTagId(), value -> update.accept(StateIngredientHelper.of(value)));
            case BlockStateStateIngredient exact -> buildState(content, exact.getState(), true, value -> update.accept(StateIngredientHelper.of(value)));
            case BlockStateIngredient block -> buildState(content, block.getBlock().defaultBlockState(), false, value -> update.accept(StateIngredientHelper.of(value.getBlock())));
            case BlocksStateIngredient blocks -> buildChildren(content, blocks.getBlocks().stream().map(StateIngredientHelper::of).toList(),
                    values -> update.accept(StateIngredientHelper.of(values.stream().map(value -> value.getDisplayed().getFirst().getBlock()).toList())), true);
            case CompoundStateIngredient group -> buildChildren(content, List.copyOf(group.getIngredients()), values -> update.accept(StateIngredientHelper.compound(values)));
            default -> throw new IllegalArgumentException("未知的植物魔法方块条件");
        }
    }

    private static void tagControl(UIElement content, ResourceLocation tag, Consumer<ResourceLocation> update) {
        var tags = BuiltInRegistries.BLOCK.getTagNames().map(TagKey::location).sorted().toList();
        content.addChild(RecipeCanvas.selector("方块标签", tags, tag, value -> Component.literal("#" + value), update));
    }

    private static void buildChildren(UIElement content, List<StateIngredient> children, Consumer<List<StateIngredient>> update) {
        buildChildren(content, children, update, false);
    }

    private static void buildChildren(UIElement content, List<StateIngredient> children, Consumer<List<StateIngredient>> update, boolean blocksOnly) {
        for (int index = 0; index < children.size(); index++) {
            int position = index;
            var child = children.get(index);
            var row = RecipeEditorUi.column().layout(layout -> layout.gapAll(2).paddingLeft(4));
            Consumer<StateIngredient> edit = selected -> {
                var changed = new ArrayList<>(children);
                changed.set(position, selected);
                update.accept(changed);
            };
            if (blocksOnly) buildState(row, child.getDisplayed().getFirst(), false, state -> edit.accept(StateIngredientHelper.of(state.getBlock())));
            else buildStateIngredient(row, child, edit);
            if (children.size() > 1) row.addChild(RecipeEditorUi.textButton(Component.literal("移除此条件"), null, event -> {
                var changed = new ArrayList<>(children);
                changed.remove(position);
                update.accept(changed);
            }));
            content.addChild(row);
        }
        content.addChild(RecipeEditorUi.textButton(Component.literal("添加方块条件"), null, event -> {
            var changed = new ArrayList<>(children);
            changed.add(StateIngredientHelper.of(Blocks.STONE));
            update.accept(changed);
        }));
    }

    private static void buildState(UIElement content, BlockState state, boolean withProperties, Consumer<BlockState> update) {
        content.addChild(PropertiesView.createBlockConfigurator("方块", state::getBlock, block -> update.accept(block.defaultBlockState())));
        if (withProperties) for (var property : state.getProperties()) addProperty(content, state, property, update);
    }

    private static <T extends Comparable<T>> void addProperty(UIElement content, BlockState state, Property<T> property, Consumer<BlockState> update) {
        content.addChild(RecipeCanvas.selector(property.getName(), List.copyOf(property.getPossibleValues()), state.getValue(property),
                value -> Component.literal(property.getName(value)), value -> update.accept(state.setValue(property, value))));
    }
}
