package dev.recipecanvas.mmcr.client;

import cn.howxu.mmcr.api.machine.MachineControllerSpec;
import cn.howxu.mmcr.api.machine.MachineRegistry;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.recipecanvas.client.WorkbenchDialogs;
import dev.recipecanvas.client.WorkbenchTheme;
import dev.recipecanvas.client.WorkbenchWorkspace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static dev.recipecanvas.recipe.gui.editor.RecipeEditorUi.*;

/** Texture selection is local to the page. Only a confirmed texture ID enters the machine draft. */
final class MmcrAppearanceView extends UIElement {
    static final String BASIC = "machineBasicBlock";
    static final String BASE = "controllerBaseTexture";
    static final String IDLE = "controllerIdleOverlayTexture";
    static final String ACTIVE = "controllerActiveOverlayTexture";
    static final String PORT = "formedPortBaseTexture";
    static final List<String> METHODS = List.of(BASIC, BASE, IDLE, ACTIVE, PORT);

    record PickedBlock(String value, Block block, String face) {}
    record Property(String value, Consumer<String> change) {}
    static final class State {
        boolean running;
        boolean showMaterials;
    }

    private final State state;
    private final Map<String, PickedBlock> pickedBlocks;
    private final Map<String, Property> properties;
    private final ResourceLocation front;
    private final UIElement preview = column().setId("mmcr_controller_preview");
    private final UIElement materials = column().setId("mmcr_appearance_materials");
    private final Button idle = WorkbenchTheme.button("空闲", () -> showRunning(false));
    private final Button active = WorkbenchTheme.button("运行", () -> showRunning(true));
    private final Button toggle = WorkbenchTheme.button("材质设置", this::togglePage);
    private final UIElement sample = new UIElement().setId("mmcr_controller_front");
    private boolean compact;

    MmcrAppearanceView(ResourceLocation id, boolean scriptedController, State state, Map<String, PickedBlock> pickedBlocks,
                       Map<String, Property> properties) {
        this.state = state;
        this.pickedBlocks = pickedBlocks;
        this.properties = properties;
        var machine = MachineRegistry.getMachine(id);
        front = (scriptedController && machine != null ? machine.controller() : MachineControllerSpec.defaultsFor(id)).frontTexture();
        setId("mmcr_appearance");
        layout(layout -> layout.widthPercent(100).gapAll(5).flexShrink(0).minWidth(0));
        idle.setId("mmcr_preview_idle");
        active.setId("mmcr_preview_active");
        toggle.setId("mmcr_appearance_toggle");
        sample.layout(layout -> layout.flexShrink(0));
        preview.layout(layout -> layout.flex(1).minWidth(0).alignItems(AlignItems.CENTER));
        preview.style(style -> style.backgroundTexture(new ColorRectTexture(WorkbenchTheme.INPUT)));
        preview.addChildren(sectionTitle("控制器正面"), sample,
                WorkbenchWorkspace.tabs(idle, active).layout(layout -> layout.maxWidth(172)));
        WorkbenchWorkspace.inspectorSurface(materials);
        if (scriptedController) materials.addChild(note("控制器正面由脚本中的 controllerSpec 设置，预览使用已注册的贴图。"));
        for (String method : METHODS) {
            var property = properties.get(method);
            if (property == null) continue;
            if (property.change() == null) {
                materials.addChild(fieldGroup("recipe_canvas.machine.property." + method, note("此项由脚本动态计算，请在来源文件中修改。")));
                continue;
            }
            materials.addChild(blockProperty(method, property));
        }
        addChildren(toggle, row().layout(layout -> layout.widthPercent(100).gapAll(6)).addChildren(preview, materials));
        showRunning(state.running);
        arrange(false);
        addEventListener(UIEvents.LAYOUT_CHANGED, event -> {
            boolean narrow = getSizeWidth() < 436;
            if (getSizeWidth() > 0 && compact != narrow) arrange(narrow);
        });
    }

    private static UIElement note(String text) {
        return label(Component.literal(text)).textStyle(style -> style.textWrap(TextWrap.WRAP))
                .layout(layout -> layout.widthPercent(100));
    }

    private void togglePage() {
        state.showMaterials = !state.showMaterials;
        arrange(compact);
    }

