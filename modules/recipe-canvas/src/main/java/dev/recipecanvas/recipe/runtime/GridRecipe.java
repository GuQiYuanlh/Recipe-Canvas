package dev.recipecanvas.recipe.runtime;

import java.util.*;
import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.recipecanvas.recipe.data.vanilla.CraftingRemainderRule;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GridRecipe extends ShapedRecipe {
    private static final Codec<CraftingRemainderRule> RULE=RecordCodecBuilder.create(builder->builder.group(
        Codec.STRING.xmap(CraftingRemainderRule.Mode::valueOf,CraftingRemainderRule.Mode::name).fieldOf("mode").forGetter(CraftingRemainderRule::getMode),
        ItemStack.OPTIONAL_CODEC.optionalFieldOf("item",ItemStack.EMPTY).forGetter(CraftingRemainderRule::getItem)
    ).apply(builder,(mode,item)->new CraftingRemainderRule().setMode(mode).setItem(item)));
    private static final MapCodec<GridRecipe> FORMAT=RecordCodecBuilder.mapCodec(builder->builder.group(
        Codec.STRING.optionalFieldOf("group","").forGetter(GridRecipe::getGroup),
        CraftingBookCategory.CODEC.optionalFieldOf("category",CraftingBookCategory.MISC).forGetter(GridRecipe::category),
        ShapedRecipePattern.MAP_CODEC.forGetter(grid->grid.pattern),
        ItemStack.CODEC.fieldOf("result").forGetter(grid->grid.product),
        Codec.BOOL.optionalFieldOf("show_notification",true).forGetter(GridRecipe::showNotification),
        RULE.listOf().fieldOf("returns").forGetter(GridRecipe::rules)
    ).apply(builder,GridRecipe::new));
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS=DeferredRegister.create(Registries.RECIPE_SERIALIZER,"recipe_canvas");
    private static final java.util.function.Supplier<RecipeSerializer<GridRecipe>> SERIALIZER=SERIALIZERS.register("grid",()->new RecipeSerializer<GridRecipe>() {
        public MapCodec<GridRecipe> codec() { return FORMAT; }
        public StreamCodec<RegistryFriendlyByteBuf,GridRecipe> streamCodec() { return ByteBufCodecs.fromCodecWithRegistries(FORMAT.codec()); }
    });
    private final List<CraftingRemainderRule> rules;
    private final ItemStack product;
    public GridRecipe(String group,CraftingBookCategory category,ShapedRecipePattern shape,ItemStack result,boolean notice,List<CraftingRemainderRule> rules) {
        super(group,category,shape,result,notice);
        this.rules=List.copyOf(rules);
        product=result;
    }
    public List<CraftingRemainderRule> rules() { return rules; }
    @Override public RecipeSerializer<?> getSerializer() { return SERIALIZER.get(); }
    @Override public NonNullList<ItemStack> getRemainingItems(CraftingInput inputs) {
        var result=NonNullList.withSize(inputs.size(),ItemStack.EMPTY);
        boolean reverse=false;
        for(int y=0;y<getHeight();y++) for(int x=0;x<getWidth();x++)
            if(!getIngredients().get(y*getWidth()+x).test(inputs.getItem(y*inputs.width()+x))) reverse=true;
        for(int i=0;i<inputs.size();i++) {
            int x=i%inputs.width(), y=i/inputs.width();
            int index=y*3+(reverse?getWidth()-1-x:x);
            var item=inputs.getItem(i);
            if(!item.isEmpty()) result.set(i,index>=0 && index<rules.size()?rules.get(index).apply(item):item.getCraftingRemainingItem());
        }
        return result;
    }
}
