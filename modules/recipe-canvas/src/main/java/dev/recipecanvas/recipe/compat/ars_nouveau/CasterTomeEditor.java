package dev.recipecanvas.recipe.compat.ars_nouveau;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hollingsworth.arsnouveau.api.registry.GlyphRegistry;
import com.hollingsworth.arsnouveau.api.registry.SpellSoundRegistry;
import com.hollingsworth.arsnouveau.api.spell.AbstractCastMethod;
import com.hollingsworth.arsnouveau.api.spell.AbstractSpellPart;
import com.hollingsworth.arsnouveau.api.sound.SpellSound;
import com.hollingsworth.arsnouveau.common.items.CasterTome;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.recipe.RecipeAdapter;
import dev.recipecanvas.recipe.gui.editor.MaterialPicker;
import dev.recipecanvas.recipe.data.NativeRecipeData;
import dev.recipecanvas.recipe.data.RecipeEditorCategory;
import dev.recipecanvas.recipe.data.RecipeEditorType;
import dev.recipecanvas.recipe.data.RecipeEntry;
import dev.recipecanvas.recipe.gui.canvas.RecipeCanvas;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.editor.RecipeSearchComponents;
import dev.recipecanvas.recipe.gui.editor.SlotSelection;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.gui.views.PropertiesView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportHandler;
import dev.recipecanvas.recipe.runtime.importer.RecipeImportResult;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import dev.recipecanvas.client.WorkbenchTheme;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;


@LDLRegister(registry = RecipeAdapter.ID, name = "ars_nouveau_caster_tome", modID = "ars_nouveau")
public final class CasterTomeEditor implements RecipeAdapter, RecipeImportHandler {
    private static final ResourceLocation TYPE = ResourceLocation.parse("ars_nouveau:caster_tome");
    private static final ResourceLocation CAST = ResourceLocation.parse("ars_nouveau:glyph_self");
    private static final ResourceLocation EFFECT = ResourceLocation.parse("ars_nouveau:glyph_light");
    private static final String CONSTANT_COLOR = "ars_nouveau:constant";

    @Override public RecipeImportHandler importHandler() { return this; }

    @Override public void registerEditorTypes() {
        registerCategory(RecipeEditorCategory.of(TYPE, "法典法术", TYPE.getNamespace(), TYPE, TYPE));
        registerEditorType(RecipeEditorType.of(TYPE, TYPE, "法典法术", Data.class, Canvas.class));
    }

    @Override public boolean canImport(RecipeHolder<?> holder) {
        return holder != null && TYPE.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
    }

