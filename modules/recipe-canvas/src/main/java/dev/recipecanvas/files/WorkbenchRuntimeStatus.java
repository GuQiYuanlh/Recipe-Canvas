package dev.recipecanvas.files;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WorkbenchRuntimeStatus {
    private WorkbenchRuntimeStatus() {}
    public enum Requirement { RELOAD, CLIENT_RESOURCES, RESTART }
    public record Pending(String module, String path, String transaction, Requirement requirement) {}
    public record Snapshot(long revision, List<Pending> pending, String message) {}
    public record SaveSequence(List<String> sections) {
        public SaveSequence { sections = List.copyOf(sections); }

        public String report(List<String> outstanding, String reason) {
            var completed = sections.stream().filter(section -> !outstanding.contains(section)).toList();
            var remaining = sections.stream().filter(outstanding::contains).toList();
            return reason + (completed.isEmpty() ? "" : " · 已处理：" + String.join("、", completed))
                    + (remaining.isEmpty() ? "" : " · 未完成：" + String.join("、", remaining));
        }
    }
    private static final Map<String, Pending> pending = new LinkedHashMap<>();
    private static volatile Snapshot snapshot = new Snapshot(0, List.of(), "");

    public static Snapshot current() { return snapshot; }

    public static synchronized void saved(String module, String transaction, Iterable<String> paths, boolean restart) {
        saved(module, transaction, paths, ignored -> restart);
    }

    public static void savedSources(String module, String transaction, List<String> paths, boolean requiresRestart) {
        boolean specific = paths.stream().anyMatch(path -> restartSource(path) || path.startsWith("kubejs/assets/"));
        saved(module, transaction, paths, path -> restartSource(path) || requiresRestart && !specific);
    }

    private static boolean restartSource(String path) {
        return path.startsWith("kubejs/startup_scripts/") || path.startsWith("kubejs/client_scripts/");
    }

    private static synchronized void saved(String module, String transaction, Iterable<String> paths, java.util.function.Predicate<String> restart) {
        for (String path : paths) {
            var previous = pending.get(path);
            boolean needsRestart = restart.test(path) || previous != null && previous.requirement() == Requirement.RESTART;
            var requirement = needsRestart ? Requirement.RESTART : path.startsWith("kubejs/assets/") ? Requirement.CLIENT_RESOURCES : Requirement.RELOAD;
            pending.put(path, new Pending(module, path, transaction, requirement));
        }
        publish(module + "已保存");
    }

    public static synchronized void reloading() { publish("正在重载 KubeJS 脚本与数据包"); }

    public static synchronized void resourcesApplied(Snapshot before) {
        boolean changed = false;
        for (var file : before.pending()) {
            if (file.requirement() == Requirement.CLIENT_RESOURCES && pending.remove(file.path(), file)) changed = true;
        }
        if (changed) publish("客户端资源已重载");
    }

    public static synchronized void finished(String error) {
        if (error.isEmpty()) pending.values().removeIf(change -> change.requirement() == Requirement.RELOAD);
        publish(error.isEmpty() ? "KubeJS 配方与数据包重载完成" : "重载失败：" + error);
    }

    public static synchronized void serverStopped() {
        pending.values().removeIf(change -> change.requirement() == Requirement.RELOAD);
        publish("");
    }

    private static void publish(String message) {
        long restart = pending.values().stream().filter(change -> change.requirement() == Requirement.RESTART).count();
        long resources = pending.values().stream().filter(change -> change.requirement() == Requirement.CLIENT_RESOURCES).count();
        long reload = pending.size() - restart - resources;
        var status = new java.util.StringJoiner(" · ");
        if (!message.isBlank()) status.add(message);
        if (reload > 0) status.add(reload + " 个文件待重载");
        if (resources > 0) status.add(resources + " 个文件待重载客户端资源");
        if (restart > 0) status.add(restart + " 个文件需重启游戏");
        snapshot = new Snapshot(snapshot.revision() + 1, List.copyOf(pending.values()), status.toString());
    }
}
