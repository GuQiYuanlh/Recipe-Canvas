package dev.recipecanvas.mmcr;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.recipecanvas.mmcr.network.MmcrNetwork;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class MachineIntegration {
   public static final String ID = "recipe_canvas";
   public MachineIntegration(IEventBus bus) {
      bus.addListener(MmcrNetwork::register);
      dev.recipecanvas.mmcr.design.MmcrDurabilityInput.register();
      NeoForge.EVENT_BUS.addListener(MachineIntegration::registerCommands);
   }

   public static void registerCommands(RegisterCommandsEvent event) {
      CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
      dispatcher.register(
         (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("recipecanvas").requires(source -> source.hasPermission(2)))
            .then(Commands.literal("machines").executes(context -> {
               ServerPlayer player = ((CommandSourceStack)context.getSource()).getPlayer();
               if (player == null) {
                  return 0;
               } else {
                  return dev.recipecanvas.network.WorkbenchMenu.openMachines(player) ? 1 : 0;
               }
            }))
      );
   }
}
