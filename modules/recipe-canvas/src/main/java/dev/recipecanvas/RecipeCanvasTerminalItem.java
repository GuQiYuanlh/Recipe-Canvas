package dev.recipecanvas;

import dev.recipecanvas.network.WorkbenchMenu;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.level.Level;

public final class RecipeCanvasTerminalItem extends Item {
   public RecipeCanvasTerminalItem() {
      super(new Properties());
   }

   @Override
   public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
      ItemStack stack = player.getItemInHand(hand);
      if (!player.hasPermissions(2)) {
         return InteractionResultHolder.pass(stack);
      } else {
         if (player instanceof ServerPlayer serverPlayer) {
            WorkbenchMenu.open(serverPlayer);
         }

         return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
      }
   }
}
