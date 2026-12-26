package dev.recipecanvas.recipe.data.vanilla;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.gui.canvas.vanilla.SpecialCraftingCanvas;
import dev.recipecanvas.recipe.gui.canvas.vanilla.SpecialSmithingCanvas;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.files.RecipeDocuments;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@LDLRegister(registry = RecipeAdapter.ID, name = "vanilla_special_crafting")
public final class VanillaSpecialCrafting implements RecipeAdapter, RecipeImportHandler {
    private static final List<ResourceLocation> VANILLA = List.of(
            "crafting_decorated_pot", "crafting_special_armordye", "crafting_special_bannerduplicate",
            "crafting_special_bookcloning", "crafting_special_firework_rocket", "crafting_special_firework_star",
            "crafting_special_firework_star_fade", "crafting_special_mapcloning", "crafting_special_mapextending",
            "crafting_special_repairitem", "crafting_special_shielddecoration", "crafting_special_shulkerboxcoloring",
            "crafting_special_suspiciousstew", "crafting_special_tippedarrow"
    ).stream().map(ResourceLocation::withDefaultNamespace).toList();
    private static final Set<ResourceLocation> MOD_CATEGORIZED = types(
            "ae2:facade", "ae2cs:resonating_pattern_upgrade", "ae2cs:wireless_universal_terminal_combine",
            "pigmeecraft:creative_pigmee_duplication", "pigmeecraft:hyperdimensional_pigmee_conversion",
            "pigmeecraft:rainbow_pigmee_color_cycle", "pigmeecraft:feed_transcendent_pigmee", "pigmeecraft:pigmee_tank",
            "sophisticatedbackpacks:sleeping_upgrade_dye", "anvilcraft:celestial_anvil",
            "twilightforest:casket_repair_recipe", "twilightforest:emperors_cloth_recipe", "twilightforest:essence_repair_recipe",
            "twilightforest:magic_map_cloning_recipe", "twilightforest:maze_map_cloning_recipe",
            "twilightforest:moonworm_queen_repair_recipe", "twilightforest:travellers_vest_gloves_merge_recipe",
            "anvilcraft:canning_food", "anvilcraft:pill_recipe",
            "botania:aesir_ring_combine", "botania:ancient_will_attach", "botania:black_hole_talisman_extract", "botania:clerical_colorizer_dye",
            "botania:composite_lens", "botania:cosmetic_attach", "botania:cosmetic_remove", "botania:keep_ivy", "botania:laputa_shard_upgrade",
            "botania:lens_dye", "botania:mana_gun_add_clip", "botania:mana_gun_add_lens", "botania:mana_gun_remove_lens", "botania:merge_vial",
            "botania:phantom_ink_apply", "botania:spell_cloth_apply", "botania:split_lens", "botania:terra_pick_tipping",
            "constructionwand:wand_upgrade", "extrabotany:das_rheingold_change_bind",
            "extrabotany:potion_lens_change_potion", "extrabotany:wand_of_the_forest_extension",
            "mekanism:bin_extract", "mekanism:bin_insert", "mekanism:clear_configuration", "mekanism_extras:bin_extract", "mekanism_extras:bin_insert",
            "modularrouters:guide_book", "modularrouters:module_reset", "modularrouters:breaker_module", "modularrouters:extruder_module_1",
            "sfm:disk_reset", "sfm:label_gun_reset", "sophisticatedbackpacks:backpack_dye", "sophisticatedcore:ender_linker_clear",
            "sophisticatedcore:ender_linker_endpoint", "sophisticatedcore:upgrade_clear", "sophisticatedstorage:barrel_material",
            "sophisticatedstorage:flat_top_barrel_toggle", "sophisticatedstorage:storage_dye"
    );
    private static final Set<ResourceLocation> MOD_FIXED = types(
            "ae2:add_item_upgrade", "ae2:remove_item_upgrade",
            "thaumaturge:label_filter", "thaumaturge:primordial_pearl_repair", "thaumaturge:salis_mundus",
            "dysoncubeproject_addon:ae2_compression_pattern", "dysoncubeproject_addon:dyson_exact_fluid_storage_cell",
            "dysoncubeproject_addon:dyson_exact_storage_cell", "dysoncubeproject_addon:dyson_fluid_storage_cell", "dysoncubeproject_addon:dyson_storage_cell",
            "jdte:ultimate_time_wand_entity_upgrade", "mysticalagriculture:soul_jar_empty",
            "wcwt:wcwt_universal_terminal_combine", "wcwt:wireless_comprehensive_work_terminal"
    );
    private static final Set<ResourceLocation> FIXED_SMITHING = types(
            "apotheosis:malice", "apotheosis:socketing", "apotheosis:supremacy", "apotheosis:unnaming", "apotheosis:withdrawal");

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var type : java.util.stream.Stream.concat(VANILLA.stream(), java.util.stream.Stream.concat(MOD_CATEGORIZED.stream(), MOD_FIXED.stream())).toList()) {
            if (!VANILLA.contains(type) && !ModList.get().isLoaded(type.getNamespace())) continue;
            registerEditorType(RecipeEditorType.of(type, VanillaRecipeEditorTypes.CRAFTING_TABLE, type.toString(),
                    Data.class, SpecialCraftingCanvas.class));
        }
        for (var type : FIXED_SMITHING) {
            if (ModList.get().isLoaded(type.getNamespace())) registerEditorType(RecipeEditorType.of(type,
                    VanillaRecipeEditorTypes.SMITHING_TABLE, type.toString(), Data.class, SpecialSmithingCanvas.class));
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        if (holder == null) return false;
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return holder.value() instanceof CraftingRecipe && (VANILLA.contains(type) || MOD_CATEGORIZED.contains(type) || MOD_FIXED.contains(type))
                || holder.value() instanceof SmithingRecipe && FIXED_SMITHING.contains(type);
    }

    private static Set<ResourceLocation> types(String... values) {
        return List.of(values).stream().map(ResourceLocation::parse).collect(Collectors.toUnmodifiableSet());
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, provider);
        var data = new Data().document(RecipeDocuments.encodeNativeRecipe(ops, holder.value()));
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void describe(ResourceLocation type, ResourceLocation id, dev.recipecanvas.project.RecipeModel.Builder model) {
            model.fixedAlgorithm();
            if (!MOD_FIXED.contains(type) && !FIXED_SMITHING.contains(type))
                model.parameter("category", dev.recipecanvas.project.RecipeModel.Resource.VALUE, "");
        }

        @Override public void applyDefaultData(ResourceLocation type) {
            var definition = new JsonObject();
            definition.addProperty("type", type.toString());
            if (!MOD_FIXED.contains(type) && !FIXED_SMITHING.contains(type)) definition.addProperty("category", "misc");
            document(definition);
        }
    }
}
