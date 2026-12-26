package dev.recipecanvas.recipe.compat.anvilcraft;

import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.runtime.importer.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

@LDLRegister(registry = RecipeAdapter.ID, name = "anvilcraft", modID = "anvilcraft")
public final class AnvilRecipeEditorTypes implements RecipeAdapter, RecipeImportHandler {
    private final java.util.Set<ResourceLocation> supported = new java.util.HashSet<>();

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        register("stamping", "铁砧冲压", "anvilcraft:stamping_platform");
        register("item_crush", "铁砧物品粉碎", "anvilcraft:crushing_table");
        register("mesh", "铁砧筛分", "anvilcraft:sifting_table");
        register("item_compress", "铁砧物品压缩", "minecraft:anvil");
        register("item_inject", "铁砧物品注入", "minecraft:anvil");
        register("solid_liquid", "铁砧固液混合", "minecraft:cauldron");
        register("unpack", "铁砧拆包", "minecraft:anvil");
        register("super_heating", "铁砧超热加工", "anvilcraft:ember_anvil");
        register("fast_cooking", "铁砧快煮", "minecraft:cauldron");
        register("time_warp", "铁砧时移", "anvilcraft:spectral_anvil");
        register("neutron_irradiation", "中子辐照", "anvilcraft:neutron_irradiator");
        register("energy_weapon_make", "能量武器组装", "anvilcraft:tesla_tower");
        register("jewel_crafting", "珠宝加工", "anvilcraft:jewelcrafting_table");
        register("stamping_unique_items", "不同材料冲压", "anvilcraft:stamping_platform");
        if (net.neoforged.fml.ModList.get().isLoaded("anvilcraft_pigsplus")) {
            register("anvilcraft_pigsplus", "precision_electromagnetic_processing", "精密电磁加工", "anvilcraft_pigsplus:precision_magnetic_pivot");
            register("anvilcraft_pigsplus", "soul_vine_growth", "灵魂藤蔓生长", "minecraft:weeping_vines");
            register("anvilcraft_pigsplus", "beam_casting", "束流铸造", "anvilcraft_pigsplus:beam_heat_converter");
        }
    }

    private void register(String path, String title, String workstation) {
        register("anvilcraft", path, title, workstation);
    }

    private void register(String owner, String path, String title, String workstation) {
        var id = ResourceLocation.fromNamespaceAndPath(owner, path);
        supported.add(id);
        registerCategory(RecipeEditorCategory.of(id, title, owner, id, ResourceLocation.parse(workstation)));
        registerEditorType(RecipeEditorType.of(id, id, title, AnvilRecipeData.class, AnvilRecipeCanvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && supported.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(new RecipeEntry().setRecipeId(holder.id()).setType(ResourceLocation.parse(json.get("type").getAsString()))
                .setData(new AnvilRecipeData().document(json)));
    }
}
