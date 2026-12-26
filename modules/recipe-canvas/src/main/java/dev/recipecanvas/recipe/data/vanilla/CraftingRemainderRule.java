package dev.recipecanvas.recipe.data.vanilla;
import dev.recipecanvas.recipe.data.*;
import dev.recipecanvas.project.RecipeModel;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import java.util.*;

@Getter @Setter @Accessors(chain=true)
public class CraftingRemainderRule implements com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable {
    public enum Mode { DEFAULT, RETURN, REPLACE, CONSUME }
    @Persisted private Mode mode=Mode.DEFAULT;
    @Persisted private ItemStack item=ItemStack.EMPTY;
    public boolean isDefault() { return mode==Mode.DEFAULT; }
    public CraftingRemainderRule copy() { return new CraftingRemainderRule().setMode(mode).setItem(item.copy()); }
    public ItemStack apply(ItemStack input) {
        return switch(mode) {
            case DEFAULT -> input.getCraftingRemainingItem();
            case CONSUME -> ItemStack.EMPTY;
            case RETURN -> input.copyWithCount(1);
            case REPLACE -> item.copy();
        };
    }
}
