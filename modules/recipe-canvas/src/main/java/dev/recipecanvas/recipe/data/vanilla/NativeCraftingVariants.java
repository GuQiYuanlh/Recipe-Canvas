package dev.recipecanvas.recipe.data.vanilla;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.data.RecipeBody;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.vanilla.ShapedCraftingCanvas;
import dev.recipecanvas.recipe.gui.canvas.vanilla.ShapelessCraftingCanvas;
import dev.recipecanvas.recipe.gui.canvas.vanilla.SmithingTransformCanvas;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportException;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@LDLRegister(registry = RecipeAdapter.ID, name = "native_crafting_variants")
public final class NativeCraftingVariants implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation COPY_COMPONENTS = ResourceLocation.parse("mcjtylib:copy_components");

    private enum Layout {
        SHAPED(VanillaRecipeEditorTypes.CRAFTING_SHAPED),
        SHAPELESS(VanillaRecipeEditorTypes.CRAFTING_SHAPELESS),
        SMITHING(VanillaRecipeEditorTypes.SMITHING_TRANSFORM);

        private final ResourceLocation base;

        Layout(ResourceLocation base) { this.base = base; }
    }

    private record Variant(ResourceLocation type, Layout layout, String title) {
        Variant(String id, Layout layout, String title) { this(ResourceLocation.parse(id), layout, title); }
    }

    private static final List<Variant> VARIANTS = List.of(
            new Variant("pigmeecraft:pigmee_building", Layout.SHAPED, "皮格米建筑组装"),
            new Variant("pigmeecraft:rainbow_pigmee_dye", Layout.SHAPED, "彩虹皮格米染色"),
            new Variant("sophisticatedbackpacks:sleeping_upgrade", Layout.SHAPED, "背包睡袋升级"),
            new Variant("botania:helm_revealing", Layout.SHAPELESS, "头盔显现升级"),
            new Variant("botania:armor_upgrade", Layout.SHAPED, "魔力护甲升级"),
            new Variant("botania:mana_upgrade", Layout.SHAPED, "魔力物品升级"),
            new Variant("botania:twig_wand", Layout.SHAPED, "森林法杖组装"),
            new Variant("botania:water_bottle_matching_shaped", Layout.SHAPED, "水瓶有序合成"),
            new Variant("botania:mana_upgrade_shapeless", Layout.SHAPELESS, "魔力物品无序升级"),
            new Variant("mekanism:mek_data", Layout.SHAPED, "通用机械组件继承"),
            new Variant("mcjtylib:copy_components", Layout.SHAPED, "继承输入组件"),
            new Variant("sophisticatedbackpacks:basic_backpack", Layout.SHAPED, "基础背包"),
            new Variant("sophisticatedbackpacks:backpack_upgrade", Layout.SHAPED, "背包升阶"),
            new Variant("sophisticatedbackpacks:smithing_backpack_upgrade", Layout.SMITHING, "锻造升级背包"),
            new Variant("sophisticatedcore:upgrade_next_tier", Layout.SHAPED, "储物升级组件升阶"),
            new Variant("sophisticatedstorage:generic_wood_storage", Layout.SHAPED, "木质储物合成"),
            new Variant("sophisticatedstorage:storage_tier_upgrade", Layout.SHAPED, "储物箱升阶"),
            new Variant("sophisticatedstorage:storage_tier_upgrade_shapeless", Layout.SHAPELESS, "储物箱无序升阶"),
            new Variant("sophisticatedstorage:double_chest_tier_upgrade", Layout.SHAPED, "双箱升阶"),
            new Variant("sophisticatedstorage:double_chest_tier_upgrade_shapeless", Layout.SHAPELESS, "双箱无序升阶"),
            new Variant("sophisticatedstorage:shulker_box_from_chest", Layout.SHAPED, "储物箱转潜影盒"),
            new Variant("sophisticatedstorage:shulker_box_from_vanilla_shapeless", Layout.SHAPELESS, "原版潜影盒转换"),
            new Variant("enderio_evolution:machine_upgrade", Layout.SHAPED, "末影接口机器升级"),
            new Variant("productivebeesgenesis:apiary_shaped", Layout.SHAPED, "创世蜂箱合成"),
            new Variant("fluxnetworks:flux_storage_recipe", Layout.SHAPED, "通量储能升级"),
            new Variant("fluxnetworks:config_wipe_recipe", Layout.SHAPELESS, "通量设备清除配置"),
            new Variant("anvilcraft:neutronium_charging", Layout.SHAPED, "中子素充能"),
            new Variant("ars_nouveau:book_upgrade", Layout.SHAPELESS, "法术书升阶"),
            new Variant("ars_nouveau:dye", Layout.SHAPELESS, "魔法护甲染色"),
            new Variant("ars_nouveau:potion_flask", Layout.SHAPELESS, "魔法药瓶装填"),
            new Variant("extrabotany:copy_brew_from_flask", Layout.SHAPELESS, "从烧瓶转移酿造效果"),
            new Variant("extrabotany:copy_brew_from_mana_cocktail", Layout.SHAPELESS, "从魔力鸡尾酒转移酿造效果"),
            new Variant("mysticalagriculture:farmland_till", Layout.SHAPELESS, "耕作升级农田"),
            new Variant("mob_grinding_utils:chicken_feed", Layout.SHAPELESS, "变异鸡饲料")
    );
    private static final Map<ResourceLocation, Variant> BY_TYPE = VARIANTS.stream().collect(Collectors.toUnmodifiableMap(Variant::type, Function.identity()));

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        for (var variant : VARIANTS) {
            if (!ModList.get().isLoaded(variant.type().getNamespace())) continue;
            var type = variant.type();
            var title = variant.title();
            registerEditorType(switch (variant.layout()) {
                case SHAPED -> RecipeEditorType.of(type, VanillaRecipeEditorTypes.CRAFTING_TABLE, title, ShapedData.class, ShapedCanvas.class);
                case SHAPELESS -> RecipeEditorType.of(type, VanillaRecipeEditorTypes.CRAFTING_TABLE, title, ShapelessData.class, ShapelessCanvas.class);
                case SMITHING -> RecipeEditorType.of(type, VanillaRecipeEditorTypes.SMITHING_TABLE, title, SmithingData.class, UpgradeCanvas.class);
            });
        }
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && BY_TYPE.containsKey(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) throws RecipeImportException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, provider);
        var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        var variant = BY_TYPE.get(type);
        var json = dev.recipecanvas.files.RecipeComponentJson.encode(Recipe.CODEC, ops, holder.value()).getAsJsonObject();
        if (COPY_COMPONENTS.equals(type)) json = json.getAsJsonObject("recipe");
        json.addProperty("type", variant.layout().base.toString());
        var vanilla = Recipe.CODEC.parse(ops, json).getOrThrow();
        var common = RecipeImporter.VANILLA_HANDLER.tryImport(new RecipeHolder<>(holder.id(), vanilla), provider).entry();
        RecipeBody data = switch (variant.layout()) {
            case SHAPED -> copyShaped(common.getData());
            case SHAPELESS -> copyShapeless(common.getData());
            case SMITHING -> copySmithing(common.getData());
        };
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), type).setData(data));
    }

    private static ShapedData copyShaped(ShapedCraftingRecipeData source) {
        var data = new ShapedData();
        data.setCategory(source.getCategory()).setGroup(source.getGroup()).setPattern(source.getPattern()).setKey(source.getKey())
                .setShowNotification(source.getShowNotification()).setResult(source.getResult());
        return data;
    }

    private static ShapelessData copyShapeless(ShapelessCraftingRecipeData source) {
        var data = new ShapelessData();
        data.setCategory(source.getCategory()).setGroup(source.getGroup()).setIngredients(source.getIngredients())
                .setShowNotification(source.getShowNotification()).setResult(source.getResult());
        return data;
    }

    private static SmithingData copySmithing(SmithingTransformRecipeData source) {
        var data = new SmithingData();
        data.setTemplate(source.getTemplate()).setBase(source.getBase()).setAddition(source.getAddition()).setResult(source.getResult());
        return data;
    }

    private static Recipe<?> nativeRecipe(Recipe<?> layout, ResourceLocation type) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, Platform.getFrozenRegistry());
        var json = dev.recipecanvas.files.RecipeComponentJson.encode(Recipe.CODEC, ops, layout).getAsJsonObject();
        if (COPY_COMPONENTS.equals(type)) {
            var outer = new JsonObject();
            outer.add("recipe", json);
            json = outer;
        }
        json.addProperty("type", type.toString());
        return Recipe.CODEC.parse(ops, json).getOrThrow();
    }

    public static final class ShapedData extends ShapedCraftingRecipeData {
        @Override public Recipe<?> compile(ResourceLocation type) { return nativeRecipe(super.compile(type), type); }
    }

    public static final class ShapelessData extends ShapelessCraftingRecipeData {
        @Override public Recipe<?> compile(ResourceLocation type) { return nativeRecipe(super.compile(type), type); }
    }

    public static final class SmithingData extends SmithingTransformRecipeData {
        @Override public Recipe<?> compile(ResourceLocation type) { return nativeRecipe(super.compile(type), type); }
    }

    public static final class ShapedCanvas extends ShapedCraftingCanvas {
        public ShapedCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
        @Override public void buildRemainderProperties(UIElement content) {}
    }

    public static final class ShapelessCanvas extends ShapelessCraftingCanvas {
        public ShapelessCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
    }

    public static final class UpgradeCanvas extends SmithingTransformCanvas {
        public UpgradeCanvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }
    }
}