    @Override public RecipeImportResult tryImport(RecipeHolder<?> holder, HolderLookup.Provider provider) {
        var json = Recipe.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, provider), holder.value()).getOrThrow().getAsJsonObject();
        return RecipeImporter.success(RecipeImporter.baseEntry(holder.id(), TYPE).setData(new Data().document(json)));
    }

    public static final class Data extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            document(JsonParser.parseString("""
                    {"type":"ars_nouveau:caster_tome","name":"光亮","tome_type":"ars_nouveau:caster_tome",
                     "flavour_text":"","sound":{},"color":{"type":"ars_nouveau:constant","r":255,"g":25,"b":180},
                     "spell":["ars_nouveau:glyph_self","ars_nouveau:glyph_light"]}
                    """).getAsJsonObject());
        }

        private JsonArray glyphs() {
            var root = document();
            var spell = root.getAsJsonObject("spellData");
            return spell != null && spell.has("recipe") ? spell.getAsJsonArray("recipe") : root.getAsJsonArray("spell");
        }

        private void glyphs(JsonArray value) {
            document().add("spell", value);
            if (document().has("spellData")) document().getAsJsonObject("spellData").add("recipe", value);
        }

        private JsonObject persistedEffect(String key) {
            var spell = document().getAsJsonObject("spellData");
            if (spell != null && spell.has(key)) return spell.getAsJsonObject(key);
            return document().has(key) ? document().getAsJsonObject(key) : new JsonObject();
        }

        private void effect(String key, JsonObject value) {
            document().add(key, value);
            if (document().has("spellData")) document().getAsJsonObject("spellData").add(key, value);
        }
    }

    public static final class Canvas extends RecipeCanvas<Data> {
        public Canvas(NavigationView navigation, RecipeEntry entry) { super(navigation, entry); }

        @Override public UIElement createCanvas() {
            var json = getData().document();
            var glyphs = getData().glyphs();
            var root = RecipeEditorUi.column().setId("ars_caster_tome_canvas")
                    .layout(layout -> layout.widthPercent(100).maxWidth(267).minWidth(0).gapAll(5).paddingAll(5));
            root.addChild(RecipeEditorUi.row().layout(layout -> layout.gapAll(6)).addChildren(
                    createItemIcon(BuiltInRegistries.ITEM.get(ResourceLocation.parse(tomeType(json))).getDefaultInstance(), SLOT_SIZE),
                    sectionTitle(json.get("name").getAsString())));
            var line = RecipeEditorUi.row().layout(layout -> layout.widthPercent(100).gapAll(3).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP));
            for (int index = 0; index < glyphs.size(); index++) {
                int position = index;
                var id = ResourceLocation.parse(glyphs.get(index).getAsString());
                var glyph = GlyphRegistry.getSpellPart(id);
                var icon = glyph == null || glyph.getGlyph() == null ? null : new ItemStackTexture(glyph.getGlyph());
                var button = RecipeEditorUi.textButton(Component.literal(String.valueOf(index + 1)), icon, event -> selectSlot(SlotSelection.ingredient(position)));
                button.setId("ars_caster_glyph_" + position).style(style -> style.tooltips(glyphName(id)));
                line.addChild(button);
            }
            return root.addChildren(sectionTitle("法术顺序"), line, canvasAction("add_glyph", "添加法术部件", () -> {
                var next = glyphs.deepCopy(); next.add(next.isEmpty() ? CAST.toString() : EFFECT.toString());
                changeGlyphs(next, next.size() - 1);
            }));
        }

        private static String tomeType(JsonObject json) { return json.has("tome_type") ? json.get("tome_type").getAsString() : TYPE.toString(); }

        private static Component glyphName(ResourceLocation id) {
            var glyph = GlyphRegistry.getSpellPart(id);
            return glyph == null ? Component.literal(id.toString()) : Component.translatable(glyph.getLocalizationKey());
        }

        @Override public void load() {}
        @Override public void save() {}

        @Override public boolean buildSelectedProperties(UIElement content) {
            int index = selectedSlotIndex();
            var data = getData();
            var glyphs = data.glyphs();
            if (index < 0 || index >= glyphs.size()) return false;
            var id = ResourceLocation.parse(glyphs.get(index).getAsString());
            var options = GlyphRegistry.getSpellpartMap().values().stream().filter(value -> index == 0 == (value instanceof AbstractCastMethod))
                    .map(AbstractSpellPart::getRegistryName).sorted().toList();
            content.addChild(RecipeSearchComponents.catalog(index == 0 ? "施法方式" : "法术部件", () -> id, value -> {
                var next = glyphs.deepCopy(); next.set(index, new JsonPrimitive(value.toString())); changeGlyphs(next, index);
            }, () -> {}, options, Canvas::glyphName, index == 0 ? CAST : EFFECT));
            if (index > 1) content.addChild(WorkbenchTheme.button("向前移动", () -> swap(glyphs, index, index - 1)));
            if (index > 0 && index + 1 < glyphs.size()) content.addChild(WorkbenchTheme.button("向后移动", () -> swap(glyphs, index, index + 1)));
            if (index > 0) content.addChild(WorkbenchTheme.button("移除此部件", () -> {
                var next = glyphs.deepCopy(); next.remove(index); changeGlyphs(next, -1);
            }));
            return true;
        }

        private void swap(JsonArray glyphs, int from, int to) {
            var next = glyphs.deepCopy();
            next.set(from, next.set(to, next.get(from)));
            changeGlyphs(next, to);
        }

        private void changeGlyphs(JsonArray glyphs, int selection) {
            getData().glyphs(glyphs);
            navigationView.loadCanvas();
            if (selection >= 0) selectSlot(SlotSelection.ingredient(selection));
            else selectRecipe();
        }

        @Override public void buildRecipeProperties(UIElement content) {
            var data = getData();
            var json = data.document();
            var tome = MaterialPicker.<ItemStack>fieldButton(() -> BuiltInRegistries.ITEM.get(ResourceLocation.parse(tomeType(json))).getDescription(),
                    (ui, select) -> MaterialPicker.showItems(ui, stack -> stack.getItem() instanceof CasterTome, select),
                    stack -> {
                        json.addProperty("tome_type", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                        reloadCanvas();
                    });
            content.addChildren(RecipeEditorUi.fieldGroup("载体法典", tome),
                    RecipeEditorUi.fieldGroup("法术名称", RecipeEditorUi.textField(json.get("name").getAsString(), value -> {
                        json.addProperty("name", value);
                        if (json.has("spellData")) json.getAsJsonObject("spellData").addProperty("name", value);
                    })), RecipeEditorUi.fieldGroup("描述", RecipeEditorUi.textField(json.has("flavour_text") ? json.get("flavour_text").getAsString() : "",
                            value -> json.addProperty("flavour_text", value))));
            var color = data.persistedEffect("color");
            if (color.has("id") && !CONSTANT_COLOR.equals(color.get("id").getAsString())) {
                content.addChild(sectionTitle("当前使用原生粒子色彩：" + color.get("id").getAsString()));
            }
            int rgb = color.has("r") ? color.get("r").getAsInt() << 16 | color.get("g").getAsInt() << 8 | color.get("b").getAsInt() : 0xffffff;
            content.addChild(PropertiesView.createRgbColorConfigurator("固定粒子颜色", () -> rgb, value -> {
                var next = new JsonObject();
                next.addProperty("id", CONSTANT_COLOR);
                next.addProperty("r", value >> 16 & 255);
                next.addProperty("g", value >> 8 & 255);
                next.addProperty("b", value & 255);
                data.effect("color", next);
            }));
            soundProperties(content, data);
        }

        private void soundProperties(UIElement content, Data data) {
            var sound = data.persistedEffect("sound");
            var sounds = SpellSoundRegistry.getSpellSounds();
            if (sounds.isEmpty()) return;
            boolean enabled = sound.has("sound");
            content.addChild(switchField("启用法术音效", enabled, value -> {
                if (value) setSound(sound, sounds.getFirst().getId());
                else { sound.remove("sound"); sound.remove("volume"); sound.remove("pitch"); }
                data.effect("sound", sound);
                reloadProperties();
            }));
            if (!enabled) return;
            var current = ResourceLocation.parse(sound.getAsJsonObject("sound").get("id").getAsString());
            content.addChildren(RecipeSearchComponents.catalog("法术音效", () -> current, value -> {
                        setSound(sound, value); data.effect("sound", sound);
                    }, this::reloadProperties, sounds.stream().map(SpellSound::getId).toList(),
                            value -> SpellSoundRegistry.get(value).getSoundName(), sounds.getFirst().getId()),
                    floatField("音量", sound.has("volume") ? sound.get("volume").getAsFloat() : 1, 0, 1,
                            value -> { sound.addProperty("volume", value); data.effect("sound", sound); }),
                    floatField("音调", sound.has("pitch") ? sound.get("pitch").getAsFloat() : 1, 0, 2,
                            value -> { sound.addProperty("pitch", value); data.effect("sound", sound); }));
        }

        private static void setSound(JsonObject sound, ResourceLocation id) {
            var selection = new JsonObject();
            selection.addProperty("id", id.toString());
            sound.add("sound", selection);
        }
    }
}
