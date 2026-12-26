package dev.recipecanvas.recipe.compat.ritual;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.project.RecipeModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

import java.util.List;

@LDLRegister(registry = RecipeAdapter.ID, name = "native_ritual_sources")
public final class NativeRitualEditor implements RecipeAdapter, RecipeImportHandler {
    enum Rule {
        CORE("ae2ltpp:core_upgrade", "封包核心升级", "core_upgrade", RitualCanvas.class),
        CATALYST("avaritia:infinity_catalyst", "无尽催化剂", "extreme_crafting_table", RitualCanvas.class),
        RETAINED("avaritia:no_consume_catalyst_shaped", "保留催化剂合成", "sculk_crafting_table", RitualCanvas.class),
        TABLE("avaritia:shaped_table", "无尽合成 · 有序", "crafting_table", RitualCanvas.class),
        INFUSER("masterfulbotany:infuser", "魔力灌注", "infuser", RitualCanvas.class),
        RUNES("masterfulbotany:rune_ritual", "符文仪式", "rune_ritual", RuneRitualCanvas.class),
        SHAPED("thaumaturge:arcane_workbench_shaped", "奥术工作台 · 有序", "arcane_workbench", RitualCanvas.class),
        SHAPELESS("thaumaturge:arcane_workbench_shapeless", "奥术工作台 · 无序", "arcane_workbench", RitualCanvas.class),
        CRUCIBLE("thaumaturge:crucible", "坩埚炼金", "crucible", RitualCanvas.class),
        BLUEPRINT("thaumaturge:dust_trigger_multiblock", "多方块转化", "salis_mundus", RitualCanvas.class),
        BLOCK("thaumaturge:dust_trigger_simple", "方块转化", "salis_mundus", RitualCanvas.class),
        TAG("thaumaturge:dust_trigger_tag", "方块标签转化", "salis_mundus", RitualCanvas.class),
        INFUSION("thaumaturge:infusion", "注魔仪式", "runic_matrix", RitualCanvas.class),
        ENCHANT("thaumaturge:infusion_enchantment", "注魔附魔", "runic_matrix", RitualCanvas.class),
        AUGMENT("thaumaturge:runic_augment", "符文增幅", "runic_matrix", RitualCanvas.class);

        final ResourceLocation type;
        final String title;
        final ResourceLocation station;
        final Class<? extends RecipeCanvas<?>> canvas;

        Rule(String type, String title, String station, Class<? extends RecipeCanvas<?>> canvas) {
            this.type = ResourceLocation.parse(type);
            this.title = title;
            this.station = ResourceLocation.fromNamespaceAndPath(this.type.getNamespace(), station);
            this.canvas = canvas;
        }

        static Rule find(ResourceLocation type) {
            for (var rule : values()) if (rule.type.equals(type) || rule.editorId().equals(type)) return rule;
            return null;
        }

        boolean grid() { return this == SHAPED || this == RETAINED || this == TABLE; }
        ResourceLocation editorId() { return this == CATALYST || this == RETAINED || this == TABLE ? type.withPrefix("workbench_source/") : type; }
        boolean altar() { return this == INFUSION || this == ENCHANT || this == AUGMENT; }
        String center() { return this == ENCHANT || this == AUGMENT ? "display_catalyst" : "catalyst"; }
        String result() { return this == INFUSER ? "output" : "result"; }
        String list() { return altar() ? "components" : "ingredients"; }
    }

    @Override public RecipeImportHandler importHandler() { return this; }
    @Override public boolean prefersSourceImport() { return true; }