    private void arrange(boolean narrow) {
        compact = narrow;
        toggle.setDisplay(narrow);
        toggle.setText(Component.literal(state.showMaterials ? "返回预览" : "材质设置"));
        preview.setDisplay(!narrow || !state.showMaterials);
        materials.setDisplay(!narrow || state.showMaterials);
        int size = narrow ? 80 : 112;
        sample.layout(layout -> layout.width(size).height(size));
        preview.layout(layout -> layout.gapAll(narrow ? 4 : 10).paddingAll(narrow ? 4 : 8));
        materials.layout(layout -> layout.widthPercent(narrow ? 100 : 58).gapAll(narrow ? 2 : 5).paddingAll(narrow ? 3 : 8));
    }

    private ResourceLocation value(String key) {
        var property = properties.get(key);
        return property == null || property.value().isBlank() ? null : ResourceLocation.tryParse(property.value());
    }

    private void showRunning(boolean running) {
        state.running = running;
        (running ? active : idle).addClass("selected");
        (running ? idle : active).removeClass("selected");
        var base = value(BASE);
        var basic = value(BASIC);
        if (base == null && properties.containsKey(BASE) && basic != null && BuiltInRegistries.BLOCK.containsKey(basic)) {
            var textures = appearanceTextures(BuiltInRegistries.BLOCK.get(basic));
            base = textures.getOrDefault("north", textures.get("default"));
        }
        var background = base != null ? base : front;
        var overlay = value(running ? ACTIVE : IDLE);
        sample.style(style -> style.backgroundTexture(overlay == null ? appearanceTextureIcon(background)
                        : IGuiTexture.group(appearanceTextureIcon(background), appearanceTextureIcon(overlay)))
                .tooltips(Component.literal(overlay == null ? background.toString() : background + " + " + overlay)));
    }

