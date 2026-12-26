package dev.recipecanvas.recipe.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.project.RecipeModel.*;
import java.util.Locale;
import java.util.Set;

/** The model and the canvas must agree on material kind, direction and quantities. */
public final class MachineRecipeFields {
    private MachineRecipeFields() {}

    public static Field describe(String serializer, String name, JsonElement value, JsonObject document) {
        String key = name.toLowerCase(Locale.ROOT);
        var resource = machineResource(serializer, key);
        if (resource == null) {
            if (key.contains("fluid")) resource = Resource.FLUID;
            else if (key.contains("chemical") || value instanceof JsonObject v && v.has("chemical")) resource = Resource.CHEMICAL;
            else if (key.contains("energy") || key.contains("ae_per_tick")) resource = Resource.ENERGY;
            else if (key.contains("time") || key.contains("ticks") || key.equals("duration")) resource = Resource.TIME;
            else if (key.contains("chance") || key.equals("probability")) resource = Resource.CHANCE;
            else resource = value.isJsonPrimitive() ? Resource.VALUE : Resource.ITEM;
        }
        boolean material = resource == Resource.ITEM || resource == Resource.FLUID || resource == Resource.CHEMICAL;
        var role = key.contains("output") || key.contains("result") || key.equals("products") ? Role.OUTPUT
                : (key.equals("catalyst") || key.equals("mold")) ? Role.CATALYST : material ? Role.INPUT : Role.PARAMETER;
        String unit = switch (resource) {
            case FLUID, CHEMICAL -> "mB";
            case TIME -> "tick";
            case ENERGY -> serializer.startsWith("mekanism:") ? "J" : "";
            default -> "";
        };
        boolean tick = key.endsWith("_per_tick") || key.equals("chemical_input")
                && document.has("per_tick_usage") && document.get("per_tick_usage").getAsBoolean();
        return new Field(resource, role, value.isJsonArray() ? Slots.FIXED : Slots.SINGLE, unit, tick, Access.DECLARED);
    }

    private static Resource machineResource(String type, String name) {
        if (!type.startsWith("mekanism:")) return null;
        String recipe = type.substring(9);
        if (name.equals("per_tick_usage")) return Resource.VALUE;
        if (name.equals("secondary_chance")) return Resource.CHANCE;
        if (name.equals("duration")) return Resource.TIME;
        if (name.startsWith("fluid_")) return Resource.FLUID;
        if (name.startsWith("chemical_") || name.endsWith("_chemical_output")) return Resource.CHEMICAL;
        if (name.startsWith("item_")) return Resource.ITEM;
        if (!Set.of("input", "left_input", "right_input", "output").contains(name)) return null;
        boolean output = name.equals("output");
        return switch (recipe) {
            case "chemical_infusing", "pigment_mixing", "activating", "centrifuging" -> Resource.CHEMICAL;
            case "separating", "evaporating" -> Resource.FLUID;
            case "washing", "dissolution", "chemical_conversion", "oxidizing", "pigment_extracting" ->
                    output ? Resource.CHEMICAL : Resource.ITEM;
            case "crystallizing" -> output ? Resource.ITEM : Resource.CHEMICAL;
            case "energy_conversion" -> output ? Resource.ENERGY : Resource.ITEM;
            default -> null;
        };
    }

    public static void describeAll(JsonObject document, RecipeModel.Builder model) {
        String type = document.has("type") ? document.get("type").getAsString() : "";
        for (var entry : document.entrySet()) {
            if (entry.getKey().equals("type")) continue;
            var field = describe(type, entry.getKey(), entry.getValue(), document);
            model.field(entry.getKey(), field.resource(), field.role(), field.slots(), field.unit(), field.perTick());
        }
    }
}