    @Override public void registerEditorTypes() {
        var stations = new java.util.HashSet<ResourceLocation>();
        for (var rule : Rule.values()) {
            if (!ModList.get().isLoaded(rule.type.getNamespace())) continue;
            if (rule != Rule.TABLE && stations.add(rule.station)) registerCategory(RecipeEditorCategory.of(rule.station,
                    switch (rule) {
                        case SHAPED -> "奥术工作台";
                        case INFUSION -> "注魔祭坛";
                        case BLUEPRINT -> "世界转化";
                        default -> rule.title;
                    }, rule.type.getNamespace(), rule.type, rule.station));
            registerEditorType(RecipeEditorType.fromSource(rule.editorId(), rule.station, rule.title, Data.class, rule.canvas));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Rule.find(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value());
        var type = ResourceLocation.parse(json.get("type").getAsString());
        if (Rule.TABLE.type.equals(type)) return null;
        validate(Rule.find(type), json);
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), Rule.find(type).editorId()).setData(new Data().sourceRegistry(provider).document(json)));
    }

    static void validate(Rule rule, JsonObject json) {
        if (rule == Rule.RUNES) {
            if (!json.has("outputs") && !json.has("special_output")) throw new IllegalArgumentException("仪式缺少结果");
            if (json.has("outputs") && json.getAsJsonArray("outputs").size() > 16 || json.getAsJsonArray("inputs").size() > 32)
                throw new IllegalArgumentException("材料或产物数量超出仪式画布范围");
            var positions = new java.util.HashSet<String>();
            positions.add("0,0");
            for (var element : json.getAsJsonArray("runes")) {
                var rune = element.getAsJsonObject();
                int east = rune.get("x").getAsBigDecimal().intValueExact();
                int south = rune.get("z").getAsBigDecimal().intValueExact();
                if (east < -8 || east > 8 || south < -8 || south > 8 || !positions.add(east + "," + south))
                    throw new IllegalArgumentException("符文位置重叠或超出显示范围");
            }
        } else if (json.has(rule.list()) && json.getAsJsonArray(rule.list()).size() > (rule.altar() ? 16 : rule == Rule.CORE ? 8 : rule == Rule.CATALYST ? 81 : 9)) {
            throw new IllegalArgumentException("材料超出画布范围");
        }
    }

    public static final class Data extends NativeRecipeData {
        @Override public boolean usesSourceDocumentValidation(ResourceLocation type) { return Rule.TABLE.type.equals(type); }

        @Override public boolean canEditSource(JsonObject source) {
            if (!source.has("pattern") || !source.has("key") || !source.has("result")
                    || source.getAsJsonObject("key").entrySet().stream().noneMatch(pair ->
                    pair.getValue().isJsonArray() && pair.getValue().getAsJsonArray().size() == 1)) return false;
            var lines = source.getAsJsonArray("pattern");
            return !lines.isEmpty() && lines.size() <= 9 && lines.asList().stream().allMatch(line -> line.getAsString().length() <= 9);
        }

        @Override public void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder model) {
            var rule = Rule.find(type);
            var json = document();
            if (rule.grid()) model.item("pattern", RecipeModel.Role.INPUT, RecipeModel.Slots.FIXED).item("key", RecipeModel.Role.INPUT, RecipeModel.Slots.FIXED);
            if (json.has(rule.list())) model.item(rule.list(), RecipeModel.Role.INPUT, RecipeModel.Slots.COMPACT);
            if (json.has(rule.result())) model.item(rule.result(), RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE);
            for (String key : List.of("required_core", "catalyst", "display_catalyst", "per_level", "center")) if (json.has(key)) model.input(key);
            for (String key : List.of("mana", "vis", "instability", "tier", "fromColor", "toColor", "aspects", "crystals"))
                if (json.has(key)) model.parameter(key, RecipeModel.Resource.VALUE, "");
            if (rule == Rule.RUNES) {
                model.item("inputs", RecipeModel.Role.INPUT, RecipeModel.Slots.COMPACT).item("runes", RecipeModel.Role.CATALYST, RecipeModel.Slots.FIXED);
                if (json.has("outputs")) model.item("outputs", RecipeModel.Role.OUTPUT, RecipeModel.Slots.FIXED);
            }
        }
    }
}
