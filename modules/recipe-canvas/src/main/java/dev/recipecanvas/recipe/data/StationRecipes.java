package dev.recipecanvas.recipe.data;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.google.gson.*;
import dev.recipecanvas.project.RecipeModel;
import dev.recipecanvas.recipe.compat.omnisequence.canvas.OmniSequenceResearchReference;
import dev.recipecanvas.recipe.compat.omnisequence.data.OmniSequenceRecipeData;
import dev.recipecanvas.recipe.gui.canvas.StationCanvas;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Editors backed by the installed serializers. No machine implementation is bundled. */
public final class StationRecipes {
    private StationRecipes() {}
    private static final Map<ResourceLocation,RecipeEditorType> available=new LinkedHashMap<>();
    static void install() {
        try(var input=StationRecipes.class.getResourceAsStream("/recipe_canvas/stations.tsv");
            var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(input),StandardCharsets.UTF_8))) {
            for(String row;(row=reader.readLine())!=null;) {
                var fields=row.split("\t");
                var key=ResourceLocation.parse(fields[0]);
                if(!ModList.get().isLoaded(key.getNamespace())) continue;
                var category=ResourceLocation.parse(fields[1]);
                var codec=fields[2].isEmpty()?key:ResourceLocation.parse(fields[2]);
                boolean research=category.toString().equals("molecularmanipulator:matter_research");
                var label=switch(key.toString()) {
                    case "minecraft:blasting" -> "高炉冶炼";
                    case "minecraft:smelting" -> "熔炉烧炼";
                    case "minecraft:smoking" -> "烟熏";
                    case "minecraft:campfire_cooking" -> "营火烹饪";
                    case "minecraft:stonecutting" -> "切石";
                    case "recipe_canvas:anvil" -> "铁砧加工";
                    case "recipe_canvas:brewing" -> "酿造";
                    case "molecularmanipulator:matter_research" -> "物质研究";
                    case "molecularmanipulator:star_research" -> "星辰研究";
                    case "molecularmanipulator:matter_machine_import" -> "机器研究";
                    case "molecularmanipulator:matter_fabrication" -> "物质制造";
                    default -> "";
                };
                RecipeEditorTypes.station(RecipeEditorCategory.of(category,label,key.getNamespace(),key));
                RecipeEditorTypes.serializer(key,codec);
                var type=research?RecipeEditorType.of(key,category,label,OmniSequenceRecipeData.class,OmniSequenceResearchReference.class):
                    fields[3].equals("1")?RecipeEditorType.of(key,category,label,Document.class,StationCanvas.class):
                        RecipeEditorType.fromSource(key,category,label,Document.class,StationCanvas.class);
                RecipeEditorTypes.bind(type);
                available.putIfAbsent(codec,type);
            }
        } catch(IOException error) { throw new UncheckedIOException(error); }
    }
    public static RecipeEditorType find(ResourceLocation codec,JsonObject source) {
        if(codec.toString().equals("mekanism:rotary") && source.has("fluid_input")!=source.has("chemical_input")) {
            var key=codec.withPath(source.has("chemical_input")?"condensentrating":"decondensentrating");
            return RecipeEditorTypes.get(key).orElse(available.get(codec));
        }
        return available.get(codec);
    }

    public static final class Document extends NativeRecipeData {
        @Override public void applyDefaultData(ResourceLocation type) {
            var codec=RecipeEditorTypes.serializerId(type);
            var json=new JsonObject();
            json.addProperty("type",codec.toString());
            switch(codec.toString()) {
                case "minecraft:stonecutting","minecraft:blasting","minecraft:smoking","minecraft:campfire_cooking","minecraft:smelting" -> {
                    boolean stone=type.getPath().equals("stonecutting");
                    boolean food=type.getPath().equals("smoking") || type.getPath().equals("campfire_cooking");
                    boolean ore=type.getPath().equals("blasting");
                    var input=new JsonObject(); var output=new JsonObject();
                    input.addProperty("item","minecraft:"+(stone?"stone":food?"beef":ore?"raw_iron":"sand"));
                    output.addProperty("id","minecraft:"+(stone?"stone_bricks":food?"cooked_beef":ore?"iron_ingot":"glass"));
                    json.add("ingredient",input);
                    json.add("result",output);
                    if(!stone) {
                        json.addProperty("experience",0.1);
                        json.addProperty("cookingtime",type.getPath().equals("campfire_cooking")?600:ore || food?100:200);
                    }
                }
                case "recipe_canvas:anvil","recipe_canvas:brewing" -> {
                    boolean anvil=type.getPath().equals("anvil");
                    json.add("base",JsonParser.parseString(anvil?"{\"item\":\"minecraft:iron_ingot\"}":"{\"item\":\"minecraft:glass_bottle\"}"));
                    json.add("addition",JsonParser.parseString("{\"item\":\"minecraft:redstone\"}"));
                    json.add("result",JsonParser.parseString("{\"id\":\"minecraft:redstone_torch\"}"));
                    if(anvil) json.addProperty("levels",1);
                }
                default -> throw new IllegalArgumentException("请从已验证的配方模板创建");
            }
            document(json);
        }
        public void describe(ResourceLocation key,ResourceLocation id,RecipeModel.Builder model) {
            dev.recipecanvas.recipe.compat.MachineRecipeFields.describeAll(document(), model);
        }
    }
}
