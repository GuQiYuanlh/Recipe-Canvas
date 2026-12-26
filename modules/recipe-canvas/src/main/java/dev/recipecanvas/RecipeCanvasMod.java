package dev.recipecanvas;

import dev.recipecanvas.server.WorkbenchCommands;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredRegister.Items;
import net.neoforged.fml.ModList;
import net.neoforged.api.distmarker.Dist;
import dev.recipecanvas.network.WorkbenchMenu;

@Mod("recipe_canvas")
public final class RecipeCanvasMod {
   public static final String ID = "recipe_canvas";
   public static final ResourceLocation UI_ID = ResourceLocation.fromNamespaceAndPath(ID, "terminal");
   public static final Items ITEMS = DeferredRegister.createItems("recipe_canvas");
   public static final DeferredItem<RecipeCanvasTerminalItem> TERMINAL = ITEMS.register("terminal", RecipeCanvasTerminalItem::new);

   public RecipeCanvasMod(IEventBus bus, Dist dist) {
      ITEMS.register(bus);
      dev.recipecanvas.recipe.RecipeRuntime.register(bus);
      WorkbenchMenu.register(dist);
      if (dist == Dist.CLIENT) dev.recipecanvas.client.WorkbenchResourceReload.register(bus);
      if (isMmcrLoaded()) new dev.recipecanvas.mmcr.MachineIntegration(bus);
      NeoForge.EVENT_BUS.addListener(WorkbenchCommands::register);
   }

   public static boolean isJeiLoaded() {
      return ModList.get().isLoaded("jei");
   }

   public static boolean isResearchLoaded() {
      return ModList.get().isLoaded("molecularmanipulator");
   }

   public static boolean isResearchType(ResourceLocation type) {
      return type != null && type.getNamespace().equals("molecularmanipulator") && isResearchLoaded()
            && dev.recipecanvas.recipe.gui.editor.RecipeResearchCatalog.supports(type);
   }

   public static boolean isMmcrLoaded() {
      return ModList.get().isLoaded("mmcr");
   }
}
