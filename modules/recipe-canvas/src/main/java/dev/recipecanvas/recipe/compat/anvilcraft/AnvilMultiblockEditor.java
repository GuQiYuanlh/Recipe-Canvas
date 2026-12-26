package dev.recipecanvas.recipe.compat.anvilcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import com.lowdragmc.lowdraglib2.utils.data.BlockInfo;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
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
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.List;
import java.util.stream.IntStream;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft_structure_recipes", modID = "anvilcraft")
public final class AnvilMultiblockEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation MULTIBLOCK = id("multiblock");
    private static final ResourceLocation SEQUENCE = id("4d_multiblock");
    private static final ResourceLocation CONVERSION = id("multiblock_conversion");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("anvilcraft", path); }
    private static RegistryOps<JsonElement> ops() { return RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry()); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register(MULTIBLOCK, "铁砧多方块合成");
        register(SEQUENCE, "铁砧四维多方块");
        register(CONVERSION, "铁砧多方块转换");
    }

    private void register(ResourceLocation type, String title) {
        registerCategory(RecipeEditorCategory.of(type, title, type.getNamespace(), type, ResourceLocation.withDefaultNamespace("anvil")));
        registerEditorType(RecipeEditorType.of(type, type, title, Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return MULTIBLOCK.equals(type) || SEQUENCE.equals(type) || CONVERSION.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var pattern = JsonParser.parseString("""
                    {"grid":[["   ","   ","   "],["   "," 0 ","   "],["   ","   ","   "]],"mapping":{"0":{"blocks":"minecraft:iron_block"}}}
                    """).getAsJsonObject();
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (CONVERSION.equals(type)) {
                json.add("inputPattern", pattern);
                var result = pattern.deepCopy();
                result.getAsJsonObject("mapping").getAsJsonObject("0").addProperty("blocks", "minecraft:gold_block");
                json.add("outputPattern", result);
            } else {
                if (SEQUENCE.equals(type)) {
                    var stages = new JsonArray();
                    stages.add(pattern);
                    stages.add(pattern.deepCopy());
                    stages.add(pattern.deepCopy());
                    json.add("definitions", stages);
                } else json.add("pattern", pattern);
                json.add("result", ItemStack.CODEC.encodeStart(ops(), new ItemStack(Items.GOLD_BLOCK)).getOrThrow());
            }
            document(json);
        }
    }

    private record Cell(int row, int column) {}

    public static final class Canvas extends RecipeCanvas<Data> {
        private final UIElement body = RecipeEditorUi.column().layout(layout -> layout.widthPercent(100).minWidth(0).maxWidth(480).gapAll(5).paddingAll(7));
        private Scene scene;
        private boolean sliceOnly;
        private boolean differences;
        private boolean markers;
        private int stage;
        private int layer;

        @Override public void copyViewState(RecipeCanvas<?> source) {
            var previous = (Canvas) source;
            stage = previous.stage;
            layer = previous.layer;
            sliceOnly = previous.sliceOnly;
            differences = previous.differences;
            scene = previous.scene;
        }
        private int width;

        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() { return body.setId("anvilcraft_" + entry.getType().getPath() + "_canvas"); }
        @Override public void save() {}

        @Override public void load() {
            body.clearAllChildren();
            var patterns = patterns();
            stage = Math.min(stage, patterns.size() - 1);
            var grid = pattern().getAsJsonArray("grid");
            layer = Math.min(layer, grid.size() - 1);
            var rows = grid.get(layer).getAsJsonArray();
            width = rows.get(0).getAsString().length();
            var toolbar = RecipeEditorUi.row().layout(layout -> layout.gapAll(4));
            toolbar.addChild(WorkbenchTheme.button(sliceOnly ? "显示全体" : "仅看本层", () -> { sliceOnly = !sliceOnly; load(); }));
            toolbar.addChild(WorkbenchTheme.button("重置视角", () -> { scene = null; load(); }));
            if (patterns.size() > 1) toolbar.addChild(WorkbenchTheme.button(differences ? "全部方块" : "阶段差异", () -> {
                differences = !differences;
                load();
            }));
            body.addChild(toolbar);
            var views = RecipeEditorUi.row().layout(layout -> layout.gapAll(8).widthPercent(100));
            var slice = RecipeEditorUi.column().layout(layout -> layout.gapAll(3).widthPercent(41).flexShrink(0));
            var other = patterns.size() > 1 ? patterns.get(stage == 0 ? 1 : stage - 1) : null;
            var changed = AnvilStructureDiff.between(pattern(), other);
            views.addChildren(structure(grid, changed), slice);
            body.addChild(views);
            if (other != null) slice.addChild(sectionTitle("与阶段 " + (stage == 0 ? 2 : stage) + " 相差 " + changed.size() + " 格"));
            if (patterns.size() > 1) slice.addChild(selector(entry.isType(CONVERSION) ? "转换阶段" : "结构顺序", indexes(patterns.size()), stage,
                    index -> Component.literal(entry.isType(CONVERSION) ? index == 0 ? "转换前" : "转换后" : "阶段 " + (index + 1)), index -> {
                        stage = index;
                        selectRecipe();
                        load();
                    }));
            slice.addChild(selector("高度层", indexes(grid.size()), layer,
                    index -> Component.literal("层 " + (index + 1)), index -> { layer = index; selectRecipe(); load(); }));
            for (int row = 0; row < rows.size(); row++) {
                var line = RecipeEditorUi.row().layout(layout -> layout.gapAll(1).flexShrink(0));
                for (int column = 0; column < rows.get(row).getAsString().length(); column++) {
                    var cell = new Cell(row, column);
                    var symbol = symbol(cell);
                    var slot = createEditorSlot(JEI_SLOT_SIZE).setItem(new ItemStack(preview(symbol)), false);
                    slot.setId("anvil_structure_cell_" + row + "_" + column);
                    boolean different = changed.contains(new BlockPos(column, layer, row));
                    if (different && differences) slot.style(style -> style.backgroundTexture(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0xff866325)));
                    slot.style(style -> style.tooltips(Component.literal(String.format("X %d · Y %d · Z %d · %s%s", cell.column, layer, cell.row,
                            describe(symbol), different ? " · 谓词变化" : ""))));
                    bindSlotSelection(slot, SlotSelection.ingredient(row * width + column));
                    line.addChild(slot);
                }
                slice.addChild(line);
            }
            body.addChild(RecipeEditorUi.label(Component.literal("拖动旋转 · 滚轮缩放 · 点击方块编辑对应切片")));
            if (markers) body.addChild(RecipeEditorUi.label(Component.literal("浅蓝玻璃标记无独立模型的占用格，不改变配方")));
            var document = getData().document();
            if (!entry.isType(CONVERSION)) body.addChild(field("结构产物", PropertiesView.createItemStackConfigurator("结构产物", () -> result(document), stack -> {
                if (!stack.isEmpty()) document.add("result", ItemStack.CODEC.encodeStart(ops(), stack).getOrThrow());
            })));
        }

        private UIElement structure(JsonArray grid, java.util.Set<BlockPos> changed) {
            markers = false;
            var world = new TrackedDummyWorld();
            var positions = new java.util.ArrayList<BlockPos>();
            var states = new java.util.HashMap<Character, BlockState>();
            for (int height = 0; height < grid.size(); height++) {
                if (sliceOnly && height != layer) continue;
                var lines = grid.get(height).getAsJsonArray();
                for (int row = 0; row < lines.size(); row++) {
                    String line = lines.get(row).getAsString();
                    for (int column = 0; column < line.length(); column++) {
                        var pos = new BlockPos(column, height, row);
                        if (differences && !changed.contains(pos)) continue;
                        var state = states.computeIfAbsent(line.charAt(column), this::displayState);
                        if (state.isAir()) continue;
                        positions.add(pos);
                        world.addBlock(pos, new BlockInfo(state));
                    }
                }
            }
            if (positions.isEmpty()) return RecipeEditorUi.label(Component.literal("当前视图无可显示方块，请用切片选格")).layout(layout -> layout.flex(1));
            var previous = scene;
            scene = new Scene().createScene(world).setTickWorld(false).setDraggable(true).setScalable(true)
                    .setIntractable(true).setRenderFacing(true).setRenderSelect(true).setRenderedCore(positions);
            scene.setId("anvil_structure_scene");
            scene.layout(layout -> layout.flex(1).minWidth(0).height(164));
            if (previous != null) scene.setCameraYawAndPitch(previous.getRotationYaw(), previous.getRotationPitch()).setZoom(previous.getZoom());
            scene.setOnSelected((pos, face) -> {
                if (!positions.contains(pos)) return;
                if (layer != pos.getY()) { layer = pos.getY(); load(); }
                selectSlot(SlotSelection.ingredient(pos.getZ() * width + pos.getX()));
            });
            return scene;
        }

        private BlockState displayState(char symbol) {
            var state = previewState(symbol);
            if (state.isAir() || !sliceOnly && !differences || !state.getFluidState().isEmpty()) return state;
            var model = net.minecraft.client.Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            var random = net.minecraft.util.RandomSource.create(42);
            var data = net.neoforged.neoforge.client.model.data.ModelData.EMPTY;
            if (!model.getQuads(state, null, random, data, null).isEmpty()) return state;
            for (var face : net.minecraft.core.Direction.values()) {
                if (!model.getQuads(state, face, random, data, null).isEmpty()) return state;
            }
            markers = true;
            return Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
        }

        private BlockState previewState(char symbol) {
            var state = preview(symbol).defaultBlockState();
            var predicate = predicate(symbol);
            if (predicate == null || !predicate.has("properties") || predicate.getAsJsonArray("properties").isEmpty()) return state;
            for (var pair : predicate.getAsJsonArray("properties").get(0).getAsJsonObject().entrySet()) {
                var property = state.getBlock().getStateDefinition().getProperty(pair.getKey());
                if (property != null && pair.getValue().isJsonPrimitive()) state = withProperty(state, property, pair.getValue().getAsString());
            }
            return state;
        }

        private static <T extends Comparable<T>> BlockState withProperty(BlockState state, Property<T> property, String value) {
            return property.getValue(value).map(parsed -> state.setValue(property, parsed)).orElse(state);
        }

        private String describe(char symbol) {
            var predicate = predicate(symbol);
            if (predicate == null) return symbol == ' ' ? "未约束" : "缺少映射：" + symbol;
            var blocks = BlockProcessEditor.resolveBlocks(predicate);
            if (blocks.isEmpty()) return "无法解析：" + symbol;
            return symbol + " · " + blocks.getFirst().getName().getString() + (blocks.size() > 1 ? " 等 " + blocks.size() + " 种" : "");
        }

        private static List<Integer> indexes(int count) { return IntStream.range(0, count).boxed().toList(); }

        private static ItemStack result(JsonObject json) { return ItemStack.CODEC.parse(ops(), json.get("result")).getOrThrow(); }

        private List<JsonObject> patterns() {
            var json = getData().document();
            if (entry.isType(CONVERSION)) return List.of(json.getAsJsonObject("inputPattern"), json.getAsJsonObject("outputPattern"));
            if (entry.isType(SEQUENCE)) return json.getAsJsonArray("definitions").asList().stream().map(JsonElement::getAsJsonObject).toList();
            return List.of(json.getAsJsonObject("pattern"));
        }

        private JsonObject pattern() { return patterns().get(stage); }
        private JsonObject mapping() { return pattern().getAsJsonObject("mapping"); }
        private JsonArray rows() { return pattern().getAsJsonArray("grid").get(layer).getAsJsonArray(); }
        private char symbol(Cell cell) { return rows().get(cell.row).getAsString().charAt(cell.column); }
        private JsonObject predicate(char symbol) { return mapping().getAsJsonObject(String.valueOf(symbol)); }

        private Block preview(char symbol) {
            var predicate = predicate(symbol);
            return predicate == null ? Blocks.AIR : BlockProcessEditor.resolveBlocks(predicate).stream().findFirst().orElse(Blocks.AIR);
        }

        private char addSymbol(JsonObject predicate) {
            for (char symbol : SHAPED_SYMBOLS) {
                var key = String.valueOf(symbol);
                if (mapping().has(key)) continue;
                mapping().add(key, predicate);
                return symbol;
            }
            throw new IllegalArgumentException("结构方块映射已满");
        }

        private void setBlock(Cell cell, Block block) {
            var predicate = new JsonObject();
            predicate.addProperty("blocks", BuiltInRegistries.BLOCK.getKey(block).toString());
            for (var pair : mapping().entrySet()) {
                if (pair.getValue().equals(predicate)) { write(cell, pair.getKey().charAt(0)); return; }
            }
            write(cell, addSymbol(predicate));
        }

        private void write(Cell cell, char symbol) {
            var rows = rows();
            var line = new StringBuilder(rows.get(cell.row).getAsString());
            var previous = line.charAt(cell.column);
            line.setCharAt(cell.column, symbol);
            rows.set(cell.row, new com.google.gson.JsonPrimitive(line.toString()));
            boolean used = pattern().getAsJsonArray("grid").asList().stream().flatMap(slice -> slice.getAsJsonArray().asList().stream())
                    .anyMatch(row -> row.getAsString().indexOf(previous) >= 0);
            if (!used) mapping().remove(String.valueOf(previous));
            load();
            reloadProperties();
        }

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            if (index < 0 || width == 0) return false;
            var cell = new Cell(index / width, index % width);
            if (cell.row >= rows().size() || cell.column >= rows().get(cell.row).getAsString().length()) return false;
            var selected = symbol(cell);
            long references = pattern().getAsJsonArray("grid").asList().stream().flatMap(slice -> slice.getAsJsonArray().asList().stream())
                    .mapToLong(line -> line.getAsString().chars().filter(value -> value == selected).count()).sum();
            content.addChild(sectionTitle("X " + cell.column + " · Y " + layer + " · Z " + cell.row + " · " + describe(selected)));
            var choices = new java.util.ArrayList<>(mapping().keySet().stream().sorted().toList());
            if (!choices.contains(" ")) choices.addFirst(" ");
            content.addChild(selector("格子方块映射", choices, String.valueOf(selected), choice -> choice.isBlank() ? Component.literal("空格")
                    : Component.literal(choice + " · ").append(preview(choice.charAt(0)).getName()), choice -> write(cell, choice.charAt(0))));
            var predicate = predicate(selected);
            if (predicate != null) {
                if (references > 1) content.addChild(sectionTitle("此映射影响 " + references + " 格；只改一格请先独立编辑"));
                BlockProcessEditor.Canvas.inputProperties(content, predicate, () -> { load(); reloadProperties(); });
                content.addChild(WorkbenchTheme.button("独立编辑此格", () -> write(cell, addSymbol(predicate.deepCopy()))));
            }
            content.addChild(PropertiesView.createBlockConfigurator("替换此格方块", () -> preview(selected), block -> setBlock(cell, block)));
            return true;
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var json = getData().document();
            if (entry.isType(SEQUENCE)) content.addChildren(
                    WorkbenchTheme.button("在当前阶段后复制结构", () -> {
                        var stages = json.getAsJsonArray("definitions").asList();
                        stages.add(stage + 1, pattern().deepCopy());
                        stage++;
                        load();
                    }),
                    WorkbenchTheme.button("移除当前阶段", () -> {
                        var stages = json.getAsJsonArray("definitions");
                        if (stages.size() > 1) { stages.remove(stage); load(); }
                    }));
            if (entry.isType(CONVERSION)) {
                boolean hasAction = json.has("modifySpawnerAction");
                content.addChild(switchField("保留并迁移刷怪笼数据", hasAction, enabled -> {
                    if (enabled) json.add("modifySpawnerAction", JsonParser.parseString("{\"fromPos\":[0,0,0],\"toPos\":[0,0,0]}"));
                    else json.remove("modifySpawnerAction");
                    reloadProperties();
                }));
                if (hasAction) {
                    var action = json.getAsJsonObject("modifySpawnerAction");
                    position(content, action, "fromPos", "源刷怪笼偏移");
                    position(content, action, "toPos", "目标刷怪笼偏移");
                }
            }
        }

        private static void position(UIElement content, JsonObject owner, String key, String title) {
            content.addChild(sectionTitle(title));
            var position = BlockPos.CODEC.parse(ops(), owner.get(key)).getOrThrow();
            var coordinates = new int[]{position.getX(), position.getY(), position.getZ()};
            for (int index = 0; index < coordinates.length; index++) {
                int axis = index;
                content.addChild(intField(List.of("X", "Y", "Z").get(index), coordinates[index], Integer.MIN_VALUE, Integer.MAX_VALUE, value -> {
                    coordinates[axis] = value;
                    owner.add(key, BlockPos.CODEC.encodeStart(ops(), new BlockPos(coordinates[0], coordinates[1], coordinates[2])).getOrThrow());
                }));
            }
        }
    }
}
