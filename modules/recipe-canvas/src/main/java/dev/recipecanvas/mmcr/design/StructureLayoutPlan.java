package dev.recipecanvas.mmcr.design;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Transform a single static stage. A layer is Z, a row is Y and a column is X. */
public final class StructureLayoutPlan {
    public enum Action { RIGHT, LEFT, MIRROR_X, MIRROR_Z, RESIZE }
    private final JsonObject before, after;
    private final int stage;
    private final List<String> details = new ArrayList<>();
    private int count;
    private final String controller;

    public static StructureLayoutPlan turn(MmcrStructureDocument source, int stage, Action action) {
        if (action == Action.RESIZE) throw new IllegalArgumentException("请指定新尺寸");
        var size = source.size(stage);
        boolean swap = action == Action.RIGHT || action == Action.LEFT;
        return new StructureLayoutPlan(source, stage, action, swap ? size[2] : size[0], size[1], swap ? size[0] : size[2]);
    }

    public static StructureLayoutPlan resize(MmcrStructureDocument source, int stage, int w, int h, int d) {
        return new StructureLayoutPlan(source, stage, Action.RESIZE, w, h, d);
    }

    private StructureLayoutPlan(MmcrStructureDocument source, int stage, Action action, int w, int h, int d) {
        MmcrStructureDocument.dimensions(w, h, d);
        this.stage = stage;
        before = source.data();
        after = before.deepCopy();
        var original = source.stage(stage);
        if (action != Action.RESIZE && (hasDynamic(before) || hasDynamic(original)))
            throw new IllegalArgumentException("当前阶段含动态模板，无法安全变换坐标");
        var size = source.size(stage);
        var anchor = source.anchor(stage);
        var target = after.getAsJsonArray("stages").get(stage).getAsJsonObject();
        var layers = new JsonArray();
        char[] grid = new char[w * h * d];
        Arrays.fill(grid, ' ');
        for (int z = 0; z < size[2]; z++) {
            var rows = original.getAsJsonArray("layers").get(z).getAsJsonArray();
            for (int y = 0; y < size[1]; y++) {
                String row = rows.get(y).getAsString();
                for (int x = 0; x < size[0]; x++) {
                    char key = row.charAt(x);
                    if (key == ' ') continue;
                    int nx = switch (action) {
                        case RIGHT -> w - 1 - z;
                        case LEFT -> z;
                        case MIRROR_X -> w - 1 - x;
                        default -> x;
                    };
                    int nz = switch (action) {
                        case RIGHT -> x;
                        case LEFT -> d - 1 - x;
                        case MIRROR_Z -> d - 1 - z;
                        default -> z;
                    };
                    boolean removed = nx >= w || y >= h || nz >= d;
                    if (removed && x == anchor[0] && y == anchor[1] && z == anchor[2])
                        throw new IllegalArgumentException("不能裁去控制器，请先移动控制器");
                    if (!removed) grid[(nz * h + y) * w + nx] = key;
                    if (removed || x != nx || z != nz) {
                        count++;
                        if (removed || details.size() < 64)
                            details.add("[" + key + "] " + point(x, y, z) + " → " + (removed ? "移除" : point(nx, y, nz)));
                    }
                }
            }
        }
        for (int z = 0; z < d; z++) {
            var rows = new JsonArray();
            for (int y = 0; y < h; y++) rows.add(new String(grid, (z * h + y) * w, w));
            layers.add(rows);
        }
        target.add("layers", layers);
        controller = Arrays.toString(anchor) + " → " + Arrays.toString(MmcrStructureSource.anchor(target));
        MmcrStructureDocument.validate(after);
    }

    private static boolean hasDynamic(JsonObject node) {
        return node.has("dynamicPatterns") && !node.getAsJsonArray("dynamicPatterns").isEmpty();
    }
    private static String point(int x, int y, int z) { return "(" + x + ", " + y + ", " + z + ")"; }
    public int count() { return count; }
    public String controller() { return controller; }
    public List<String> details() { return java.util.Collections.unmodifiableList(details); }
    public boolean changed() { return !before.equals(after); }
    public void apply(MmcrStructureDocument source, int activeStage) {
        if (stage != activeStage || !before.equals(source.data()))
            throw new IllegalStateException("结构已变化，请重新预览");
        source.applyLayout(stage, after);
    }
}
