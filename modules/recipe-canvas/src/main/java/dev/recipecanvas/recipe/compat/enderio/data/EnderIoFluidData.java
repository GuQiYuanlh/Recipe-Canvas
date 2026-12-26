package dev.recipecanvas.recipe.compat.enderio.data;

import dev.recipecanvas.recipe.data.*;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;

public final class EnderIoFluidData {
    private FluidIngredientData value;
    public static EnderIoFluidData from(SizedFluidIngredient input,net.minecraft.core.HolderLookup.Provider registry) {
        var raw=SizedFluidIngredient.FLAT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE,registry),input).getOrThrow().getAsJsonObject();
        var view=raw.has("tag") ? FluidIngredientData.tag(ResourceLocation.parse(raw.get("tag").getAsString())).setAmount(input.amount())
                : FluidIngredientData.fluid(input.getFluids()[0]);
        return new EnderIoFluidData().setValue(view);
    }
    public FluidIngredientData getValue() { return value; }
    public EnderIoFluidData setValue(FluidIngredientData content) { value=content;return this; }
    public SizedFluidIngredient compile() {
        if(value.getKind()==FluidIngredientKind.FLUID) return SizedFluidIngredient.of(value.getFluid());
        return SizedFluidIngredient.of(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.FLUID,value.getTag()),value.getAmount());
    }
}
