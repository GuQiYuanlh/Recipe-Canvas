package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.recipe.MachineRecipe;
import cn.howxu.mmcr.api.recipe.MachineRecipeJson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup.Provider;

public final class MmcrDesignService {
   private MmcrDesignService() {}
   public static JsonObject recipeJson(MachineRecipe recipe, Provider lookup) {
      JsonObject json = ((JsonElement)MachineRecipe.CODEC.codec().encodeStart(lookup.createSerializationContext(JsonOps.INSTANCE), recipe).getOrThrow())
         .getAsJsonObject();
      json.addProperty("type", MachineRecipeJson.TYPE.toString());
      return json;
   }

}
