package dev.recipecanvas.files;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.component.CustomData;

import java.util.Set;

/** Keeps the NBT types of components whose Minecraft codec also accepts SNBT strings. */
public final class RecipeComponentJson {
    private static final Set<String> NBT_COMPONENTS = Set.of("minecraft:custom_data", "minecraft:entity_data",
            "minecraft:bucket_entity_data", "minecraft:block_entity_data");

    private RecipeComponentJson() {}

    public static <T> JsonElement encode(Encoder<T> codec, DynamicOps<JsonElement> ops, T value) {
        var json = codec.encodeStart(ops, value).getOrThrow();
        if (hasNbtComponent(json)) {
            var nbtOps = ops instanceof RegistryOps<JsonElement> registryOps ? registryOps.withParent(NbtOps.INSTANCE) : NbtOps.INSTANCE;
            preserveNbtComponents(json, codec.encodeStart(nbtOps, value).getOrThrow());
        }
        return json;
    }

    private static boolean hasNbtComponent(JsonElement value) {
        if (value instanceof JsonObject object) {
            return object.entrySet().stream().anyMatch(field -> NBT_COMPONENTS.contains(field.getKey())
                    ? field.getValue().isJsonObject() : hasNbtComponent(field.getValue()));
        }
        return value instanceof JsonArray array && array.asList().stream().anyMatch(RecipeComponentJson::hasNbtComponent);
    }

    private static void preserveNbtComponents(JsonElement json, Tag nbt) {
        if (json instanceof JsonObject object && nbt instanceof CompoundTag compound) {
            for (var field : object.entrySet()) {
                var value = compound.get(field.getKey());
                if (NBT_COMPONENTS.contains(field.getKey())) {
                    if (value instanceof CompoundTag data && field.getValue().isJsonObject()
                            && !CustomData.CODEC.parse(JsonOps.INSTANCE, field.getValue()).result().filter(CustomData.of(data)::equals).isPresent()) {
                        field.setValue(new JsonPrimitive(data.toString()));
                    }
                } else if (value != null) {
                    preserveNbtComponents(field.getValue(), value);
                }
            }
        } else if (json instanceof JsonArray array) {
            NbtOps.INSTANCE.getStream(nbt).result().ifPresent(stream -> {
                var elements = stream.toList();
                if (elements.size() == array.size()) {
                    for (int i = 0; i < array.size(); i++) preserveNbtComponents(array.get(i), elements.get(i));
                }
            });
        }
    }

    static boolean sameNbtComponent(String field, JsonElement source, JsonElement encoded) {
        if (!NBT_COMPONENTS.contains(field)) return false;
        var data = CustomData.CODEC.parse(JsonOps.INSTANCE, source).result();
        return data.isPresent() && data.equals(CustomData.CODEC.parse(JsonOps.INSTANCE, encoded).result());
    }
}