    private UIElement blockProperty(String method, Property property) {
        String stored = property.value();
        boolean basic = method.equals(BASIC);
        var shownBlock = blockForProperty(method, stored, basic);
        var body = column().layout(layout -> layout.widthPercent(100).gapAll(3));
        Consumer<String> update = next -> {
            if (!next.equals(stored)) property.change().accept(next);
        };
        var title = shownBlock != null
                ? Component.translatable("recipe_canvas.machine.value.selected_block", shownBlock.getName(), BuiltInRegistries.BLOCK.getKey(shownBlock).toString())
                : stored.isBlank() ? Component.translatable("recipe_canvas.machine.action.select_block") : Component.literal(stored);
        var pick = WorkbenchTheme.button(title, () ->
            MaterialPicker.showBlocks(getModularUI(), stack -> {
                if (!(stack.getItem() instanceof BlockItem item)) return;
                var block = item.getBlock();
                if (basic) update.accept(BuiltInRegistries.BLOCK.getKey(block).toString());
                else chooseAppearanceFace(method, block, update);
            }));
        pick.setId("mmcr_block_" + method);
        pick.textStyle(style -> style.adaptiveWidth(true).textWrap(TextWrap.HOVER_ROLL));
        pick.text.layout(layout -> layout.minWidth(0).flexShrink(1));
        pick.text.setOverflowVisible(false);
        if (basic && shownBlock != null) pick.addPreIcon(new ItemStackTexture(new ItemStack(shownBlock)));
        if (!basic && !stored.isBlank()) {
            var texture = ResourceLocation.tryParse(stored);
            if (texture != null) pick.addPreIcon(appearanceTextureIcon(texture));
        }
        var storedValue = Component.literal(stored);
        pick.style(style -> style.tooltips(title, Component.translatable("recipe_canvas.machine.action.select_block"), storedValue));
        var controls = row().layout(layout -> layout.widthPercent(100).gapAll(3)).addChild(pick.layout(layout -> layout.flex(1).minWidth(0)));
        if (!basic && shownBlock != null) {
            controls.addChild(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.choose_face"),
                    () -> chooseAppearanceFace(method, shownBlock, update)).setId("mmcr_choose_face_" + method));
        }
        controls.addChild(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.clear"), () -> {
            pickedBlocks.remove(method);
            update.accept("");
        }).setActive(!stored.isBlank()));
        body.addChild(controls);
        return fieldGroup("recipe_canvas.machine.property." + method, body);
    }

    private Block blockForProperty(String method, String value, boolean basic) {
        var chosen = pickedBlocks.get(method);
        if (chosen != null && chosen.value().equals(value)) return chosen.block();
        if (value.isBlank()) return null;
        var id = ResourceLocation.tryParse(value);
        if (id == null) return null;
        var candidate = basic ? id : id.getPath().startsWith("block/") ? id.withPath(id.getPath().substring(6)) : null;
        if (candidate == null || !BuiltInRegistries.BLOCK.containsKey(candidate)) return null;
        var block = BuiltInRegistries.BLOCK.get(candidate);
        return basic || appearanceTextures(block).containsValue(id) ? block : null;
    }

    private void chooseAppearanceFace(String method, Block block, Consumer<String> update) {
        var dialog = WorkbenchDialogs.form(Component.translatable("recipe_canvas.machine.action.choose_face").getString());
        dialog.setId("mmcr_texture_faces");
        dialog.addContent(label(block.getName()));
        var directions = List.of(Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
        var textures = appearanceTextures(block);
        for (int offset = 0; offset < directions.size(); offset += 2) {
            var faces = row().layout(layout -> layout.widthPercent(100).gapAll(4));
            for (var face : directions.subList(offset, offset + 2)) {
                var button = appearanceTextureButton(dialog, method, block, update, face.getName(),
                        Component.translatable("recipe_canvas.machine.face." + face.getName()), textures.get(face.getName()));
                faces.addChild(button.setId("mmcr_texture_face_" + face.getName()).layout(layout -> layout.flex(1).minWidth(0)));
            }
            dialog.addContent(faces);
        }
        dialog.addButton(appearanceTextureButton(dialog, method, block, update, "default",
                Component.translatable("recipe_canvas.machine.face.default"), textures.get("default")).setId("mmcr_texture_face_default"));
        dialog.addButton(WorkbenchTheme.button(Component.translatable("recipe_canvas.machine.action.cancel"), dialog::close));
        dialog.show(getModularUI());
    }

    private Button appearanceTextureButton(Dialog dialog, String method, Block block, Consumer<String> update, String face, Component name, ResourceLocation texture) {
        var button = WorkbenchTheme.button(name, texture == null ? () -> {} : () -> {
            dialog.close();
            pickedBlocks.put(method, new PickedBlock(texture.toString(), block, face));
            update.accept(texture.toString());
        });
        if (texture != null) {
            var choice = pickedBlocks.get(method);
            if (choice != null && choice.block() == block && choice.face().equals(face)) button.addClass("selected");
            button.addPreIcon(appearanceTextureIcon(texture));
            button.style(style -> style.tooltips(name, Component.literal(texture.toString())));
        } else {
            button.setActive(false);
            button.style(style -> style.tooltips(Component.translatable("recipe_canvas.machine.error.no_texture")));
        }
        return button;
    }

    private static Map<String, ResourceLocation> appearanceTextures(Block block) {
        var state = block.defaultBlockState();
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        var textures = new HashMap<String, ResourceLocation>();
        for (var face : Direction.values()) {
            var quads = model.getQuads(state, face, RandomSource.create(0), ModelData.EMPTY, null);
            for (var quad : quads) textures.putIfAbsent(face.getName(), quad.getSprite().contents().name());
        }
        // Some models leave their quads unculled and still declare their geometric direction.
        for (var quad : model.getQuads(state, null, RandomSource.create(0), ModelData.EMPTY, null)) {
            textures.putIfAbsent(quad.getDirection().getName(), quad.getSprite().contents().name());
        }
        textures.put("default", model.getParticleIcon(ModelData.EMPTY).contents().name());
        textures.values().removeIf(MissingTextureAtlasSprite.getLocation()::equals);
        return textures;
    }

    private static IGuiTexture appearanceTextureIcon(ResourceLocation texture) {
        return (graphics, mouseX, mouseY, x, y, width, height, partial) -> {
            var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(texture);
            graphics.blit(Math.round(x), Math.round(y), 0, Math.round(width), Math.round(height), sprite);
        };
    }
}
