package dev.recipecanvas.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Predicate;

public record RecipeModel(Map<String, Field> fields, ResearchGraph.Node research, boolean fixedAlgorithm) {
    public enum Resource { ITEM, FLUID, CHEMICAL, ENERGY, STORAGE, TIME, CHANCE, WEIGHT, REFERENCE, VALUE }
    public enum Role { INPUT, OUTPUT, CATALYST, PARAMETER, PREREQUISITE, UNLOCK }
    public enum Access { DECLARED, ADAPTER_ONLY, PRESERVE }
    public enum Slots {
        SINGLE, FIXED, TRIM_END, COMPACT;

        public <T> List<T> read(int count, int offset, IntFunction<T> reader, Predicate<T> empty) {
            if (offset < 0 || count < 0 || count > Integer.MAX_VALUE - offset || this == SINGLE && count != 1)
                throw new IllegalArgumentException("槽位范围无效");
            var values = new ArrayList<T>();
            for (int index = 0; index < count; index++) {
                var value = reader.apply(offset + index);
                if (this != COMPACT || !empty.test(value)) values.add(value);
            }
            if (this == TRIM_END) while (!values.isEmpty() && empty.test(values.getLast())) values.removeLast();
            return values;
        }
    }

    public record Field(Resource resource, Role role, Slots slots, String unit, boolean perTick, Access access) {}
    public static final RecipeModel EMPTY = new RecipeModel(Map.of(), null, false);

    public RecipeModel {
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public static final class Builder {
        private final Map<String, Field> fields = new LinkedHashMap<>();
        private ResearchGraph.Node research;
        private boolean fixedAlgorithm;

        public Builder fixedAlgorithm() { fixedAlgorithm = true; return this; }
        public boolean declared() { return fixedAlgorithm || !fields.isEmpty(); }

        public Builder input(String name) { return item(name, Role.INPUT, Slots.SINGLE); }
        public Builder result() { return item("result", Role.OUTPUT, Slots.SINGLE); }
        public Builder smithing() { return input("template").input("base").input("addition"); }

        public Builder field(String name, Resource resource, Role role, Slots slots, String unit, boolean perTick) {
            if (fields.putIfAbsent(name, new Field(resource, role, slots, unit, perTick, Access.DECLARED)) != null)
                throw new IllegalArgumentException("重复的配方字段：" + name);
            return this;
        }

        public Builder parameter(String name, Resource resource, String unit) {
            return field(name, resource, Role.PARAMETER, Slots.SINGLE, unit, false);
        }

        public Builder item(String name, Role role, Slots slots) {
            return field(name, Resource.ITEM, role, slots, "", false);
        }

        public Builder fallback(String name, Access access) {
            fields.putIfAbsent(name, new Field(Resource.VALUE, Role.PARAMETER, Slots.SINGLE, "", false, access));
            return this;
        }

        public Builder research(ResearchGraph.Node value) { research = value; return this; }
        public RecipeModel build() { return new RecipeModel(fields, research, fixedAlgorithm); }
    }
}
