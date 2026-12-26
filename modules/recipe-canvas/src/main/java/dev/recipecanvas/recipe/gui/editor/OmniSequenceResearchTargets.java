package dev.recipecanvas.recipe.gui.editor;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.data.RecipeOperation;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

final class OmniSequenceResearchTargets {
    private static final ResourceLocation FABRICATION = RecipeResearchCatalog.MATTER.withPath("matter_fabrication");

    record Target(String id, ResourceLocation source, ItemStack result, String name) {
        Target(String id, ResourceLocation source, ItemStack result) {
            this(id, source, result, result.isEmpty() ? "" : MaterialPicker.itemChoiceName(result));
        }

        String label() {
            return name.isEmpty() ? id : name + " · " + id;
        }

        IGuiTexture icon() {
            return result.isEmpty() ? IGuiTexture.EMPTY : new ItemStackTexture(result.copyWithCount(1));
        }
    }

    private OmniSequenceResearchTargets() {}

    static Map<String, Target> read(RecipeEditor editor) {
        var targets = new TreeMap<String, Target>();
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) {
            for (var recipe : OmniSequenceGeneratedResearch.fabrication(server).values()) {
                var id = recipe.id().toString();
                targets.put(id, new Target(id, recipe.sourceId() == null ? recipe.id() : recipe.sourceId(), recipe.result()));
            }
        }
        for (var rows : editor.recipeCatalog.entries().values()) for (var row : rows) {
            var entry = row.entry();
            if (!row.type().equals(FABRICATION) || entry.isImplicitId() || entry.getOperation() == RecipeOperation.REMOVE) continue;
            var id = entry.getRecipeId().toString();
            targets.putIfAbsent(id, new Target(id, entry.getRecipeId(), row.result()));
        }
        if (editor.getCurrentProject() instanceof RecipeProject project) {
            for (var entry : project.getRecipeFile().getEntries()) {
                if (!entry.isType(FABRICATION) || entry.isImplicitId()) continue;
                var id = entry.getRecipeId().toString();
                if (entry.getOperation() == RecipeOperation.REMOVE) targets.remove(id);
                else targets.putIfAbsent(id, new Target(id, entry.getRecipeId(), ItemStack.EMPTY));
            }
        }
        return targets;
    }

    static Target target(Map<String, Target> targets, String id) {
        var target = targets.get(id);
        return target == null ? new Target(id, ResourceLocation.tryParse(id), ItemStack.EMPTY) : target;
    }

    static void choose(RecipeEditor editor, String title, Collection<Target> options, Consumer<Target> accept) {
        MaterialPicker.showChoices(editor.getModularUI(), title, List.copyOf(options),
                target -> Component.literal(target.label()), Target::label, Target::icon, accept);
    }

    static void browse(RecipeEditor editor, List<String> unlocks) {
        var targets = read(editor);
        choose(editor, "查看解锁配方", unlocks.stream().distinct().map(id -> target(targets, id)).toList(),
                target -> inspect(editor, target));
    }

    static void inspect(RecipeEditor editor, Target target) {
        var dialog = WorkbenchDialogs.list("解锁配方");
        dialog.setId("workbench_research_unlock_detail");
        var body = WorkbenchDialogs.scrollForm(dialog);
        if (!target.name().isEmpty()) body.addChild(RecipeEditorUi.sectionTitle(target.name()));
        body.addChild(OmniSequenceResearchView.line(target.id()));
        if (target.source() != null) {
            if (!target.source().toString().equals(target.id())) {
                body.addChild(OmniSequenceResearchView.line("原始配方 · " + target.source()));
            }
            var definitions = editor.recipeCatalog.definitions(target.source(), false);
            for (var source : definitions) {
                body.addChild(WorkbenchDialogs.entry(source.location(), source.location(), () ->
                        net.minecraft.Util.getPlatform().openFile(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get()
                                .resolve(source.source().path()).toFile())));
            }
        }
        dialog.addButton(WorkbenchTheme.button("关闭", dialog::close));
        editor.prepareDialog(dialog);
        dialog.show(editor.getModularUI());
    }
}
