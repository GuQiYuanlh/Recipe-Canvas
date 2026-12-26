package dev.recipecanvas.recipe.runtime.importer;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.files.RecipeDocuments;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.data.vanilla.*;
import dev.recipecanvas.recipe.gui.canvas.ShapedGridHelper;
import dev.recipecanvas.recipe.runtime.GridRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import java.util.*;

public final class RecipeImporter {
    private RecipeImporter() {}
    private static final List<RecipeImportHandler> converters=new ArrayList<>();
    public static void add(RecipeImportHandler reader,boolean first) {
        if(reader==null) return;
        if(first) converters.addFirst(reader);
        else converters.add(reader);
    }
    public static RecipeEntry baseEntry(ResourceLocation key,ResourceLocation type) {
        return new RecipeEntry().setRecipeId(key).setType(type).setOperation(RecipeOperation.REPLACE);
    }
    public static RecipeImportResult success(RecipeEntry entry) {
        return RecipeImportResult.success(entry,Component.literal("已导入 "+entry.getRecipeId()));
    }
    public static String recipeTypeName(RecipeHolder<?> source) {
        return String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(source.value().getSerializer()));
    }
    public static String derivedSource(RecipeHolder<?> source) {
        return switch(recipeTypeName(source)) {
            case "jearchaeology:brush","jearchaeology:sniffing","jearchaeology:sniff" -> "此条目展示战利品表的内容";
            case "almostunified:client_recipe_tracker" -> "此条目汇总了已有配方，请选择要编辑的来源";
            case "ae2ltpp:raven_core" -> "此条目由核心配置生成，请编辑对应的核心定义";
            default -> null;
        };
    }
    public static JsonObject encodeHolder(RecipeHolder<?> source,HolderLookup.Provider registry) {
        return RecipeDocuments.encodeNativeRecipe(RegistryOps.create(JsonOps.INSTANCE,registry),source.value());
    }
    public static RecipeImportResult importKnownHolder(RecipeHolder<?> row,HolderLookup.Provider registry) {
        try {
            for(var converter:converters) {
                if(!converter.canImport(row)) continue;
                var result=converter.tryImport(row,registry);
                if(result!=null) return result;
            }
            if(VANILLA_HANDLER.canImport(row)) return VANILLA_HANDLER.tryImport(row,registry);
            var type=ResourceLocation.parse(recipeTypeName(row));
            var raw=encodeHolder(row,registry);
            var editor=StationRecipes.find(type,raw);
            if(editor!=null) {
                var body=editor.dataSupplier().get();
                if(body instanceof NativeRecipeData model) model.sourceRegistry(registry).document(raw);
                else if(body instanceof dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData node) node.setRecipeJson(raw.toString());
                else throw new IllegalArgumentException("缺少此类型的导入器 "+type);
                return success(baseEntry(row.id(),editor.id()).setData(body));
            }
            return RecipeImportResult.failure(Component.literal("没有可用的适配器 "+type));
        } catch(RecipeImportException error) { return RecipeImportResult.failure(error.component()); }
        catch(RuntimeException bad) { return RecipeImportResult.failure(Component.literal(row.id()+" · "+bad.getMessage())); }
    }
    public static RecipeImportResult importHolder(RecipeHolder<?> row,HolderLookup.Provider registry) {
        var summary=derivedSource(row);
        if(summary!=null) return RecipeImportResult.failure(Component.literal(summary));
        var known=importKnownHolder(row,registry);
        if(known.successful()) return known;
        try {
            var view=RecipeDocuments.importJson(row.id(),encodeHolder(row,registry),registry);
            return success(view.setOperation(RecipeOperation.REPLACE));
        } catch(RuntimeException rejected) { return known; }
    }
    public static RecipeImportResult copyRecipe(Object choice,HolderLookup.Provider registry) {
        if(choice instanceof RecipeEntry row) return success(row.copy().setOperation(RecipeOperation.ADD));
        if(choice instanceof RecipeHolder<?> row) return importHolder(row,registry);
        if(choice instanceof Recipe<?> value) return importHolder(new RecipeHolder<>(dev.recipecanvas.recipe.RecipeRuntime.id("copy"),value),registry);
        return RecipeImportResult.failure(Component.literal("无法取得原始配方"));
    }
    public static ItemStack copyResult(Recipe<?> value,HolderLookup.Provider registry) { return value.getResultItem(registry).copy(); }
    public static RecipeIngredient importIngredient(Ingredient part) throws RecipeImportException {
        if(part==null || part.isEmpty()) return RecipeIngredient.empty();
        if(!part.isCustom() && part.getValues().length==1) {
            if(part.getValues()[0] instanceof Ingredient.TagValue tag) return RecipeIngredient.tag(tag.tag().location());
            if(part.getValues()[0] instanceof Ingredient.ItemValue item && item.item().getComponentsPatch().isEmpty()) return RecipeIngredient.item(item.item());
        }
        return RecipeIngredient.fromPredicate(part);
    }
    public static List<RecipeIngredient> importIngredientList(List<Ingredient> parts,int capacity) throws RecipeImportException {
        if(parts.size()>capacity) throw new RecipeImportException(Component.literal("材料数量超过画布容量"));
        var slots=new ArrayList<RecipeIngredient>();
        for(var part:parts) slots.add(importIngredient(part));
        return slots;
    }
    public static String ingredientKey(RecipeIngredient part) {
        return part.isEmpty()?"":part.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry()).toString();
    }
    public static final RecipeImportHandler VANILLA_HANDLER=new RecipeImportHandler() {
        public boolean canImport(RecipeHolder<?> row) {
            return row!=null && Set.of("minecraft:crafting_shaped","minecraft:crafting_shapeless","minecraft:smithing_trim",
                "minecraft:smithing_transform","recipe_canvas:grid").contains(recipeTypeName(row));
        }
        public RecipeImportResult tryImport(RecipeHolder<?> row,HolderLookup.Provider registry) throws RecipeImportException {
            var recipe=row.value();
            var output=copyResult(recipe,registry);
            if(recipe instanceof ShapedRecipe shaped) {
                var model=new ShapedCraftingRecipeData().setGroup(shaped.getGroup()).setCategory(shaped.category()).setResult(output)
                        .setShowNotification(shaped.showNotification());
                var ops=RegistryOps.create(JsonOps.INSTANCE,registry);
                var original=ShapedRecipePattern.MAP_CODEC.codec().encodeStart(ops,shaped.pattern).result();
                if(original.isPresent()) {
                    var data=original.get().getAsJsonObject();
                    var keys=new ArrayList<ShapedKeyEntry>();
                    for(var pair:data.getAsJsonObject("key").entrySet()) {
                        var ingredient=Ingredient.CODEC_NONEMPTY.parse(ops,pair.getValue()).getOrThrow();
                        keys.add(ShapedKeyEntry.of(pair.getKey().charAt(0),importIngredient(ingredient)));
                    }
                    var pattern=new ArrayList<String>();
                    for(var line:data.getAsJsonArray("pattern")) pattern.add(line.getAsString());
                    model.setPattern(pattern).setKey(keys);
                } else {
                    var slots=importIngredientList(shaped.getIngredients(),9);
                    var grid=ShapedGridHelper.encode(shaped.getWidth(),shaped.getHeight(),(x,y)->slots.get(y*shaped.getWidth()+x));
                    model.setPattern(grid.pattern()).setKey(grid.key());
                }
                if(shaped instanceof GridRecipe special) model.setRemainders(new ArrayList<>(special.rules()));
                return success(baseEntry(row.id(),RecipeEditorTypes.CRAFTING_SHAPED).setData(model));
            }
            if(recipe instanceof ShapelessRecipe loose) {
                var model=new ShapelessCraftingRecipeData().setResult(output).setGroup(loose.getGroup()).setCategory(loose.category())
                        .setIngredients(importIngredientList(loose.getIngredients(),9));
                return success(baseEntry(row.id(),RecipeEditorTypes.CRAFTING_SHAPELESS).setData(model));
            }
            var json=encodeHolder(row,registry);
            var ops=RegistryOps.create(JsonOps.INSTANCE,registry);
            var inputs=new ArrayList<RecipeIngredient>();
            for(var key:List.of("template","base","addition")) inputs.add(importIngredient(Ingredient.CODEC_NONEMPTY.parse(ops,json.get(key)).getOrThrow()));
            RecipeBody data=recipe instanceof SmithingTrimRecipe?
                new SmithingTrimRecipeData().setTemplate(inputs.get(0)).setBase(inputs.get(1)).setAddition(inputs.get(2)):
                new SmithingTransformRecipeData().setTemplate(inputs.get(0)).setBase(inputs.get(1)).setAddition(inputs.get(2)).setResult(output);
            return success(baseEntry(row.id(),ResourceLocation.parse(recipeTypeName(row))).setData(data));
        }
    };
}
