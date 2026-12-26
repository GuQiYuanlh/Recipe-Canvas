package dev.recipecanvas.client;

import cn.howxu.mmcr.api.recipe.MachineOutput;
import cn.howxu.mmcr.api.recipe.ItemInput;
import cn.howxu.mmcr.api.recipe.OutputRegistry;
import cn.howxu.mmcr.api.recipe.component.ComponentPredicate;
import cn.howxu.mmcr.api.recipe.component.DataComponentPredicateSet;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType;
import cn.howxu.mmcr.api.recipe.requirement.*;
import cn.howxu.mmcr.compat.ae2lt.LightningBridge;
import cn.howxu.mmcr.compat.ars_nouveau.ArsNouveauBridge;
import cn.howxu.mmcr.compat.botania.BotaniaBridge;
import cn.howxu.mmcr.compat.create.CreateBridge;
import cn.howxu.mmcr.compat.mekanism.MekanismBridge;
import com.google.gson.*;
import dev.recipecanvas.recipe.compat.ars_nouveau.MobJarIngredient;
import dev.recipecanvas.recipe.runtime.ComponentStackIngredient;
import dev.recipecanvas.recipe.runtime.ItemComponentMatch;
import dev.recipecanvas.files.RecipeComponentJson;
import dev.recipecanvas.mmcr.design.MmcrDurabilityInput;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.Registry;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;
import java.util.LinkedHashMap;
import java.util.List;

/** Templates for MMCR's canonical requirements. Existing native output entries remain visible. */
public final class WorkbenchRecipeIO {
    private WorkbenchRecipeIO() {}

    public static boolean available(String kind) {
        // Codecs also register declarations for integrations that cannot run in this instance.
        return switch (kind.substring(kind.indexOf(':') + 1)) {
            case "stress" -> CreateBridge.get().available();
            case "mana" -> BotaniaBridge.get().available();
            case "source" -> ArsNouveauBridge.get().available();
            case "high_voltage", "extreme_high_voltage" -> LightningBridge.get().available();
            case "chemical", "temperature", "heat" -> MekanismBridge.get().available();
            case "recipe_threads" -> false;
            default -> true;
        };
    }

