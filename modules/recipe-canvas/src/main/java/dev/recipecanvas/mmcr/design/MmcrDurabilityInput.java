package dev.recipecanvas.mmcr.design;

import cn.howxu.mmcr.api.capability.MachineCapability;
import cn.howxu.mmcr.api.capability.facet.ItemHandlerFacet;
import cn.howxu.mmcr.api.capability.plan.CapabilityResult;
import cn.howxu.mmcr.api.capability.plan.NativeCapabilityOperation;
import cn.howxu.mmcr.api.capability.plan.PlanningContext;
import cn.howxu.mmcr.api.capability.plan.PlanningReservations;
import cn.howxu.mmcr.api.capability.plan.RequirementPlan;
import cn.howxu.mmcr.api.capability.status.BuiltinFailureReasons;
import cn.howxu.mmcr.api.recipe.modifier.RecipeModifier.IOType;
import cn.howxu.mmcr.api.recipe.requirement.ItemRequirement;
import cn.howxu.mmcr.api.recipe.requirement.MachineRequirement;
import cn.howxu.mmcr.api.recipe.requirement.RequirementExecutionPolicy;
import cn.howxu.mmcr.api.recipe.requirement.RequirementHandler;
import cn.howxu.mmcr.api.recipe.requirement.RequirementHandlerRegistry;
import cn.howxu.mmcr.api.recipe.requirement.RequirementHandlerSupport;
import cn.howxu.mmcr.api.recipe.requirement.RequirementType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** An MMCR start payment measured in remaining tool durability. */
public record MmcrDurabilityInput(Ingredient item, int durability, List<String> tags) implements MachineRequirement {
    public static final String KIND = "item_durability";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("recipe_canvas", KIND);
    private static final RequirementType<MmcrDurabilityInput> TYPE = new RequirementType.Definition<>(ID,
            RecordCodecBuilder.mapCodec(builder -> builder.group(
                    ResourceLocation.CODEC.fieldOf("type").forGetter(input -> ID),
                    Ingredient.CODEC_NONEMPTY.fieldOf("item").forGetter(MmcrDurabilityInput::item),
                    Codec.intRange(1, Integer.MAX_VALUE).fieldOf("durability").forGetter(MmcrDurabilityInput::durability),
                    MachineRequirement.TAGS_CODEC.optionalFieldOf("tags", List.of()).forGetter(MmcrDurabilityInput::tags)
            ).apply(builder, (type, item, durability, tags) -> new MmcrDurabilityInput(item, durability, tags))), new Handler()) {
        @Override
        public Set<ResourceLocation> capabilityIds() {
            return ItemRequirement.TYPE.capabilityIds();
        }
    };

    public MmcrDurabilityInput {
        tags = List.copyOf(tags);
    }

    public static void register() { RequirementHandlerRegistry.register(TYPE); }

    @Override public RequirementType<MmcrDurabilityInput> type() { return TYPE; }
    @Override public IOType io() { return IOType.INPUT; }

    @Override
    public MachineRequirement asRetainedInput() {
        return new ItemRequirement(IOType.INPUT, item, 1, ItemStack.EMPTY, tags).asRetainedInput();
    }

    private record Tool(IItemHandlerModifiable inventory, int slot, ItemStack stack, int available) {}
    private record Payment(Tool tool, int damage) {}

    private static final class Handler implements RequirementHandler<MmcrDurabilityInput> {
        @Override
        public RequirementExecutionPolicy execution(MmcrDurabilityInput input) {
            return RequirementExecutionPolicy.START_MATERIAL;
        }

        @Override
        public RequirementPlan plan(MmcrDurabilityInput input, List<MachineCapability> capabilities, PlanningContext context) {
            var tools = new ArrayList<Tool>();
            Set<IItemHandlerModifiable> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            long parallel = 0;
            for (var capability : capabilities) {
                if (!capability.directions().supports(cn.howxu.mmcr.util.IOType.INPUT)) continue;
                var facet = capability.facet(ItemHandlerFacet.class).orElse(null);
                if (facet == null || !(facet.itemHandler() instanceof IItemHandlerModifiable inventory) || !visited.add(inventory)) continue;
                for (int slot = 0; slot < inventory.getSlots(); slot++) {
                    ItemStack stack = context.reservations().item(inventory, slot);
                    if (context.reservations().itemAmount(inventory, slot) != 1 || !matches(input, stack)) continue;
                    int uses = (stack.getMaxDamage() - stack.getDamageValue()) / input.durability();
                    tools.add(new Tool(inventory, slot, stack.copy(), uses));
                    parallel += uses;
                }
            }
            var missing = RequirementHandlerSupport.blocked(input, context, BuiltinFailureReasons.MISSING_INPUT);
            if (parallel == 0) return new RequirementPlan(context.requirementIndex(), 0, List.of(), missing);
            RequirementPlan.OperationFactory payDurability = (amount, reservations) -> {
                var payments = new ArrayList<Payment>();
                for (var tool : tools) {
                    if (amount == 0) break;
                    if (!reserve(tool, reservations)) continue;
                    int uses = (int) Math.min(amount, tool.available());
                    payments.add(new Payment(tool, uses * input.durability()));
                    amount -= uses;
                }
                if (amount != 0) return new RequirementPlan.OperationPlan(List.of(), missing);
                NativeCapabilityOperation damageTools = () -> {
                    for (var payment : payments) {
                        Tool tool = payment.tool();
                        ItemStack actual = tool.inventory().getStackInSlot(tool.slot());
                        if (actual.getCount() != 1 || !ItemStack.isSameItemSameComponents(actual, tool.stack())) {
                            return CapabilityResult.failure(missing);
                        }
                    }
                    for (var payment : payments) {
                        Tool tool = payment.tool();
                        ItemStack damaged = tool.stack().copy();
                        int damage = damaged.getDamageValue() + payment.damage();
                        damaged.setDamageValue(damage);
                        tool.inventory().setStackInSlot(tool.slot(), damage == damaged.getMaxDamage() ? ItemStack.EMPTY : damaged);
                    }
                    return CapabilityResult.successful();
                };
                return new RequirementPlan.OperationPlan(List.of(damageTools), null);
            };
            return RequirementHandlerSupport.deferredPlan(context, Math.min(parallel, context.requestedParallelism()), payDurability,
                    RequirementHandlerSupport.reservationFactory(payDurability));
        }

        private static boolean reserve(Tool tool, PlanningReservations reservations) {
            // Claim the whole slot so another input in the same plan cannot spend the tool.
            return reservations.reserveItemExtract(tool.inventory(), tool.slot(), tool.stack(), 1);
        }

        private static boolean matches(MmcrDurabilityInput input, ItemStack stack) {
            return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() >= input.durability()
                    && input.item().test(stack);
        }

        @Override
        public List<ResourceWakeup> resourceWakeups(MmcrDurabilityInput input) {
            return List.of(new ResourceWakeup(Set.of(BuiltinFailureReasons.MISSING_INPUT.id()), WakeupReason.INPUT_AVAILABLE,
                    value -> value instanceof ItemStack stack && matches(input, stack)));
        }
    }
}
