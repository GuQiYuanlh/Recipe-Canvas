package dev.recipecanvas.project;

import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class ResearchGraph {
    public record Key(String family, String id) {}
    public record Node(Key key, Map<String, String> prerequisites, List<String> unlocks) {
        public Node {
            prerequisites = Collections.unmodifiableMap(new LinkedHashMap<>(prerequisites));
            unlocks = List.copyOf(unlocks);
        }

        public static Node read(String family, String id, JsonObject data, String dependencies, String levels, String unlocks) {
            var required = new LinkedHashMap<String, String>();
            if (data.has(dependencies)) data.getAsJsonArray(dependencies).forEach(value -> required.put(value.getAsString(), ""));
            if (levels != null && data.has(levels)) data.getAsJsonObject(levels).entrySet()
                    .forEach(entry -> required.put(entry.getKey(), entry.getValue().getAsString()));
            var targets = new ArrayList<String>();
            if (unlocks != null && data.has(unlocks)) data.getAsJsonArray(unlocks).forEach(value -> targets.add(value.getAsString()));
            return new Node(new Key(family, id), required, targets);
        }
    }

    public enum Problem { CYCLE, AMBIGUOUS, UNRESOLVED_PREREQUISITE, UNRESOLVED_UNLOCK }
    public record Issue(Problem problem, Key source, String target) {
        public String message() {
            String reason = switch (problem) {
                case CYCLE -> "研究前置形成循环";
                case AMBIGUOUS -> "研究有多个来源，未自动选择";
                case UNRESOLVED_PREREQUISITE -> "未定位前置研究";
                case UNRESOLVED_UNLOCK -> "未定位解锁目标";
            };
            return reason + "：" + source.id() + " → " + target;
        }
    }

    private final Map<Key, Node> nodes = new LinkedHashMap<>();
    private final Set<Key> ambiguous = new HashSet<>();

    public ResearchGraph(Collection<Node> sources) {
        for (var node : sources) if (nodes.putIfAbsent(node.key(), node) != null) ambiguous.add(node.key());
    }

    public Map<Key, Integer> columns() {
        var dependents = new LinkedHashMap<Key, List<Key>>();
        var pending = new LinkedHashMap<Key, Integer>();
        var columns = new LinkedHashMap<Key, Integer>();
        var ready = new ArrayDeque<Key>();
        for (var node : nodes.values()) {
            var key = node.key();
            int count = 0;
            for (var dependency : node.prerequisites().keySet()) {
                var parent = new Key(key.family(), dependency);
                if (!nodes.containsKey(parent)) continue;
                dependents.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(key);
                count++;
            }
            columns.put(key, 0);
            pending.put(key, count);
            if (count == 0) ready.add(key);
        }
        while (!ready.isEmpty()) {
            var parent = ready.removeFirst();
            for (var child : dependents.getOrDefault(parent, List.of())) {
                columns.merge(child, columns.get(parent) + 1, Math::max);
                if (pending.merge(child, -1, Integer::sum) == 0) ready.addLast(child);
            }
        }
        int unresolved = columns.values().stream().mapToInt(Integer::intValue).max().orElse(0) + 1;
        pending.forEach((key, count) -> { if (count > 0) columns.put(key, unresolved); });
        return Collections.unmodifiableMap(columns);
    }

    public List<Issue> inspect(Collection<Node> drafts, Predicate<String> known) {
        return inspect(drafts, Set.of(), known);
    }

    public List<Issue> inspect(Collection<Node> drafts, Set<String> removed, Predicate<String> known) {
        var available = new LinkedHashMap<>(nodes);
        var issues = new LinkedHashSet<Issue>();
        available.keySet().removeIf(key -> removed.contains(key.id()));
        for (var draft : drafts) available.put(draft.key(), draft);
        if (!removed.isEmpty()) {
            for (var node : available.values()) {
                for (String target : node.prerequisites().keySet()) if (removed.contains(target))
                    issues.add(new Issue(Problem.UNRESOLVED_PREREQUISITE, node.key(), target));
                for (String target : node.unlocks()) if (removed.contains(target))
                    issues.add(new Issue(Problem.UNRESOLVED_UNLOCK, node.key(), target));
            }
        }
        var finished = new HashSet<Key>();
        var active = new HashSet<Key>();
        record Visit(Key key, boolean leave) {}
        var stack = new ArrayDeque<Visit>();
        for (var draft : drafts) {
            for (String target : draft.unlocks()) if (!known.test(target))
                issues.add(new Issue(Problem.UNRESOLVED_UNLOCK, draft.key(), target));
            stack.push(new Visit(draft.key(), false));
            while (!stack.isEmpty()) {
                var visit = stack.pop();
                var key = visit.key();
                if (visit.leave()) {
                    active.remove(key);
                    finished.add(key);
                    continue;
                }
                if (finished.contains(key)) continue;
                if (ambiguous.contains(key)) {
                    issues.add(new Issue(Problem.AMBIGUOUS, key, key.id()));
                    continue;
                }
                active.add(key);
                stack.push(new Visit(key, true));
                for (String dependency : available.get(key).prerequisites().keySet()) {
                    var target = new Key(key.family(), dependency);
                    if (active.contains(target)) issues.add(new Issue(Problem.CYCLE, key, dependency));
                    else if (available.containsKey(target)) stack.push(new Visit(target, false));
                    else issues.add(new Issue(Problem.UNRESOLVED_PREREQUISITE, key, dependency));
                }
            }
        }
        return issues.stream().sorted(java.util.Comparator.comparing((Issue issue) -> issue.source().family())
                .thenComparing(issue -> issue.source().id()).thenComparing(Issue::problem).thenComparing(Issue::target)).toList();
    }
}
