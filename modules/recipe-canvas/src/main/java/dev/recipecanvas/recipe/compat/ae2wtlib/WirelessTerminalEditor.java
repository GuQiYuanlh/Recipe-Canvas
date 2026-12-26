package dev.recipecanvas.recipe.compat.ae2wtlib;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.canvas.StationLayout;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.data.RecipeIngredient;
import dev.recipecanvas.recipe.data.vanilla.VanillaRecipeEditorTypes;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

@LDLRegister(registry = RecipeAdapter.ID, name = "ae2wtlib_wireless_terminals", modID = "ae2wtlib")
public final class WirelessTerminalEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation UPGRADE = id("upgrade");
    private static final ResourceLocation COMBINE = id("combine");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("ae2wtlib", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerEditorType(RecipeEditorType.of(UPGRADE, VanillaRecipeEditorTypes.CRAFTING_TABLE, "无线终端升级", Data.class, Canvas.class));
        registerEditorType(RecipeEditorType.of(COMBINE, VanillaRecipeEditorTypes.CRAFTING_TABLE, "无线终端合并", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return UPGRADE.equals(type) || COMBINE.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var type = ResourceLocation.parse(json.get("type").getAsString());
        var data = new Data();
        if (UPGRADE.equals(type)) {
            data.first = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("terminal")).getOrThrow());
            data.firstDefinition = json.get("terminalName").getAsString();
        } else {
            data.first = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("terminalA")).getOrThrow());
            data.second = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("terminalB")).getOrThrow());
            data.firstDefinition = json.get("terminalAName").getAsString();
            data.secondDefinition = json.get("terminalBName").getAsString();
        }
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient first = RecipeIngredient.item(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:wireless_crafting_terminal")));
        @Persisted private RecipeIngredient second = RecipeIngredient.item(BuiltInRegistries.ITEM.get(id("wireless_pattern_encoding_terminal")));
        @Persisted private String firstDefinition = "crafting";
        @Persisted private String secondDefinition = "pattern_encoding";

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (UPGRADE.equals(type)) {
                json.add("terminal", Ingredient.CODEC_NONEMPTY.encodeStart(ops, first.compile()).getOrThrow());
                json.addProperty("terminalName", firstDefinition);
            } else {
                json.add("terminalA", Ingredient.CODEC_NONEMPTY.encodeStart(ops, first.compile()).getOrThrow());
                json.add("terminalB", Ingredient.CODEC_NONEMPTY.encodeStart(ops, second.compile()).getOrThrow());
                json.addProperty("terminalAName", firstDefinition);
                json.addProperty("terminalBName", secondDefinition);
            }
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var panel = StationLayout.panel("ae2wtlib_" + entry.getType().getPath() + "_canvas", 144, 50);
            var universal = new ItemStack(BuiltInRegistries.ITEM.get(id("wireless_universal_terminal")));
            if (entry.isType(UPGRADE)) panel.addChild(StationLayout.at(createItemIcon(universal, JEI_SLOT_SIZE), 18, 16, 18, 18));
            else panel.addChild(slot(1, "第二个终端", 18));
            panel.addChildren(slot(0, "第一个终端", 42), StationLayout.arrow(74, 16),
                    StationLayout.at(createItemIcon(universal, JEI_SLOT_SIZE), 110, 16, 18, 18));
            return StationLayout.centered(panel);
        }

        private UIElement slot(int index, String title, int left) {
            var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
            slot.style(style -> style.tooltips(Component.literal(title)));
            return StationLayout.standardSlot(slot, "ae2wtlib_terminal_" + index, left, 16);
        }

        @Override public void load() {
            loadIngredientSlot(0, getData().first);
            if (entry.isType(COMBINE)) loadIngredientSlot(1, getData().second);
        }

        @Override public void save() {
            getData().first = getVisualIngredient(0);
            if (entry.isType(COMBINE)) getData().second = getVisualIngredient(1);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var available = terminalNames();
            addDefinition(content, "第一个终端的功能", available, getData().firstDefinition, value -> getData().firstDefinition = value);
            if (entry.isType(COMBINE)) addDefinition(content, "第二个终端的功能", available, getData().secondDefinition, value -> getData().secondDefinition = value);
        }

        private static void addDefinition(UIElement content, String label, List<String> available, String current, Consumer<String> update) {
            var choices = java.util.stream.Stream.concat(java.util.stream.Stream.of(current), available.stream()).distinct().toList();
            content.addChild(selector(label, choices, current, Component::literal, update));
        }

        private static List<String> terminalNames() {
            var game = Minecraft.getInstance();
            var server = game.getSingleplayerServer();
            if (server == null && game.level == null) return List.of();
            var manager = server == null ? game.level.getRecipeManager() : server.getRecipeManager();
            var provider = server == null ? game.level.registryAccess() : server.registryAccess();
            var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
            var names = new TreeSet<String>();
            for (var holder : manager.getRecipes()) {
                var serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
                if (!UPGRADE.equals(serializer) && !COMBINE.equals(serializer)) continue;
                Recipe.CODEC.encodeStart(ops, holder.value()).result().ifPresent(value -> {
                    var json = value.getAsJsonObject();
                    for (var key : List.of("terminalName", "terminalAName", "terminalBName")) {
                        if (json.has(key)) names.add(json.get(key).getAsString());
                    }
                });
            }
            return List.copyOf(names);
        }
    }
}
