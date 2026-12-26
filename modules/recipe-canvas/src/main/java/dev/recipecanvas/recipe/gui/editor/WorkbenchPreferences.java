package dev.recipecanvas.recipe.gui.editor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.editor.keymap.EditorActions;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.keymap.Keymap;
import com.lowdragmc.lowdraglib2.editor.keymap.ui.KeyChordField;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import dev.recipecanvas.recipe.RecipeRuntime;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

final class WorkbenchPreferences {
    private static final Map<ResourceLocation, KeyChord> DEFAULTS = Map.of(
            EditorActions.CLOSE_EDITOR, KeyChord.key(GLFW.GLFW_KEY_ESCAPE),
            EditorActions.SAVE, KeyChord.ctrl(GLFW.GLFW_KEY_S),
            EditorActions.SAVE_AS, KeyChord.ctrlShift(GLFW.GLFW_KEY_S));
    private static final KeyChord JEI_OVERLAY = KeyChord.ctrl(GLFW.GLFW_KEY_O);
    private final Map<ResourceLocation, Keymap.Bindings> bindings = new HashMap<>();
    boolean keepDrafts;
    boolean mmcrPage;
    int screenScale = 3;

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("recipe_canvas/editor.json"); }

    static WorkbenchPreferences load() {
        var result = new WorkbenchPreferences();
        var path = file();
        if (!Files.isRegularFile(path)) return result;
        try (var input = Files.newBufferedReader(path)) {
            var root = JsonParser.parseReader(input).getAsJsonObject();
            var shortcuts = object(root, "keymap");
            if (root.has("keepDrafts")) result.keepDrafts = root.get("keepDrafts").getAsBoolean();
            if (root.has("screenScale")) result.screenScale = Math.max(-1, root.get("screenScale").getAsInt());
            if (root.has("mmcrPage")) result.mmcrPage = root.get("mmcrPage").getAsBoolean();
            for (var id : DEFAULTS.keySet()) {
                if (!shortcuts.has(id.toString())) continue;
                var entry = object(shortcuts, id.toString());
                result.bindings.put(id, Keymap.Bindings.of(chord(entry, "primary"), chord(entry, "secondary")));
            }
        } catch (IOException | RuntimeException failure) {
            RecipeRuntime.LOGGER.warn("Could not read workbench settings from {}", path, failure);
        }
        return result;
    }

    private static JsonObject object(JsonObject parent, String key) {
        return parent.has(key) ? parent.getAsJsonObject(key) : new JsonObject();
    }

    private static KeyChord chord(JsonObject entry, String name) {
        var key = entry.get(name);
        if (key == null || !key.isJsonPrimitive()) return KeyChord.UNBOUND;
        return KeyChord.parse(key.getAsString()).filter(chord -> !reserved(chord)).orElse(KeyChord.UNBOUND);
    }

    private Keymap.Bindings get(ResourceLocation action) {
        return bindings.getOrDefault(action, Keymap.Bindings.of(DEFAULTS.get(action), KeyChord.UNBOUND));
    }

    private static boolean reserved(KeyChord chord) {
        return chord.equals(JEI_OVERLAY) && dev.recipecanvas.RecipeCanvasMod.isJeiLoaded();
    }

    boolean matches(ResourceLocation action, KeyChord chord) {
        return chord.isBound() && !reserved(chord) && get(action).matches(chord);
    }

    boolean hasShortcutConflict() {
        var seen = new HashSet<KeyChord>();
        if (dev.recipecanvas.RecipeCanvasMod.isJeiLoaded()) seen.add(JEI_OVERLAY);
        for (var id : DEFAULTS.keySet()) {
            var bound = get(id);
            if (bound.primary().isBound() && !seen.add(bound.primary())) return true;
            if (bound.secondary().isBound() && !seen.add(bound.secondary())) return true;
        }
        return false;
    }

    UIElement shortcutField(String label, ResourceLocation action) {
        var primary = new KeyChordField(get(action).primary());
        var secondary = new KeyChordField(get(action).secondary());
        primary.setOnChordChanged(chord -> bindings.put(action, get(action).withPrimary(chord)));
        secondary.setOnChordChanged(chord -> bindings.put(action, get(action).withSecondary(chord)));
        primary.layout(layout -> layout.flex(1.35f).minWidth(0));
        secondary.layout(layout -> layout.flex(1).minWidth(0));
        return RecipeEditor.settingsRow(label, RecipeEditorUi.row().layout(layout -> layout.gapAll(4)).addChildren(primary, secondary));
    }

    WorkbenchPreferences copy() {
        var copy = new WorkbenchPreferences();
        copy.apply(this);
        return copy;
    }

    void apply(WorkbenchPreferences update) {
        keepDrafts = update.keepDrafts;
        mmcrPage = update.mmcrPage;
        screenScale = update.screenScale;
        bindings.clear();
        bindings.putAll(update.bindings);
    }

    void save() {
        var root = new JsonObject();
        root.addProperty("keepDrafts", keepDrafts);
        root.addProperty("mmcrPage", mmcrPage);
        root.addProperty("screenScale", screenScale);
        var shortcuts = new JsonObject();
        bindings.forEach((id, bound) -> {
            var entry = new JsonObject();
            if (bound.primary().isBound()) entry.addProperty("primary", bound.primary().serialize());
            if (bound.secondary().isBound()) entry.addProperty("secondary", bound.secondary().serialize());
            shortcuts.add(id.toString(), entry);
        });
        root.add("keymap", shortcuts);
        var path = file();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, root.toString());
        } catch (IOException failure) {
            RecipeRuntime.LOGGER.warn("Could not save workbench settings to {}", path, failure);
        }
    }
}
