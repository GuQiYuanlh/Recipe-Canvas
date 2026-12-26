package dev.recipecanvas.recipe.compat.pipez;

import com.google.gson.JsonArray;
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
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "pipez_upgrade_components", modID = "pipez")
public final class PipeComponentEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation COPY = id("copy_components");
    private static final ResourceLocation CLEAR = id("clear_components");

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("pipez", path); }

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerEditorType(RecipeEditorType.of(COPY, VanillaRecipeEditorTypes.CRAFTING_TABLE, "复制管道设置", Data.class, Canvas.class));
        registerEditorType(RecipeEditorType.of(CLEAR, VanillaRecipeEditorTypes.CRAFTING_TABLE, "清除管道设置", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return COPY.equals(type) || CLEAR.equals(type);
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var json = Recipe.CODEC.encodeStart(ops, holder.value()).getOrThrow().getAsJsonObject();
        var type = ResourceLocation.parse(json.get("type").getAsString());
        var data = new Data();
        if (COPY.equals(type)) data.source = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get("source")).getOrThrow());
        data.target = RecipeImporter.importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops, json.get(COPY.equals(type) ? "target" : "item")).getOrThrow());
        data.components.clear();
        for (var entry : json.getAsJsonArray("components")) data.components.add(ResourceLocation.parse(entry.getAsString()));
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    public static final class Data implements RecipeBody {
        @Persisted private RecipeIngredient source = RecipeIngredient.tag(id("upgrades"));
        @Persisted private RecipeIngredient target = RecipeIngredient.item(BuiltInRegistries.ITEM.get(id("ultimate_upgrade")));
        @Persisted private List<ResourceLocation> components = new ArrayList<>(List.of(id("item"), id("fluid"), id("gas"), id("energy")));

        @Override public Recipe<?> compile(ResourceLocation type) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
            var json = new JsonObject();
            json.addProperty("type", type.toString());
            if (COPY.equals(type)) json.add("source", Ingredient.CODEC_NONEMPTY.encodeStart(ops, source.compile()).getOrThrow());
            json.add(COPY.equals(type) ? "target" : "item", Ingredient.CODEC_NONEMPTY.encodeStart(ops, target.compile()).getOrThrow());
            var list = new JsonArray();
            components.forEach(value -> list.add(value.toString()));
            json.add("components", list);
            return Recipe.CODEC.parse(ops, json).getOrThrow();
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var copy = entry.isType(COPY);
            var panel = StationLayout.panel("pipez_" + entry.getType().getPath() + "_canvas", 128, 50);
            if (copy) panel.addChild(slot(0, "设置来源", 20));
            panel.addChild(slot(1, copy ? "设置目标" : "清除设置的物品", copy ? 42 : 20));
            var result = createItemIcon(getData().target.toStack(), JEI_SLOT_SIZE).style(style -> style.tooltips(Component.literal(
                    copy ? "目标物品继承选定组件" : "从此物品移除选定组件")));
            panel.addChildren(StationLayout.arrow(69, 16), StationLayout.at(result, 96, 16, 18, 18));
            return StationLayout.centered(panel);
        }

        private UIElement slot(int index, String title, int left) {
            var slot = createIngredientSlot(index, JEI_SLOT_SIZE);
            slot.style(style -> style.tooltips(Component.literal(title)));
            return StationLayout.standardSlot(slot, "pipez_component_material_" + index, left, 16);
        }

        @Override public void load() {
            if (entry.isType(COPY)) loadIngredientSlot(0, getData().source);
            loadIngredientSlot(1, getData().target);
        }

        @Override public void save() {
            if (entry.isType(COPY)) getData().source = getVisualIngredient(0);
            getData().target = getVisualIngredient(1);
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var registered = BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().sorted().toList();
            var components = getData().components;
            content.addChild(sectionTitle(entry.isType(COPY) ? "复制的组件" : "清除的组件"));
            for (int index = 0; index < components.size(); index++) {
                int row = index;
                var selected = components.get(index);
                var choices = registered.stream().filter(choice -> choice.equals(selected) || !components.contains(choice)).toList();
                content.addChildren(selector("数据组件", choices, selected, id -> Component.literal(id.toString()), value -> components.set(row, value)),
                        WorkbenchTheme.button("移除", () -> { components.remove(row); reloadProperties(); }));
            }
            var firstUnused = registered.stream().filter(value -> value.getNamespace().equals("pipez") && !components.contains(value)).findFirst()
                    .or(() -> registered.stream().filter(value -> !components.contains(value)).findFirst());
            firstUnused.ifPresent(value -> content.addChild(WorkbenchTheme.button("添加数据组件", () -> { components.add(value); reloadProperties(); })));
        }
    }
}
