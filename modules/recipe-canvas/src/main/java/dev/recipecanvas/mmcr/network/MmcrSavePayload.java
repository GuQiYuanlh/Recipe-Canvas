package dev.recipecanvas.mmcr.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

public record MmcrSavePayload(String machineId, String json, String action, long requestId) implements CustomPacketPayload {
   public static final Type<MmcrSavePayload> TYPE = new Type(ResourceLocation.fromNamespaceAndPath("recipe_canvas", "save_section"));
   public static final StreamCodec<RegistryFriendlyByteBuf, MmcrSavePayload> CODEC = StreamCodec.of(
      (buffer, payload) -> {
         buffer.writeUtf(payload.machineId, 256);
         buffer.writeUtf(payload.json, 4194304);
         buffer.writeUtf(payload.action, 32);
         buffer.writeLong(payload.requestId);
      },
      buffer -> new MmcrSavePayload(
            buffer.readUtf(256), buffer.readUtf(4194304), buffer.readUtf(32), buffer.readLong()
         )
   );

   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
