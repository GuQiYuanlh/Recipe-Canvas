package dev.recipecanvas.mmcr.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;

public record MmcrResultPayload(boolean success, String message, String design, long requestId) implements CustomPacketPayload {
   public static final Type<MmcrResultPayload> TYPE = new Type(ResourceLocation.fromNamespaceAndPath("recipe_canvas", "save_result"));
   public static final StreamCodec<RegistryFriendlyByteBuf, MmcrResultPayload> CODEC = StreamCodec.of((buffer, payload) -> {
      buffer.writeBoolean(payload.success);
      buffer.writeUtf(payload.message, 4096);
      buffer.writeUtf(payload.design, 4194304);
      buffer.writeLong(payload.requestId);
   }, buffer -> new MmcrResultPayload(buffer.readBoolean(), buffer.readUtf(4096), buffer.readUtf(4194304), buffer.readLong()));

   public MmcrResultPayload(boolean success, String message, String design) {
      this(success, message, design, 0L);
   }

   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
