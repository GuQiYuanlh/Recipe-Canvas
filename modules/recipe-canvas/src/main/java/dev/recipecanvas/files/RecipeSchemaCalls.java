package dev.recipecanvas.files;

import com.google.gson.*;
import dev.latvian.mods.kubejs.core.RecipeManagerKJS;
import dev.latvian.mods.kubejs.plugin.builtin.wrapper.ItemWrapper;
import dev.latvian.mods.kubejs.recipe.KubeRecipe;
import dev.latvian.mods.kubejs.recipe.RecipesKubeEvent;
import dev.latvian.mods.kubejs.recipe.RecipeTypeFunction;
import dev.latvian.mods.kubejs.recipe.schema.function.RecipeSchemaJSFunction;
import dev.latvian.mods.kubejs.recipe.schema.function.SetFunction;
import dev.latvian.mods.kubejs.script.SourceLine;
import dev.latvian.mods.kubejs.util.ErrorStack;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.Parser;
import dev.latvian.mods.rhino.ast.*;
import com.mojang.serialization.DynamicOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import dev.recipecanvas.project.RecipeNumbers;
import java.util.*;

import static dev.recipecanvas.files.RecipeScriptDocument.*;

final class RecipeSchemaCalls {
    private RecipesKubeEvent event;
    private Context context;

    private void load() {
        if (event != null) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new IllegalArgumentException("读取 KubeJS 配方简写需要本地世界的配方 Schema");
        var resources = ((RecipeManagerKJS) server.getRecipeManager()).kjs$getResources();
        if (resources == null) throw new IllegalArgumentException("世界的 KubeJS 配方 Schema 尚未加载");
        context = resources.kjs$getServerScriptManager().contextFactory.enter();
        event = recipeEvent(server);
    }

