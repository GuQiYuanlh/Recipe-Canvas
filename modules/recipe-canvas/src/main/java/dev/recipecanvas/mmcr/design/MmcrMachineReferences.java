package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.machine.MachineControllerSpec;
import com.google.gson.JsonPrimitive;
import dev.latvian.mods.rhino.ast.*;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;

record MmcrMachineReferences(String oldMachine, String newMachine, String oldController, String newController) {
    private static final Set<String> MACHINE_FIELDS = Set.of("machine_id", "machineId", "required_host_ids");
    private static final Set<String> MACHINE_CALLS = Set.of("createMachine", "createStructure", "host",
            "allowNetworkMachine", "registerControllerScreenText", "addMachineWorkstation");

    MmcrMachineReferences(String oldId, String newId) {
        this(oldId, newId, controllerId(oldId), controllerId(newId));
    }

    static String controllerId(String machine) {
        return "mmcr:" + MachineControllerSpec.defaultsFor(ResourceLocation.parse(machine)).id().getPath();
    }

    String oldNameKey() { return ResourceLocation.parse(oldController).toLanguageKey("block"); }
    String newNameKey() { return ResourceLocation.parse(newController).toLanguageKey("block"); }

    boolean mayReference(String source) {
        return source.contains(oldMachine) || source.contains(oldController) || source.contains(oldNameKey());
    }

    String rewrite(String source, boolean json) {
        if (!mayReference(source)) return source;
        int offset = json ? 1 : 0;
        String input = source.startsWith("\ufeff") ? " " + source.substring(1) : source;
        var root = MmcrScriptSyntax.parse(json ? "(" + input + "\n)" : input);
        var edits = new ArrayList<Edit>();
        MmcrScriptSyntax.walk(root, node -> {
            if (node instanceof StringLiteral literal) {
                String old = literal.getValue();
                String value = replacement(literal);
                if (!old.equals(value)) {
                    int start = literal.getAbsolutePosition() - offset;
                    edits.add(new Edit(start, start + literal.getLength(), new JsonPrimitive(value).toString()));
                }
            }
        });
        var result = new StringBuilder(source);
        edits.sort(Comparator.comparingInt(Edit::start).reversed());
        for (var edit : edits) result.replace(edit.start(), edit.end(), edit.value());
        return result.toString();
    }

    private String replacement(StringLiteral literal) {
        String value = literal.getValue();
        if (literal.getParent() instanceof ObjectProperty property && property.getLeft() == literal) return value;
        if (!oldController.equals(newController)) {
            if (value.equals(oldController) || value.startsWith(oldController + "[")) {
                return newController + value.substring(oldController.length());
            }
            if (value.equals(oldNameKey()) || value.equals(oldNameKey() + ".item")) {
                return newNameKey() + value.substring(oldNameKey().length());
            }
        }
        return value.equals(oldMachine) && isMachineArgument(literal) ? newMachine : value;
    }

    private static boolean isMachineArgument(StringLiteral literal) {
        AstNode node = literal;
        while (node.getParent() instanceof ArrayLiteral) node = node.getParent();
        if (node.getParent() instanceof ObjectProperty property && property.getRight() == node) {
            return switch (property.getLeft()) {
                case Name name -> MACHINE_FIELDS.contains(name.getIdentifier());
                case StringLiteral name -> MACHINE_FIELDS.contains(name.getValue());
                default -> false;
            };
        }
        if (!(node.getParent() instanceof FunctionCall call) || !(call.getTarget() instanceof PropertyGet method)) return false;
        String name = method.getProperty().getIdentifier();
        return MACHINE_CALLS.contains(name) && (name.equals("host") || call.getArguments().getFirst() == node);
    }

    private record Edit(int start, int end, String value) {}
}
