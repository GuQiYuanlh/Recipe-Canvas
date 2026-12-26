package dev.recipecanvas.recipe.compat.process;

import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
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

@LDLRegister(registry = RecipeAdapter.ID, name = "native_process_sources")
public final class NativeProcessEditor implements RecipeAdapter, RecipeImportHandler {
    enum Process {
        PARADOX("justdynathings:paradox_mixer", "悖论混合", "paradox_mixer"),
        REFORGE("justdynathings:reforger", "重铸", "reforger"),
        ENDER("enderio:enchanting", "附魔师", "enchanter"),
        MYSTICAL("mysticalagriculture:enchanter", "附魔台", "enchanter"),
        FISHING("productivebees:bee_fishing", "垂钓蜜蜂", "bee_cage"),
        SPAWNING("productivebees:bee_spawning", "蜂巢引蜂", "honey_treat");

        final ResourceLocation type;
        final String title;
        final ResourceLocation icon;

        Process(String name, String title, String icon) {
            type = ResourceLocation.parse(name);
            this.title = title;
            this.icon = ResourceLocation.fromNamespaceAndPath(type.getNamespace(), icon);
        }

        static Process find(ResourceLocation id) {
            for (var process : values()) if (process.type.equals(id) || process.editorId().equals(id)) return process;
            return null;
        }

        ResourceLocation editorId() {
            return switch (this) {
                case ENDER, MYSTICAL, FISHING, SPAWNING -> type.withPrefix("workbench_source/");
                default -> type;
            };
        }
    }

    @Override public RecipeImportHandler importHandler() { return this; }
    @Override public boolean prefersSourceImport() { return true; }

    @Override public void registerEditorTypes() {
        for (var process : Process.values()) {
            var type = process.type;
            if (!ModList.get().isLoaded(type.getNamespace())) continue;
            registerCategory(RecipeEditorCategory.of(type, process.title, type.getNamespace(), type, process.icon));
            registerEditorType(RecipeEditorType.fromSource(process.editorId(), type, process.title, Data.class, NativeProcessCanvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && Process.find(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())) != null;
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value());
        var type = ResourceLocation.parse(json.get("type").getAsString());
        var process = Process.find(type);
        if (process == Process.MYSTICAL && json.getAsJsonArray("ingredients").size() > 9)
            throw new IllegalArgumentException("通道数量超出当前画布范围");
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), process.editorId()).setData(new Data().sourceRegistry(provider).document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void describe(ResourceLocation type, ResourceLocation id, RecipeModel.Builder model) {
            var process = Process.find(type);
            for (var key : List.of("bonusLimit", "bonusMultiplier", "cost_multiplier")) if (document().has(key)) model.parameter(key, RecipeModel.Resource.VALUE, "");
            if (document().has("time")) model.parameter("time", RecipeModel.Resource.TIME, "tick");
            for (var key : List.of("chance", "chanceToUse")) if (document().has(key)) model.parameter(key, RecipeModel.Resource.CHANCE, "%");
            switch (process) {
                case PARADOX -> model.input("catalyst").field("input", RecipeModel.Resource.FLUID, RecipeModel.Role.INPUT, RecipeModel.Slots.SINGLE, "mB", false)
                        .field("output", RecipeModel.Resource.FLUID, RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE, "mB", false);
                case MYSTICAL -> model.item("ingredients", RecipeModel.Role.INPUT, RecipeModel.Slots.FIXED);
                case ENDER -> model.input("input");
                case REFORGE -> model.input("catalyst").input("input").item("output", RecipeModel.Role.OUTPUT, RecipeModel.Slots.SINGLE);
                case SPAWNING -> model.input("ingredient").input("spawn_item");
                default -> { }
            }
        }
    }
}
