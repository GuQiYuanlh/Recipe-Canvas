package dev.recipecanvas.recipe.compat.omnisequence.data;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.project.*;
import dev.recipecanvas.recipe.compat.omnisequence.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import com.google.gson.*;

public final class OmniSequenceRecipeData implements RecipeBody {
    public static final String STAR_RESEARCH_FAMILY="molecularmanipulator/star";
    @com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted private String document="{}";
    public String getRecipeJson(){ return document; }
    public OmniSequenceRecipeData setRecipeJson(String json) { document=json; return this; }
    public void applyDefaultData(ResourceLocation type) {
        var json=new JsonObject(); json.addProperty("type",type.toString());
        var research=new JsonObject();
        research.addProperty("title","新研究");
        var costs=new JsonArray();
        costs.add(OmniSequenceRecipeFactory.defaultCost());
        research.add("ingredients",costs);
        if(type.getPath().equals("matter_machine_import")) json.add("research",research);
        else research.entrySet().forEach(pair->json.add(pair.getKey(),pair.getValue()));
        document=json.toString();
    }
    public void describe(ResourceLocation type,ResourceLocation id,RecipeModel.Builder builder) {
        boolean star=type.getPath().equals("star_research");
        boolean machine=type.getPath().equals("matter_machine_import");
        var data=JsonParser.parseString(document).getAsJsonObject();
        if(machine) data=data.getAsJsonObject("research");
        if(data!=null) builder.research(ResearchGraph.Node.read(star?STAR_RESEARCH_FAMILY:OmniSequenceRecipeEditorTypes.MOD_ID,
            machine?"<import:"+id+">":id.toString(),data,"prerequisites",star?null:"prerequisite_levels",star?null:"unlocks"));
        builder.item("ingredients",RecipeModel.Role.INPUT,RecipeModel.Slots.COMPACT);
    }
    public boolean supportsResearch(ResourceLocation type) { return true; }
    public Recipe<?> compile(ResourceLocation type) { return OmniSequenceRecipeFactory.compile(type,document); }
}
