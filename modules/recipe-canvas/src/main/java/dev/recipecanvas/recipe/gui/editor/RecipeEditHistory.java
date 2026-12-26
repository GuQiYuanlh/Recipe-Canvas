package dev.recipecanvas.recipe.gui.editor;

import net.minecraft.nbt.CompoundTag;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Supplier;

/** One state per committed edit. A focused field owns a short run of keystrokes. */
final class RecipeEditHistory {
    record Snapshot(CompoundTag data, List<String> savedKeys, int selection) {}
    private final ArrayDeque<Snapshot> undo = new ArrayDeque<>();
    private final Supplier<Snapshot> snapshot;
    private Snapshot current;
    private long revision;
    private Object field, lastField;
    private boolean pending;
    private long lastInput;
    private int idleTicks, interval = 20;

    RecipeEditHistory(Supplier<Snapshot> snapshot) { this.snapshot = snapshot; }
    long revision() { return revision; }
    int size() { return undo.size(); }
    Snapshot current() { return current; }

    void reset(Snapshot state) {
        undo.clear();
        current = state;
        clearPending();
        revision++;
    }

    private void clearPending() {
        field = lastField = null;
        pending = false;
        interval = 20;
        idleTicks = 0;
    }

    void select(int index) {
        if (current != null && index != current.selection())
            current = new Snapshot(current.data(), current.savedKeys(), index);
    }

    void input(Object group, long now) {
        boolean expired = now - lastInput > 1_000_000_000L;
        if (pending && field != null && (expired || field != group)) capture();
        if (expired || group == null || group != lastField) lastField = null;
        lastInput = now;
        pending = true;
        field = group;
        interval = 20;
        idleTicks = 0;
    }

    void finish() {
        if (pending) capture();
        lastField = null;
    }

    void observe() {
        if (++idleTicks < (pending ? field == null ? 1 : 3 : interval)) return;
        boolean fallback = !pending;
        long before = revision;
        capture();
        if (fallback && revision == before) interval = Math.min(100, interval * 2);
    }

    void capture() {
        var group = pending ? field : null;
        var next = snapshot.get();
        pending = false;
        field = null;
        idleTicks = 0;
        if (current != null && current.data().equals(next.data())) {
            select(next.selection());
            return;
        }
        if (current != null && (group == null || group != lastField)) {
            if (undo.size() == 32) undo.removeFirst();
            undo.addLast(current);
        }
        lastField = group;
        interval = 20;
        current = next;
        revision++;
    }

    void slot() {
        field = lastField = null;
        capture();
    }

    Snapshot undo() {
        if (undo.isEmpty()) return null;
        current = undo.removeLast();
        clearPending();
        revision++;
        return current;
    }
}