    public static LinkedHashMap<String, JsonObject> templates(boolean output) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
        var io = output ? IOType.OUTPUT : IOType.INPUT;
        var result = new LinkedHashMap<String, JsonObject>();
        var item = new JsonObject(); item.addProperty("type", "item"); result.put("item", item);
        var fluid = new JsonObject(); fluid.addProperty("type", "fluid"); result.put("fluid", fluid);
        addTemplate(result, ops, new EnergyRequirement(io, 20));
        if (available("stress")) addTemplate(result, ops, new cn.howxu.mmcr.compat.create.StressRequirement(io, 1, output ? 0 : 1, output ? 1 : 0, List.of()));
        if (available("mana")) {
            if (output) addTemplate(result, ops, new cn.howxu.mmcr.compat.botania.ManaOutput(1));
            else addTemplate(result, ops, cn.howxu.mmcr.compat.botania.ManaRequirement.input(1));
        }
        if (available("source")) {
            if (output) addTemplate(result, ops, new cn.howxu.mmcr.compat.ars_nouveau.SourceOutput(1, 1));
            else addTemplate(result, ops, cn.howxu.mmcr.compat.ars_nouveau.SourceRequirement.input(1));
        }
        if (available("high_voltage")) {
            for (var tier : cn.howxu.mmcr.api.compat.ae2lt.LightningTier.values()) {
                if (output) addTemplate(result, ops, new cn.howxu.mmcr.compat.ae2lt.LightningOutput(tier, 1, 1));
                else addTemplate(result, ops, cn.howxu.mmcr.compat.ae2lt.LightningRequirement.input(tier, 1));
            }
        }
        if (available("chemical")) {
            var hydrogen = ResourceLocation.parse("mekanism:hydrogen");
            if (output) {
                addTemplate(result, ops, new cn.howxu.mmcr.compat.mekanism.loaded.LoadedChemicalOutput(hydrogen, 1, 1));
                addTemplate(result, ops, new cn.howxu.mmcr.compat.mekanism.loaded.LoadedHeatOutput(1));
            } else {
                addTemplate(result, ops, new cn.howxu.mmcr.compat.mekanism.loaded.LoadedChemicalRequirement(io,
                        cn.howxu.mmcr.api.compat.mekanism.ChemicalIngredient.chemical(hydrogen, 1), 1, List.of(), 1));
                addTemplate(result, ops, cn.howxu.mmcr.compat.mekanism.loaded.LoadedHeatRequirement.minimumTemperature(1));
            }
        }
        return result;
    }

    private static void addTemplate(LinkedHashMap<String, JsonObject> templates, RegistryOps<JsonElement> ops, MachineRequirement requirement) {
        String kind = requirement.type().id().getPath();
        if (RequirementHandlerRegistry.typeFor(requirement.type().id()) != null)
            templates.put(kind, MachineRequirement.CODEC.encodeStart(ops, requirement).getOrThrow().getAsJsonObject());
    }

    private static void addTemplate(LinkedHashMap<String, JsonObject> templates, RegistryOps<JsonElement> ops, MachineOutput output) {
        if (OutputRegistry.typeFor(output.outputType().id()) != null)
            templates.put(output.outputType().id().getPath(), encodeOutput(ops, output));
    }

    public static JsonObject encodeOutput(RegistryOps<JsonElement> ops, MachineOutput output) {
        var requirement = OutputRegistry.tryToRequirement(output, List.of());
        if (requirement == null) throw new IllegalArgumentException("No canonical MMCR requirement for " + output.type());
        return RecipeComponentJson.encode(MachineRequirement.CODEC, ops, requirement).getAsJsonObject();
    }

    static Ingredient durabilityInput(ItemStack stack) {
        // The same tool remains eligible as the machine wears it down.
        var components = stack.getComponentsPatch().split().added().filter(type -> type != DataComponents.DAMAGE);
        return components.isEmpty() ? Ingredient.of(stack.getItem())
                : DataComponentIngredient.of(false, components, stack.getItem());
    }

    private static ItemInput machineItemInput(RegistryOps<JsonElement> ops, ItemStack stack) {
        var mobJar = ItemComponentMatch.mobJarIngredient(stack);
        if (mobJar != null) return new ItemInput(mobJar, 1, DataComponentPredicateSet.EMPTY, 1);
        var match = ItemComponentMatch.fromStack(stack);
        // MMCR's JEI preview starts from the default item and applies these predicates.
        var constraints = new LinkedHashMap<ResourceLocation, ComponentPredicate>();
        boolean needsIngredient = match.hasRemovedComponents();
        for (var type : match.requiredComponents().keySet()) {
            var exact = exactComponent(ops, match.sample(), type);
            if (exact == null) needsIngredient = true;
            else constraints.put(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type), exact);
        }
        var ingredient = needsIngredient ? match.exactIngredient() : Ingredient.of(stack.getItem());
        return new ItemInput(ingredient, 1, DataComponentPredicateSet.ofIds(constraints), 1);
    }

    private static <T> ComponentPredicate exactComponent(RegistryOps<JsonElement> ops, ItemStack stack, DataComponentType<T> component) {
        var codec = component.codec();
        if (codec == null) return null;
        var value = stack.get(component);
        var encoded = codec.encodeStart(ops, value).result().orElse(null);
        if (encoded != null && codec.parse(ops, encoded).result().filter(value::equals).isPresent()) {
            return ComponentPredicate.exact(encoded);
        }
        if (value instanceof CustomData data) {
            // SNBT preserves numeric and array tag types that a JSON object can lose.
            var snbt = new JsonPrimitive(data.copyTag().toString());
            if (codec.parse(ops, snbt).result().filter(value::equals).isPresent()) return ComponentPredicate.exact(snbt);
        }
        return null;
    }

    public static JsonObject encodeItemInput(RegistryOps<JsonElement> ops, ItemStack stack) {
        return RecipeComponentJson.encode(MachineRequirement.CODEC, ops,
            ItemRequirement.input(machineItemInput(ops, stack))).getAsJsonObject();
    }

    static ItemStack editableItem(JsonObject entry, boolean output) {
        var value = entry.get(output ? "stack" : "item");
        if (value == null) return ItemStack.EMPTY;
        if (output) return outputStack(value);
        var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
        var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, value).result();
        if (ingredient.isEmpty()) return ItemStack.EMPTY;
        var input = ingredient.get();
        if (input.getCustomIngredient() instanceof DataComponentIngredient component
                && (component.items().unwrapKey().isPresent() || component.items().size() != 1)) return ItemStack.EMPTY;
        if (input.isCustom()) {
            if (!(input.getCustomIngredient() instanceof DataComponentIngredient || input.getCustomIngredient() instanceof ComponentStackIngredient
                    || input.getCustomIngredient() instanceof MobJarIngredient)) return ItemStack.EMPTY;
        } else if (input.getValues().length != 1 || !(input.getValues()[0] instanceof Ingredient.ItemValue)) return ItemStack.EMPTY;
        var preview = input.getItems();
        if (preview.length != 1) return ItemStack.EMPTY;
        var stack = preview[0].copy();
        if (entry.has("components")) DataComponentPredicateSet.CODEC.parse(ops, entry.get("components"))
                .result().ifPresent(components -> components.applyTo(stack, ops));
        return stack;
    }

    public static ItemStack outputStack(JsonElement value) {
        var level = Minecraft.getInstance().level;
        if (level == null || value == null) return ItemStack.EMPTY;
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        return MachineOutput.RECIPE_ITEM_STACK_CODEC.parse(ops, value).result().orElse(ItemStack.EMPTY);
    }

    static void replaceItem(JsonObject entry, ItemStack stack, boolean output, boolean durability) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
        if (durability) {
            entry.add("item", RecipeComponentJson.encode(Ingredient.CODEC_NONEMPTY, ops, durabilityInput(stack)));
            return;
        }
        if (!output) {
            if (entry.has("components") && ItemStack.isSameItemSameComponents(editableItem(entry, false), stack)) return;
            var encoded = encodeItemInput(ops, stack);
            if (encoded.has("components")) entry.add("components", encoded.get("components"));
            else entry.remove("components");
            entry.add("item", encoded.get("item"));
            return;
        }
        var encoded = RecipeComponentJson.encode(MachineOutput.RECIPE_ITEM_STACK_CODEC, ops, stack.copyWithCount(1)).getAsJsonObject();
        if (!(entry.get("stack") instanceof JsonObject result)) {
            entry.add("stack", encoded);
            return;
        }
        result.add("id", encoded.get("id"));
        if (encoded.has("components")) result.add("components", encoded.get("components"));
        else result.remove("components");
    }

    public static boolean condition(JsonElement entry) {
        if (!entry.isJsonObject() || !entry.getAsJsonObject().has("type")) return true;
        String type = entry.getAsJsonObject().get("type").getAsString();
        return !List.of("item", MmcrDurabilityInput.KIND, "fluid", "energy", "stress", "mana", "source", "chemical", "heat", "temperature", "high_voltage", "extreme_high_voltage").contains(type.substring(type.indexOf(':') + 1));
    }

    public static boolean output(JsonElement entry) {
        if (!entry.isJsonObject()) return false;
        var object = entry.getAsJsonObject();
        if (object.has("io")) return object.get("io").getAsString().equalsIgnoreCase("output");
        // The heat requirement is intrinsically an output, and its codec omits the direction.
        return new JsonPrimitive("mekanism:heat").equals(object.get("type"));
    }

    public static String quantityKey(JsonObject entry) {
        for (String key : List.of("durability", "count", "amount", "fe_per_tick", "stress", "value", "heat"))
            if (entry.has(key)) return key;
        if (entry.has("stack") && entry.get("stack").isJsonObject())
            return entry.get("type").getAsString().contains("fluid") ? "amount" : "count";
        return null;
    }

    public static JsonObject quantityOwner(JsonObject entry) {
        return entry.has("stack") && entry.get("stack").isJsonObject() ? entry.getAsJsonObject("stack") : entry;
    }

    public static JsonObject resourceOwner(JsonElement entry) {
        if (!entry.isJsonObject()) return null;
        var obj = entry.getAsJsonObject();
        for (String key : List.of("id", "item", "fluid")) if (obj.has(key) && obj.get(key).isJsonPrimitive()) return obj;
        for (var child : obj.entrySet()) {
            var owner = resourceOwner(child.getValue());
            if (owner != null) return owner;
        }
        return null;
    }

    public static String resourceKey(JsonObject owner) {
        for (String key : List.of("id", "item", "fluid")) if (owner.has(key) && owner.get(key).isJsonPrimitive()) return key;
        throw new IllegalArgumentException("No resource field");
    }

    static boolean itemKind(String kind) { return kind.equals("item") || kind.equals(MmcrDurabilityInput.KIND); }

    static Registry<?> tagRegistry(String kind) {
        return switch (kind) {
            case "item" -> BuiltInRegistries.ITEM;
            case "fluid" -> BuiltInRegistries.FLUID;
            case "chemical" -> available(kind) ? mekanism.api.MekanismAPI.CHEMICAL_REGISTRY : null;
            default -> null;
        };
    }

    static <T> List<ResourceLocation> tagMembers(Registry<T> registry, ResourceLocation tag) {
        return registry.getTag(TagKey.create(registry.key(), tag)).stream().flatMap(set -> set.stream())
                .map(holder -> registry.getKey(holder.value())).sorted().toList();
    }

    static JsonObject tagInput(String kind, ResourceLocation tag) {
        MachineRequirement requirement = switch (kind) {
            case "item" -> new ItemRequirement(IOType.INPUT, Ingredient.of(TagKey.create(BuiltInRegistries.ITEM.key(), tag)), 1, ItemStack.EMPTY);
            case "fluid" -> new FluidRequirement(IOType.INPUT, FluidIngredient.tag(TagKey.create(BuiltInRegistries.FLUID.key(), tag)), 1000, FluidStack.EMPTY);
            case "chemical" -> new cn.howxu.mmcr.compat.mekanism.loaded.LoadedChemicalRequirement(IOType.INPUT,
                    cn.howxu.mmcr.api.compat.mekanism.ChemicalIngredient.tag(tag, 1), 1, List.of(), 1);
            default -> throw new IllegalArgumentException(kind);
        };
        var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
        return MachineRequirement.CODEC.encodeStart(ops, requirement).getOrThrow().getAsJsonObject();
    }

    static String simpleInputTag(JsonObject entry, String kind) {
        if (kind.equals("chemical")) return new JsonPrimitive("tag").equals(entry.get("kind")) ? entry.get("id").getAsString() : null;
        return entry.get(kind) instanceof JsonObject value && value.has("tag") && value.size() == 1 ? value.get("tag").getAsString() : null;
    }

    public static String ingredientSummary(JsonElement value, String kind) {
        var names = new java.util.ArrayList<String>();
        if (value instanceof JsonObject entry && kind.equals("chemical")) {
            String tag = simpleInputTag(entry, kind);
            if (tag != null) return "#" + tag;
        }
        if (value.isJsonArray()) for (var child : value.getAsJsonArray()) names.add(ingredientSummary(child, kind));
        else if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            var id = ResourceLocation.tryParse(value.getAsString());
            if (id != null && itemKind(kind) && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)) names.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id).getDefaultInstance().getHoverName().getString());
        }
        else if (value.isJsonObject()) for (var field : value.getAsJsonObject().entrySet()) {
            var child = field.getValue();
            if (child.isJsonObject() || child.isJsonArray()) names.add(ingredientSummary(child, kind));
            else if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isString()) {
                String id = child.getAsString();
                var location = ResourceLocation.tryParse(id);
                if (field.getKey().equals("tag")) names.add("#" + id);
                else if (location != null && List.of("id", "item", "fluid", "items").contains(field.getKey())) {
                    if (itemKind(kind) && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(location)) names.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(location).getDefaultInstance().getHoverName().getString());
                    else if (kind.equals("fluid") && net.minecraft.core.registries.BuiltInRegistries.FLUID.containsKey(location)) names.add(new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.core.registries.BuiltInRegistries.FLUID.get(location), 1).getHoverName().getString());
                    else names.add(id);
                }
            }
        }
        return names.stream().filter(name -> !name.isBlank()).distinct().collect(java.util.stream.Collectors.joining(" / "));
    }

    public static void validate(JsonObject entry, boolean nativeOutput) {
        for (String key : List.of("chance", "consume_chance")) if (entry.has(key)) {
            if (!entry.get(key).isJsonPrimitive() || !entry.getAsJsonPrimitive(key).isNumber())
                throw new IllegalArgumentException(net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.pool.invalid_probability", net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.field." + key)).getString());
            double chance = entry.get(key).getAsDouble();
            if (!Double.isFinite(chance) || chance < 0 || chance > 1)
                throw new IllegalArgumentException(net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.pool.invalid_probability", net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.field." + key)).getString());
        }
        String quantity = quantityKey(entry);
        if (quantity != null && quantityOwner(entry).has(quantity) && !List.of("stress", "value", "heat").contains(quantity)) {
            var value = quantityOwner(entry).get(quantity);
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException(net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.pool.integer_quantity").getString());
            var number = value.getAsBigDecimal();
            if (number.stripTrailingZeros().scale() > 0 || number.signum() < 0 || number.compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE)) > 0) throw new IllegalArgumentException(net.minecraft.network.chat.Component.translatable("recipe_canvas.machine.pool.integer_quantity").getString());
        }
        var ops = RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
        if (nativeOutput) MachineOutput.CODEC.parse(ops, entry).getOrThrow();
        else MachineRequirement.CODEC.parse(ops, entry).getOrThrow();
    }
}