    String render(String receiver, JsonObject recipe, DynamicOps<JsonElement> ops) {
        if (recipe.has("neoforge:conditions")) return null;
        load();
        var id = ResourceLocation.parse(recipe.get("type").getAsString());
        var function = event.getRecipeFunction(id.toString());
        if (function == null) return null;
        var expected = RecipeDocuments.encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, recipe).getOrThrow());
        String method = switch (id.toString()) {
            case "kubejs:shaped", "kubejs:shapeless", "minecraft:smelting", "minecraft:blasting",
                 "minecraft:smoking", "minecraft:stonecutting" -> id.getPath();
            case "minecraft:campfire_cooking" -> "campfireCooking";
            case "minecraft:smithing_transform" -> "smithing";
            case "minecraft:smithing_trim" -> "smithingTrim";
            default -> "recipes" + memberAccess(id.getNamespace()) + memberAccess(id.getPath());
        };
        var constructors = function.schemaType.schema.constructors();
        for (int size : constructors.keySet().intStream().sorted().toArray()) {
            if (size == 0) continue;
            var values = new ArrayList<JsonElement>();
            for (var key : constructors.get(size).keys) {
                var value = key.names.stream().map(recipe::get).filter(Objects::nonNull).findFirst().orElse(null);
                if (value == null) break;
                values.add(value);
            }
            if (values.size() != size) continue;
            var compactValues = values.stream().map(RecipeSchemaCalls::compactArgument).toList();
            String compact = arguments(compactValues);
            String literal = arguments(values);
            for (String arguments : compact.equals(literal) ? List.of(compact) : List.of(compact, literal)) {
                String call = method + '(' + arguments + ')';
                if (roundTrips(receiver, call, expected, ops)) return call;
            }
        }
        {
            var fields = recipe.deepCopy();
            fields.remove("type");
            String call = method + '(' + arguments(List.of(fields)) + ')';
            if (roundTrips(receiver, call, expected, ops)) return call;
        }
        return null;
    }

    private static String arguments(List<JsonElement> values) {
        var compact = String.join(", ", values.stream().map(INLINE::toJson).toList());
        if (compact.length() <= 100 || values.stream().allMatch(JsonElement::isJsonPrimitive)) return compact;
        return "\n  " + String.join(",\n  ", values.stream().map(value -> GSON.toJson(value).replace("\n", "\n  ")).toList()) + "\n";
    }

    private boolean roundTrips(String receiver, String expression, JsonObject expected, DynamicOps<JsonElement> ops) {
        try {
            var call = asCall(((ExpressionStatement) new Parser(RHINO.enter())
                    .parse(receiver + '.' + expression + ';', "recipe.js", 1).getFirstChild()).getExpression());
            var read = decode(call, receiver, List.of());
            var normalized = RecipeDocuments.encodeNativeRecipe(ops, Recipe.CODEC.parse(ops, read).getOrThrow());
            return RecipeNumbers.same(expected, normalized);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static JsonElement compactArgument(JsonElement value) {
        if (value instanceof JsonObject object) {
            if (object.size() == 1 && object.get("item") instanceof JsonPrimitive item && item.isString()) return item;
            if (object.size() == 1 && object.get("tag") instanceof JsonPrimitive tag && tag.isString())
                return new JsonPrimitive("#" + tag.getAsString());
            if (object.get("id") instanceof JsonPrimitive id && id.isString()
                    && (object.size() == 1 || object.size() == 2 && new JsonPrimitive(1).equals(object.get("count")))) return id;
            var compact = new JsonObject();
            object.entrySet().forEach(field -> compact.add(field.getKey(), compactArgument(field.getValue())));
            return compact;
        }
        if (value instanceof JsonArray list) {
            var compact = new JsonArray();
            list.forEach(element -> compact.add(compactArgument(element)));
            return compact;
        }
        return value;
    }

    private static String memberAccess(String key) {
        return key.matches("[A-Za-z_$][A-Za-z0-9_$]*") ? "." + key : "[" + INLINE.toJson(key) + "]";
    }

    JsonObject decode(FunctionCall call, String receiver, List<FunctionCall> settings) {
        List<String> path = new ArrayList<>();
        AstNode target = call.getTarget();
        while (target instanceof PropertyGet || target instanceof ElementGet) {
            if (target instanceof PropertyGet property) {
                path.addFirst(property.getProperty().getIdentifier());
                target = property.getTarget();
            } else if (target instanceof ElementGet element) {
                path.addFirst(string(literal(element.getElement())));
                target = element.getTarget();
            }
        }
        require(name(target, receiver) && (path.size() == 1 || path.getFirst().equals("recipes") && path.size() <= 3));
        load();
        try {
            var function = path.size() == 1 ? switch (path.getFirst()) {
                case "shaped" -> event.shaped;
                case "shapeless" -> event.shapeless;
                case "vanillaShaped" -> event.vanillaShaped;
                case "vanillaShapeless" -> event.vanillaShapeless;
                case "smelting" -> event.smelting;
                case "blasting" -> event.blasting;
                case "smoking" -> event.smoking;
                case "campfireCooking" -> event.campfireCooking;
                case "stonecutting" -> event.stonecutting;
                case "smithing" -> event.smithing;
                case "smithingTrim" -> event.smithingTrim;
                default -> throw unsupported();
            } : path.size() == 2 && event.getRecipes().get(path.get(1)) instanceof RecipeTypeFunction alias
                    ? alias : event.getRecipeFunction(path.size() == 2 ? path.get(1) : path.get(1) + ':' + path.get(2));
            require(function != null);
            Object[] arguments = call.getArguments().stream().map(this::argument).toArray();
            var recipe = function.createRecipe(context, SourceLine.UNKNOWN, new ErrorStack(), arguments);
            for (var setting : settings) {
                String name = ((PropertyGet) setting.getTarget()).getProperty().getIdentifier();
                if (name.equals("group")) {
                    recipe.group(string(onlyArgument(setting)));
                    continue;
                }
                if (Set.of("smelting", "blasting", "smoking", "campfireCooking").contains(path.getLast())) {
                    String key = switch (name) {
                        case "xp", "experience" -> "experience";
                        case "cookingTime", "time" -> "cookingtime";
                        default -> null;
                    };
                    if (key != null) {
                        require(setting.getArguments().size() == 1);
                        recipe.set(context, key, argument(setting.getArguments().getFirst()));
                        continue;
                    }
                }
                var schemaFunction = function.schemaType.schema.functions.get(name);
                require(schemaFunction != null && schemaFunction.function() instanceof SetFunction.Resolved
                        && schemaFunction.arguments().size() == setting.getArguments().size());
                var types = schemaFunction.arguments().stream().map(component -> component.typeInfo()).toArray(dev.latvian.mods.rhino.type.TypeInfo[]::new);
                new RecipeSchemaJSFunction(recipe, types, schemaFunction.function())
                        .call(context, null, null, setting.getArguments().stream().map(this::argument).toArray());
            }
            recipe.serializeChanges();
            require(!recipe.creationError && recipe.json != null);
            recipe.json.remove(KubeRecipe.CHANGED_MARKER);
            return recipe.json;
        } catch (RuntimeException malformed) {
            String detail = com.google.common.base.Throwables.getRootCause(malformed).getMessage();
            throw new IllegalArgumentException(detail == null || detail.isBlank() ? "配方简写无法无损读取"
                    : "配方简写无法无损读取 · " + detail, malformed);
        }
    }

    private Object argument(AstNode node) {
        node = unwrap(node);
        if (node instanceof FunctionCall call && member(call, "Item", "of")) {
            var args = call.getArguments();
            require(args.size() == 1 || args.size() == 2);
            var stack = ItemWrapper.wrapResult(context, argument(args.getFirst())).getOrThrow();
            if (args.size() == 1) return stack;
            var count = literal(args.get(1));
            require(count instanceof JsonPrimitive primitive && primitive.isNumber());
            return ItemWrapper.of(stack, count.getAsBigDecimal().intValueExact());
        }
        if (node instanceof ArrayLiteral array) return array.getElements().stream().map(this::argument).toList();
        return GSON.fromJson(literal(node), Object.class);
    }
}
