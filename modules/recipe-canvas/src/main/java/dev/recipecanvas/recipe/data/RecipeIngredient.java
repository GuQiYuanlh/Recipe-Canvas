package dev.recipecanvas.recipe.data;

import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import dev.recipecanvas.recipe.runtime.ItemComponentMatch;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;

/** A display choice and its actual matching condition are distinct. */
public final class RecipeIngredient implements IPersistedSerializable {
    private IngredientValueKind kind=IngredientValueKind.ITEM;
    private ResourceLocation key;
    private ItemStack selected=ItemStack.EMPTY;
    private Ingredient condition;
    private int units=1;
    private String ability="";

    public static RecipeIngredient empty() { return new RecipeIngredient(); }
    public static RecipeIngredient of() { return empty(); }
    public static RecipeIngredient item(ItemStack item) { return empty().setItem(item); }
    public static RecipeIngredient item(Item item) { return item(item.getDefaultInstance()); }
    public static RecipeIngredient tag(ResourceLocation id) { return empty().setTag(id); }
    public static RecipeIngredient tag(String id) { return tag(ResourceLocation.parse(id)); }
    public static RecipeIngredient fromPredicate(Ingredient value) {
        var slot=empty();
        if (value!=null && !value.isEmpty()) {
            slot.condition=value; slot.kind=IngredientValueKind.PREDICATE;
        }
        return slot;
    }
    public static RecipeIngredient itemAbility(String name) {
        var slot=empty(); slot.kind=IngredientValueKind.ITEM_ABILITY; slot.ability=name; return slot;
    }
    public RecipeIngredient setItem(ItemStack stack) {
        kind=IngredientValueKind.ITEM; condition=null; selected=stack.copyWithCount(1);
        units=Math.max(stack.getCount(),1); return this;
    }
    public RecipeIngredient setTag(ResourceLocation tag) {
        kind=IngredientValueKind.TAG; key=tag; condition=null; return this;
    }
    public RecipeIngredient setKind(IngredientValueKind choice) {
        if (kind!=choice) { kind=choice; condition=null; }
        return this;
    }
    public RecipeIngredient setCount(int count) { units=Math.max(1,count); return this; }
    public int getCount() { return units; }
    public ResourceLocation getTag() { return key; }
    public IngredientValueKind getKind() { return kind; }
    public String getItemAbility() { return ability; }
    public ItemStack getItem() { return selected; }
    public Ingredient getNativePredicate() { return condition; }
    public DataComponentIngredient getComponentPredicate() {
        return condition!=null && condition.isCustom() && condition.getCustomIngredient() instanceof DataComponentIngredient data ? data : null;
    }
    public Ingredient compile() {
        if (condition!=null) return condition;
        if (isEmpty()) return Ingredient.EMPTY;
        return switch (kind) {
            case TAG -> Ingredient.of(TagKey.create(Registries.ITEM,key));
            case ITEM -> ItemComponentMatch.fromStack(selected).ingredient();
            case ITEM_ABILITY -> new dev.recipecanvas.recipe.runtime.ToolCondition(ability).toVanilla();
            case PREDICATE -> Ingredient.EMPTY;
        };
    }
    public boolean isEmpty() {
        return switch(kind) {
            case ITEM -> selected.isEmpty();
            case ITEM_ABILITY -> ability.isBlank();
            case TAG -> key==null;
            case PREDICATE -> condition==null || condition.isEmpty();
        };
    }
    public ItemStack[] getDisplayStacks() {
        if (isEmpty()) return new ItemStack[0];
        if (kind==IngredientValueKind.ITEM) return new ItemStack[]{selected.copyWithCount(units)};
        return java.util.Arrays.stream(compile().getItems()).map(s->s.copyWithCount(units)).toArray(ItemStack[]::new);
    }
    public ItemStack toStack() {
        if(kind==IngredientValueKind.ITEM) return selected.copyWithCount(units);
        var options=getDisplayStacks();
        return options.length==0 ? ItemStack.EMPTY : options[0];
    }
    public RecipeIngredient copy() {
        var result=empty();
        result.kind=kind; result.selected=selected.copy(); result.key=key;
        result.ability=ability; result.condition=condition; result.units=units;
        return result;
    }
    @Override public CompoundTag serializeNBT(HolderLookup.Provider lookup) {
        var nbt=new CompoundTag();
        nbt.putInt("quantity",units);
        nbt.putString("form",kind.name());
        if (!isEmpty()) switch(kind) {
            case ITEM -> nbt.put("stack",selected.save(lookup));
            case TAG -> nbt.putString("tag",key.toString());
            case ITEM_ABILITY -> nbt.putString("ability",ability);
            case PREDICATE -> nbt.put("condition",Ingredient.CODEC_NONEMPTY.encodeStart(lookup.createSerializationContext(NbtOps.INSTANCE),condition).getOrThrow());
        }
        return nbt;
    }
    @Override public void deserializeNBT(HolderLookup.Provider lookup,CompoundTag nbt) {
        setCount(nbt.getInt("quantity"));
        kind=IngredientValueKind.valueOf(nbt.getString("form"));
        key=nbt.contains("tag") ? ResourceLocation.parse(nbt.getString("tag")) : null;
        ability=nbt.getString("ability");
        condition=nbt.contains("condition") ? Ingredient.CODEC_NONEMPTY.parse(lookup.createSerializationContext(NbtOps.INSTANCE),nbt.get("condition")).getOrThrow() : null;
        selected=ItemStack.parseOptional(lookup,nbt.getCompound("stack"));
    }
}
