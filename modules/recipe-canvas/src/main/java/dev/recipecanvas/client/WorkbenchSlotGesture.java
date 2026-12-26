package dev.recipecanvas.client;

public final class WorkbenchSlotGesture<T> {
    private T previous;
    private long previousTime;

    public boolean shouldPick(T slot, boolean empty, boolean replaceable) {
        long now = net.minecraft.Util.getMillis();
        boolean pick = replaceable && (empty || slot.equals(previous) && now - previousTime <= 300);
        previous = pick ? null : slot;
        previousTime = now;
        return pick;
    }
}
