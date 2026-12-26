package dev.recipecanvas.recipe.data;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.locale.Language;
import net.minecraft.core.registries.BuiltInRegistries;
import dev.recipecanvas.recipe.data.vanilla.VanillaRecipeEditorTypes;

public final class RecipeEditorTypes {
    private RecipeEditorTypes() {}
    private static final Map<ResourceLocation,RecipeEditorCategory> STATIONS = new LinkedHashMap<>();
    private static final Map<ResourceLocation,RecipeEditorType> TYPES = new LinkedHashMap<>();
    private static final Map<ResourceLocation,ResourceLocation> SERIALIZERS = new HashMap<>();
    public static final ResourceLocation CRAFTING_TABLE = ResourceLocation.withDefaultNamespace("crafting_table");
    public static final ResourceLocation SMITHING_TABLE = ResourceLocation.withDefaultNamespace("smithing_table");
    public static final ResourceLocation CRAFTING_SHAPED = ResourceLocation.withDefaultNamespace("crafting_shaped");
    public static final ResourceLocation CRAFTING_SHAPELESS = ResourceLocation.withDefaultNamespace("crafting_shapeless");
    public static final ResourceLocation SMELTING = ResourceLocation.withDefaultNamespace("smelting");

    public static void initialize() { VanillaRecipeEditorTypes.install(); }
    public static void complete() { StationRecipes.install(); }
    public static void station(RecipeEditorCategory station) { STATIONS.putIfAbsent(station.id(),station); }
    public static void bind(RecipeEditorType type) {
        var existing=TYPES.putIfAbsent(type.id(),type);
        if (existing!=null && existing.dataClass()!=type.dataClass()) throw new IllegalArgumentException("重复编辑类型 "+type.id());
    }
    static void serializer(ResourceLocation ui,ResourceLocation codec) { SERIALIZERS.put(ui,codec); }
    public static ResourceLocation serializerId(ResourceLocation key) {
        if (SERIALIZERS.containsKey(key)) return SERIALIZERS.get(key);
        if (key.getPath().startsWith("workbench_source/")) return key.withPath(key.getPath().substring("workbench_source/".length()));
        return key;
    }
    public static ResourceLocation displayType(ResourceLocation key) {
        return key.getPath().startsWith("workbench_source/") ? serializerId(key) : key;
    }
    public static boolean hasNativeSerializer(ResourceLocation key) {
        return BuiltInRegistries.RECIPE_SERIALIZER.containsKey(serializerId(key));
    }
    public static Collection<RecipeEditorType> all() { return Collections.unmodifiableCollection(TYPES.values()); }
    public static Collection<RecipeEditorCategory> allCategories() { return Collections.unmodifiableCollection(STATIONS.values()); }
    public static Optional<RecipeEditorCategory> getCategory(ResourceLocation key) { return Optional.ofNullable(STATIONS.get(key)); }
    public static Optional<RecipeEditorType> get(ResourceLocation key) { return Optional.ofNullable(TYPES.get(key)); }
    public static RecipeEditorType require(ResourceLocation key) {
        return get(key).orElseThrow(() -> new IllegalArgumentException("未注册的编辑类型 "+key));
    }
    public static RecipeEditorCategory requireCategory(ResourceLocation key) {
        return getCategory(key).orElseThrow(() -> new IllegalArgumentException("未知工作站 "+key));
    }
    public static List<RecipeEditorCategory> availableCategories() {
        return STATIONS.values().stream().filter(station -> TYPES.values().stream().anyMatch(t ->
                t.category().equals(station.id()) && RecipeTemplates.available(t))).toList();
    }
    public static List<RecipeEditorType> availableInCategory(ResourceLocation group) {
        return TYPES.values().stream().filter(t -> t.category().equals(group) && RecipeTemplates.available(t)).toList();
    }
    public static ResourceLocation defaultTypeForCategory(ResourceLocation group) {
        var list=availableInCategory(group);
        var first=requireCategory(group).defaultType();
        return list.isEmpty() || list.stream().anyMatch(t->t.id().equals(first)) ? first : list.getFirst().id();
    }
    public static boolean isInCategory(ResourceLocation type, ResourceLocation category) {
        return category==null || get(type).map(t->category.equals(t.category())).orElse(false);
    }
    static Component title(String hint,ResourceLocation key) {
        if (hint!=null && !hint.isBlank()) {
            if (Language.getInstance().has(hint)) return Component.translatable(hint);
            if (!hint.contains(".") && !hint.contains(":")) return Component.literal(hint);
        }
        String path=displayType(key).getPath();
        for(String id:List.of("block."+key.getNamespace()+"."+path,"item."+key.getNamespace()+"."+path))
            if(Language.getInstance().has(id)) return Component.translatable(id);
        return Component.literal(path.replace('_',' ').replace('/',' '));
    }
    public static Component displayName(ResourceLocation key) {
        return get(key).map(RecipeEditorType::displayName).orElseGet(()->title("",key));
    }
}
