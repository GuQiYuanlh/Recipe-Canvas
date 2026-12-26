package dev.recipecanvas.recipe.data;

import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.recipe.RecipeRuntime;
import com.lowdragmc.lowdraglib2.Platform;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import java.util.Objects;
import java.util.function.Predicate;

public final class RecipeEntry {
    private ResourceLocation key = RecipeRuntime.id("new_recipe");
    private ResourceLocation kind = RecipeEditorTypes.CRAFTING_SHAPED;
    private RecipeOperation action = RecipeOperation.ADD;
    private RecipeRemovalMode filter = RecipeRemovalMode.ID;
    private String target = "";
    private boolean automatic;
    private RecipeBody body;

    public RecipeOperation getOperation() { return action; }
    public RecipeEntry setOperation(RecipeOperation value) { action = Objects.requireNonNull(value); return this; }
    public RecipeEntry setRecipeId(ResourceLocation name) { key = Objects.requireNonNull(name); return this; }
    public RecipeEntry setImplicitId(boolean value) { automatic = value; return this; }
    public boolean isImplicitId() { return automatic; }
    public ResourceLocation getRecipeId() { return key; }
    public ResourceLocation getType() { return kind; }
    public boolean isType(ResourceLocation query) { return kind.equals(query); }
    public RecipeEntry setType(ResourceLocation value) {
        if (!kind.equals(value)) { kind = Objects.requireNonNull(value); body = null; }
        return this;
    }
    public RecipeEntry setData(RecipeBody value) { body = Objects.requireNonNull(value); return this; }
    @SuppressWarnings("unchecked") public <T extends RecipeBody> T getData() {
        if (body == null) body = RecipeEditorTypes.require(kind).dataSupplier().get();
        return (T)body;
    }
    public boolean isRaw() { return body instanceof RawRecipeData; }
    public boolean supportsResearch() {
        return action != RecipeOperation.REMOVE && !isRaw() && dev.recipecanvas.RecipeCanvasMod.isResearchLoaded()
                && getData().supportsResearch(kind);
    }
    public void applyDefaultData() { body = RecipeTemplates.create(RecipeEditorTypes.require(kind)); }
    public Recipe<?> compile() { return action == RecipeOperation.REMOVE ? null : getData().compile(kind); }
    public RecipeModel model() {
        if (isRaw() || action == RecipeOperation.REMOVE) return RecipeModel.EMPTY;
        return RecipeEditorTypes.require(kind).describe(this);
    }

    public RecipeRemovalMode getRemovalMode() { return filter; }
    public boolean hasIngredientFilter() { return action == RecipeOperation.REMOVE && filter != RecipeRemovalMode.ID; }
    public boolean hasRemovalFilter() { return action != RecipeOperation.REMOVE && !target.isEmpty() && (action == RecipeOperation.ADD || filter != RecipeRemovalMode.ID); }
    public String removalTarget() { return target.isEmpty() ? key.toString() : target; }
    public String displayId() { return hasIngredientFilter() ? filter.label() + " · " + target : key.toString(); }
    public RecipeEntry setRecipeRemoval(RecipeRemovalMode mode, String value) {
        filter = mode;
        target = value == null || value.isBlank() ? "" : mode.normalize(value);
        return this;
    }
    public RecipeEntry setRemoval(RecipeRemovalMode mode, String value) {
        setOperation(RecipeOperation.REMOVE);
        setRecipeRemoval(mode,mode.normalize(value));
        if (mode == RecipeRemovalMode.ID) setRecipeId(ResourceLocation.parse(target));
        return this;
    }
    public static ResourceLocation nextCopyId(ResourceLocation base, Predicate<ResourceLocation> taken) {
        var next = base.withSuffix("_copy");
        for (int n=2; taken.test(next); n++) next=base.withSuffix("_copy_"+n);
        return next;
    }

    public CompoundTag serializeNBT(HolderLookup.Provider provider) {
        var state = new CompoundTag();
        state.putString("name",key.toString());
        state.putString("serializer",kind.toString());
        state.putString("action",action.name());
        state.putString("filter",filter.name());
        state.putString("match",target);
        state.putBoolean("automatic",automatic);
        state.putBoolean("verbatim",isRaw());
        if (action != RecipeOperation.REMOVE) state.put("content",getData().serializeNBT(provider));
        return state;
    }
    static RecipeEntry restore(HolderLookup.Provider provider, CompoundTag state) {
        var row = new RecipeEntry().setRecipeId(ResourceLocation.parse(state.getString("name")))
                .setType(ResourceLocation.parse(state.getString("serializer")))
                .setOperation(RecipeOperation.valueOf(state.getString("action")))
                .setImplicitId(state.getBoolean("automatic"))
                .setRecipeRemoval(RecipeRemovalMode.valueOf(state.getString("filter")),state.getString("match"));
        if (state.getBoolean("verbatim")) row.body = new RawRecipeData();
        if (state.contains("content")) row.getData().deserializeNBT(provider,state.getCompound("content").copy());
        return row;
    }
    public RecipeEntry copy() {
        var lookups = Platform.getFrozenRegistry();
        return restore(lookups,serializeNBT(lookups));
    }
}
