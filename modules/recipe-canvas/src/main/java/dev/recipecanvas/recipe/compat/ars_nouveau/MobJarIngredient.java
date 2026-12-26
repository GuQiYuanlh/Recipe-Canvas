package dev.recipecanvas.recipe.compat.ars_nouveau;

import com.hollingsworth.arsnouveau.common.items.data.MobJarData;
import com.hollingsworth.arsnouveau.setup.registry.DataComponentRegistry;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import dev.recipecanvas.recipe.RecipeRuntime;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import net.neoforged.neoforge.common.crafting.IngredientType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.Objects;
import java.util.stream.Stream;

/** A filled jar of the selected entity type, with any other selected stack components. */
public final class MobJarIngredient implements ICustomIngredient {
    private static final ResourceLocation JAR = ResourceLocation.parse("ars_nouveau:mob_jar");
    private static final MapCodec<MobJarIngredient> CODEC = ItemStack.SINGLE_ITEM_CODEC.<MobJarIngredient>flatXmap(
            stack -> {
                var jar = fromStack(stack);
                return jar == null ? DataResult.error(() -> "Expected a filled Ars Nouveau mob jar") : DataResult.success(jar);
            }, ingredient -> DataResult.success(ingredient.sample)).fieldOf("stack");
    private static final DeferredRegister<IngredientType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.INGREDIENT_TYPES, RecipeRuntime.MOD_ID);
    private static final DeferredHolder<IngredientType<?>, IngredientType<MobJarIngredient>> TYPE =
            TYPES.register("mob_jar", () -> new IngredientType<>(CODEC));

    private final ItemStack sample;
    private final ResourceLocation entity;
    private final DataComponentPatch otherComponents;

    private MobJarIngredient(ItemStack stack, ResourceLocation entity) {
        this.entity = entity;
        var jarComponent = DataComponentRegistry.MOB_JAR.get();
        this.otherComponents = stack.getComponentsPatch().forget(type -> type == jarComponent);
        this.sample = stack.copyWithCount(1);
        var entityTag = new CompoundTag();
        entityTag.putString("id", entity.toString());
        sample.set(jarComponent, new MobJarData(entityTag, null));
    }

    public static MobJarIngredient fromStack(ItemStack stack) {
        var entity = entityType(stack);
        return entity == null ? null : new MobJarIngredient(stack, entity);
    }

    public static ResourceLocation entityType(ItemStack stack) {
        if (!JAR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return null;
        var data = stack.get(DataComponentRegistry.MOB_JAR);
        return data == null ? null : data.entityTag()
                .map(tag -> tag.getString("id")).filter(id -> !id.isBlank())
                .map(ResourceLocation::tryParse).orElse(null);
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
    }

    @Override
    public boolean test(ItemStack candidate) {
        if (candidate == null || !candidate.is(sample.getItem()) || !entity.equals(entityType(candidate))) return false;
        for (var component : otherComponents.entrySet()) {
            if (!Objects.equals(component.getValue().orElse(null), candidate.get(component.getKey()))) return false;
        }
        return true;
    }

    @Override public Stream<ItemStack> getItems() { return Stream.of(sample.copy()); }
    @Override public boolean isSimple() { return false; }
    @Override public IngredientType<?> getType() { return TYPE.get(); }

    @Override
    public boolean equals(Object other) {
        return other instanceof MobJarIngredient jar && ItemStack.isSameItemSameComponents(sample, jar.sample);
    }

    @Override public int hashCode() { return ItemStack.hashItemAndComponents(sample); }
}
