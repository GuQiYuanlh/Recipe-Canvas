package dev.recipecanvas.recipe.runtime;

import java.util.*;
import java.util.function.Supplier;
import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.recipecanvas.RecipeCanvasMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public record WorkstationRecipe(boolean brewing,Ingredient base,Ingredient addition,ItemStack result,int levels,int quantity)
        implements Recipe<RecipeInput> {
    private static final DeferredRegister<RecipeType<?>> TYPES=DeferredRegister.create(Registries.RECIPE_TYPE,RecipeCanvasMod.ID);
    private static final DeferredRegister<RecipeSerializer<?>> FORMATS=DeferredRegister.create(Registries.RECIPE_SERIALIZER,RecipeCanvasMod.ID);
    private static final Supplier<RecipeType<WorkstationRecipe>> ANVIL=register("anvil",false);
    private static final Supplier<RecipeType<WorkstationRecipe>> BREW=register("brewing",true);

    public static void install(IEventBus bus) {
        TYPES.register(bus); FORMATS.register(bus);
        NeoForge.EVENT_BUS.addListener(WorkstationRecipe::anvil);
        NeoForge.EVENT_BUS.addListener(WorkstationRecipe::brew);
    }
    private static Supplier<RecipeType<WorkstationRecipe>> register(String name,boolean liquid) {
        FORMATS.register(name,()->new RecipeSerializer<WorkstationRecipe>() {
            private final MapCodec<WorkstationRecipe> format=RecordCodecBuilder.mapCodec(b->b.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("base").forGetter(WorkstationRecipe::base),
                Ingredient.CODEC_NONEMPTY.fieldOf("addition").forGetter(WorkstationRecipe::addition),
                ItemStack.CODEC.fieldOf("result").forGetter(WorkstationRecipe::result),
                Codec.intRange(1,1000000).optionalFieldOf("levels",1).forGetter(WorkstationRecipe::levels),
                Codec.intRange(1,liquid?1:99).optionalFieldOf("quantity",1).forGetter(WorkstationRecipe::quantity)
            ).apply(b,(left,right,product,xp,count)->new WorkstationRecipe(liquid,left,right,product,xp,count)));
            public MapCodec<WorkstationRecipe> codec() { return format; }
            public StreamCodec<RegistryFriendlyByteBuf,WorkstationRecipe> streamCodec() { return ByteBufCodecs.fromCodecWithRegistries(format.codec()); }
        });
        return TYPES.register(name,()->new RecipeType<WorkstationRecipe>() {
            @Override public String toString() { return RecipeCanvasMod.ID+":"+name; }
        });
    }
    public RecipeType<?> getType() { return (brewing?BREW:ANVIL).get(); }
    public RecipeSerializer<?> getSerializer() {
        return net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.get(dev.recipecanvas.recipe.RecipeRuntime.id(brewing?"brewing":"anvil"));
    }
    public ItemStack getResultItem(HolderLookup.Provider provider) { return result.copy(); }
    public ItemStack assemble(RecipeInput input,HolderLookup.Provider provider) { return result.copy(); }
    public boolean canCraftInDimensions(int width,int height) { return width*height>=2; }
    public boolean matches(RecipeInput input,Level level) { return input.size()>=2 && accepts(input.getItem(0),input.getItem(1)); }
    private boolean accepts(ItemStack left,ItemStack right) {
        return base.test(left) && addition.test(right) && right.getCount()>=quantity;
    }
    private static void anvil(AnvilUpdateEvent event) {
        if(!event.getOutput().isEmpty()) return;
        for(var row:event.getPlayer().level().getRecipeManager().getAllRecipesFor(ANVIL.get())) {
            var recipe=row.value();
            if(!recipe.accepts(event.getLeft(),event.getRight())) continue;
            event.setMaterialCost(recipe.quantity);
            event.setCost(recipe.levels);
            event.setOutput(recipe.result.copy());
            return;
        }
    }
    private static void brew(RegisterBrewingRecipesEvent event) {
        event.getBuilder().addRecipe(new net.neoforged.neoforge.common.brewing.IBrewingRecipe() {
            private List<RecipeHolder<WorkstationRecipe>> active() {
                var server=ServerLifecycleHooks.getCurrentServer();
                return server==null?List.of():server.getRecipeManager().getAllRecipesFor(BREW.get());
            }
            public boolean isInput(ItemStack stack) {
                for(var row:active()) if(row.value().base.test(stack)) return true;
                return false;
            }
            public boolean isIngredient(ItemStack stack) {
                for(var row:active()) if(row.value().addition.test(stack)) return true;
                return false;
            }
            public ItemStack getOutput(ItemStack left,ItemStack right) {
                for(var row:active()) if(row.value().accepts(left,right)) return row.value().result.copy();
                return ItemStack.EMPTY;
            }
        });
    }
}
