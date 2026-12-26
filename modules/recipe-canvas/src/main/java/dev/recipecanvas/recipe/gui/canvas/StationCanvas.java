package dev.recipecanvas.recipe.gui.canvas;

import com.google.gson.*;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.mojang.serialization.JsonOps;
import dev.recipecanvas.client.WorkbenchDataForm;
import dev.recipecanvas.files.RecipeComponentJson;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.recipe.gui.editor.RecipeEditorUi;
import dev.recipecanvas.recipe.gui.views.NavigationView;
import dev.recipecanvas.recipe.runtime.importer.RecipeImporter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.fluids.FluidStack;
import java.util.*;

public final class StationCanvas extends FluidRecipeCanvas<StationRecipes.Document> {
    private final RegistryOps<JsonElement> ops=RegistryOps.create(JsonOps.INSTANCE,Platform.getFrozenRegistry());
    private final List<Cell> cells=new ArrayList<>();
    private enum Kind { MATERIAL, PRODUCT, FLUID, LIQUID, CHEMICAL }
    private record Cell(JsonObject value,Kind kind,int index,String label,boolean output) {}
    private final Map<Kind,Integer> counts=new EnumMap<>(Kind.class);
    public StationCanvas(NavigationView session,RecipeEntry row) { super(session,row); }
    private void scan(String label,JsonElement value,boolean output,boolean fluid,boolean chemical) {
        if(value.isJsonArray()) {
            for(var child:value.getAsJsonArray()) scan(label,child,output,fluid,chemical);
        } else if(value instanceof JsonObject object) {
            if(object.has("components") && !object.has("id") || object.has("neoforge:ingredient_type")) return;
            var id=object.get("id");
            ResourceLocation key=id instanceof JsonPrimitive?ResourceLocation.tryParse(id.getAsString()):null;
            boolean tag=object.has("tag") && object.get("tag").isJsonPrimitive();
            Kind kind=null;
            if(chemical && (object.has("chemical") && object.get("chemical").isJsonPrimitive() || key!=null || tag)) kind=Kind.CHEMICAL;
            else if(object.has("fluid") && object.get("fluid").isJsonPrimitive() || tag && fluid || key!=null && fluid && BuiltInRegistries.FLUID.containsKey(key))
                kind=output?Kind.LIQUID:Kind.FLUID;
            else if(key!=null && BuiltInRegistries.ITEM.containsKey(key)) kind=Kind.PRODUCT;
            else if(tag || object.has("item") && object.get("item").isJsonPrimitive()) kind=Kind.MATERIAL;
            if(kind!=null) {
                int position=counts.getOrDefault(kind,0);
                if(position>=32) return;
                counts.put(kind,position+1);
                cells.add(new Cell(object,kind,position,label,output));
            } else {
                for(var pair:object.entrySet()) {
                    var name=pair.getKey().toLowerCase(Locale.ROOT);
                    if(Set.of("components","conditions","neoforge:conditions","nbt","research","data").contains(name)) continue;
                    scan(label.isEmpty()?pair.getKey():label,pair.getValue(),output||name.contains("result")||name.contains("output"),
                            fluid||name.contains("fluid"),chemical||name.contains("chemical")||pair.getValue() instanceof JsonObject node && node.has("chemical"));
                }
            }
        }
    }
    public UIElement createCanvas() {
        counts.clear();
        cells.clear();
        var document = getData().document();
        var layout = getEntry().model().fields();
        for (var pair : document.entrySet()) {
            String name = pair.getKey();
            if (Set.of("components", "conditions", "neoforge:conditions", "nbt", "research", "data").contains(name)) continue;
            var field = layout.get(name);
            if (field == null) continue;
            scan(name, pair.getValue(), field.role() == dev.recipecanvas.project.RecipeModel.Role.OUTPUT,
                    field.resource() == dev.recipecanvas.project.RecipeModel.Resource.FLUID,
                    field.resource() == dev.recipecanvas.project.RecipeModel.Resource.CHEMICAL);
        }
        var inputs=column(); var outputs=column();
        var board=RecipeEditorUi.row().layout(style->style.gapAll(6).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
        for(var cell:cells) {
            int i=cell.index();
            UIElement control=switch(cell.kind()) {
                case MATERIAL -> createIngredientSlot(i,SLOT_SIZE);
                case PRODUCT -> createOutputSlot(i,OUTPUT_SLOT_SIZE);
                case FLUID -> createFluidInputSlot(i);
                case LIQUID -> createFluidOutputSlot(i);
                case CHEMICAL -> canvasForm("chemical_"+i,chemicalLabel(cell.value()),panel->chemicalEditor(panel,cell.value()));
            };
            var output=cell.output();
            var field = layout.get(cell.label());
            String unit = field.unit().isEmpty() ? "" : " · " + field.unit() + (field.perTick() ? "/tick" : "");
            tooltip(control,Component.literal(WorkbenchDataForm.caption(cell.label()) + unit));
            (output?outputs:inputs).addChild(control);
        }
        var root=RecipeEditorUi.column().layout(box->box.gapAll(8).alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));

        if(!cells.isEmpty()) root.addChild(board.addChildren(inputs,sectionTitle("→").layout(shape->shape.width(12).flexShrink(0)),outputs));
        root.addChild(canvasForm("station_fields","配方参数",this::buildRecipeProperties));
        return root;
    }
    private static UIElement column() {
        return RecipeEditorUi.row().layout(style->style.width(78).gapAll(4).flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP)
                .justifyContent(dev.vfyjxf.taffy.style.AlignContent.CENTER));
    }
    private static String chemicalLabel(JsonObject node) {
        String key=node.has("chemical")?"chemical":node.has("tag")?"tag":"id";
        return node.get(key).getAsString().replaceFirst("^[^:]+:","").replace('_',' ');
    }
    private void chemicalEditor(UIElement panel,JsonObject node) {
        panel.addChild(new WorkbenchDataForm(node,edited->edited.getAsJsonObject().entrySet().forEach(pair->node.add(pair.getKey(),pair.getValue()))));
    }
    public void load() {
        for(var cell:cells) {
            int index=cell.index();
            var data=cell.value();
            switch(cell.kind()) {
                case MATERIAL -> setVisualIngredient(index,ingredient(data));
                case PRODUCT -> setVisualOutput(index,stack(data));
                case FLUID -> setVisualFluidInput(index,liquid(data));
                case LIQUID -> setVisualFluidOutput(index,liquid(data).getFluid());
                default -> {}
            }
        }
    }
    private static int count(JsonObject node,String field) { return node.has(field) && node.get(field).isJsonPrimitive()?node.get(field).getAsInt():1; }
    private RecipeIngredient ingredient(JsonObject node) {
        if(!node.has("tag") && !node.has("item")) return RecipeIngredient.empty();
        var key=ResourceLocation.tryParse(node.get(node.has("tag")?"tag":"item").getAsString());
        if(key==null) return RecipeIngredient.empty();
        return (node.has("tag")?RecipeIngredient.tag(key):RecipeIngredient.item(BuiltInRegistries.ITEM.get(key))).setCount(count(node,"count"));
    }
    private ItemStack stack(JsonObject node) { return ItemStack.CODEC.parse(ops,node).result().orElse(ItemStack.EMPTY); }
    private FluidIngredientData liquid(JsonObject node) {
        var name=node.has("tag")?"tag":node.has("fluid")?"fluid":"id";
        if(!node.has(name)) return FluidIngredientData.empty();
        var key=ResourceLocation.parse(node.get(name).getAsString());
        int amount=count(node,"amount");
        return name.equals("tag")?FluidIngredientData.tag(key).setAmount(amount):
            FluidIngredientData.fluid(new FluidStack(BuiltInRegistries.FLUID.get(key),amount));
    }
    @Override public boolean ingredientHasCount(int index) {
        return cells.stream().anyMatch(c->c.index()==index && c.kind()==Kind.MATERIAL && c.value().has("count"));
    }
    public void save() {
        for(var cell:cells) {
            var node=cell.value(); int i=cell.index();
            switch(cell.kind()) {
                case MATERIAL -> {
                    var edited=getVisualIngredient(i);
                    if(RecipeImporter.ingredientKey(edited).equals(RecipeImporter.ingredientKey(ingredient(node)))) continue;
                    node.remove("item");node.remove("tag");
                    if(!edited.isEmpty()) {
                        var value=Ingredient.CODEC_NONEMPTY.encodeStart(ops,edited.compile()).getOrThrow();
                        if(!value.isJsonObject()) throw new IllegalArgumentException("此处仅支持单个物品或标签");
                        value.getAsJsonObject().entrySet().forEach(pair->node.add(pair.getKey(),pair.getValue()));
                        if(node.has("count")) node.addProperty("count",edited.getCount());
                    }
                }
                case PRODUCT -> {
                    var edited=getVisualOutput(i).getItem();
                    if(ItemStack.matches(edited,stack(node))) continue;
                    node.remove("id");node.remove("components");node.remove("count");
                    if(!edited.isEmpty()) RecipeComponentJson.encode(ItemStack.CODEC,ops,edited).getAsJsonObject().entrySet()
                        .forEach(pair->node.add(pair.getKey(),pair.getValue()));
                }
                case FLUID, LIQUID -> {
                    var edited=cell.kind()==Kind.FLUID?getVisualFluidInput(i):FluidIngredientData.fluid(getVisualFluidOutput(i));
                    var previous=liquid(node);
                    if(previous.getKind()==edited.getKind() && previous.getAmount()==edited.getAmount() &&
                            previous.getTag().equals(edited.getTag()) && FluidStack.matches(previous.getFluid(),edited.getFluid())) continue;
                    String name=node.has("fluid")?"fluid":"id";
                    node.remove("tag");node.remove(name);
                    if(edited.getKind()==FluidIngredientKind.TAG) node.addProperty("tag",edited.getTag().toString());
                    else if(!edited.isEmpty()) node.addProperty(name,BuiltInRegistries.FLUID.getKey(edited.getFluid().getFluid()).toString());
                    node.addProperty("amount",edited.getAmount());
                }
                default -> {}
            }
        }
    }
    @Override public void buildRecipeProperties(UIElement panel) {
        var edit=getData().document().deepCopy(); edit.remove("type");
        panel.addChild(new WorkbenchDataForm(edit,value->{
            var next=value.getAsJsonObject().deepCopy();
            next.add("type",getData().document().get("type"));
            getData().document(next);
        }));
    }
}
