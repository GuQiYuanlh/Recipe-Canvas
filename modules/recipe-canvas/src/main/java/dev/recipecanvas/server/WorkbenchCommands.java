package dev.recipecanvas.server;


import dev.recipecanvas.network.WorkbenchMenu;
import dev.recipecanvas.kubejs.WorkbenchReload;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class WorkbenchCommands {
   private WorkbenchCommands() {
   }

   public static void register(RegisterCommandsEvent event) {
      event.getDispatcher().register(Commands.literal("recipecanvas").requires(source -> source.hasPermission(2))
         .then(Commands.literal("reload").executes(context -> reloadRecipes(context.getSource())))
         .then(Commands.literal("exportIndustry").executes(context -> IndustryExport.write(context.getSource())))
         .executes(context -> {
            var player = context.getSource().getPlayer();
            return player != null && WorkbenchMenu.open(player) ? 1 : 0;
         }));
   }

   private static int reloadRecipes(CommandSourceStack source) {
      var server = source.getServer();
      if (!server.isSingleplayer()) {
         source.sendFailure(Component.literal("工作台写入与重载仅限本地单人世界"));
         return 0;
      }
      source.sendSuccess(() -> Component.literal("正在重载 KubeJS 配方与数据包；保存文件不会自动重载"), false);
      WorkbenchReload.reload(server).whenComplete((ignored, error) -> server.execute(() -> {
         if (error != null) {
            source.sendFailure(Component.literal("KubeJS 重载失败，请查看 kubejs 日志：" + error.getMessage()));
            return;
         }

         source.sendSuccess(() -> Component.literal("KubeJS 配方与数据包重载完成"), false);
      }));
      return 1;
   }
}
