package dev.recipecanvas.mmcr.client;

import com.google.gson.*;
import java.util.List;
import java.util.Map;
import dev.recipecanvas.mmcr.design.MmcrStartupSource;

/** Serializes a machine edit before the preview request leaves the UI thread. */
record MachineDraft(JsonObject opened, JsonObject creationDraft, String renamedMachine,
                    String controllerNameDraft, String machineNameDraft, JsonObject nameDeclaration,
                    Map<Integer, String> arguments, Map<String, JsonObject> advancedRegistrations,
                    JsonArray bindings, JsonArray originalBindings, JsonObject structure) {
    JsonObject encode() {
        if (opened == null || creationDraft == null && !opened.has("startupHash")) throw new IllegalStateException("此机器没有可安全编辑的来源");
        JsonObject draft = creationDraft == null ? new JsonObject() : creationDraft.deepCopy();
        if (creationDraft == null) {
            draft.add("startupHash", opened.get("startupHash"));
            if (controllerNameDraft != null) {
                var translation = opened.getAsJsonObject("controllerName").deepCopy();
                translation.addProperty("text", controllerNameDraft);
                draft.add("controllerName", translation);
            }
        } else {
            draft.addProperty("itemName", controllerNameDraft == null
                    ? opened.getAsJsonObject("controllerName").get("text").getAsString() : controllerNameDraft);
        }
        for (String field : List.of("smartChanges", "upgradeAllow")) {
            if (opened.has(field)) draft.add(field, opened.get(field).deepCopy());
        }
        if (!advancedRegistrations.isEmpty()) {
            var rows = new JsonArray(); advancedRegistrations.values().forEach(row -> rows.add(row.deepCopy())); draft.add("advancedRegistrations", rows);
        }
        if (!renamedMachine.isBlank()) {
            if (creationDraft != null) draft.addProperty("id", renamedMachine);
            else {
                draft.addProperty("newId", renamedMachine);
                draft.add("structureHash", opened.getAsJsonObject("machine").get("hash"));
            }
        }
        draft.add("properties", registrationChanges());
        if (creationDraft != null) {
            draft.add("bindings", bindings.deepCopy());
            if (structure != null) draft.add("structure", structure);
            return draft;
        }
        if (!bindings.equals(originalBindings)) draft.add("bindings", bindings.deepCopy());
        if (structure != null && !structure.equals(opened.getAsJsonObject("machine"))) {
            JsonObject patch = new JsonObject(); patch.add("hash", opened.getAsJsonObject("machine").get("hash")); patch.add("replacement", structure); draft.add("structure", patch);
        }
        return draft;
    }
    private JsonArray registrationChanges() {
        JsonArray changes = new JsonArray();
        for (JsonElement entry : opened.getAsJsonArray("properties")) {
            JsonObject declaration = entry.getAsJsonObject(); int index = declaration.get("index").getAsInt();
            if (machineNameDraft != null && declaration == nameDeclaration) continue;
            if (declaration.has("remove") && declaration.get("remove").getAsBoolean()) {
                changes.add(declaration.deepCopy());
                continue;
            }
            if (arguments.containsKey(index)) {
                JsonArray args = JsonParser.parseString(arguments.get(index)).getAsJsonArray();
                boolean empty = !args.isEmpty() && java.util.stream.StreamSupport.stream(args.spliterator(), false).allMatch(value ->
                    value.isJsonNull() || value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && value.getAsString().isBlank());
                boolean nameMethod = MmcrStartupSource.isDisplayNameMethod(declaration.get("method").getAsString());
                if (empty && (index < 0 || !nameMethod)) {
                    if (index >= 0) {
                        var change = declaration.deepCopy();
                        String method = declaration.get("method").getAsString();
                        if (method.equals("factoryThreads")) {
                            var defaults = new JsonArray(); defaults.add(1);
                            change.add("args", defaults);
                        } else change.addProperty("remove", true);
                        changes.add(change);
                    }
                    continue;
                }
                JsonArray defaults = declaration.getAsJsonArray("args");
                if (!args.equals(defaults) || index < 0 && args.isEmpty()) { JsonObject change = declaration.deepCopy(); change.add("args", args); changes.add(change); }
            }
        }
        if (machineNameDraft != null) {
            var change = nameDeclaration == null ? new JsonObject() : nameDeclaration.deepCopy();
            if (nameDeclaration == null) change.addProperty("method", "displayNameKey");
            var args = new JsonArray();
            args.add(machineNameDraft);
            change.add("args", args);
            changes.add(change);
        }
        return changes;
    }
}
