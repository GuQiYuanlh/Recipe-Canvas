package dev.recipecanvas.files;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/** Journal for managed recipe source saves. */
public final class FileTransactions {
    private static final String JOURNAL = "recipe_canvas/.local/recipe-transactions/";
    private final Path root;

    public FileTransactions(Path root) { this.root = root.toAbsolutePath().normalize(); }

    public Path checkedPath(String relative) throws IOException {
        if (relative == null || relative.isBlank() || Path.of(relative).isAbsolute()) throw new IllegalArgumentException("Invalid relative path");
        Path file = root.resolve(relative).normalize();
        if (!file.startsWith(root) || file.equals(root)) throw new IllegalArgumentException("Path escapes the game directory");
        if (!root.relativize(file).toString().replace('\\', '/').equals(relative.replace('\\', '/'))) throw new IllegalArgumentException("Path must be normalized");
        for (Path part = file; part != null && part.startsWith(root); part = part.getParent()) {
            if (Files.isSymbolicLink(part)) throw new IOException("Symbolic links are not editable: " + part);
        }
        return file;
    }

    public Path resolve(String relative) throws IOException {
        Path file = checkedPath(relative);
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not a regular file: " + relative);
        return file;
    }

    public String hash(String relative) throws IOException { return digest(read(relative)); }
    public byte[] read(String relative) throws IOException {
        Path file = resolve(relative);
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS) ? Files.readAllBytes(file) : null;
    }
    public static String digest(byte[] bytes) {
        if (bytes == null) return "missing";
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    // ponytail: one lock across local editor files; per-world locks if concurrent worlds are introduced.
    public String commit(String kind, Map<String, byte[]> writes, Map<String, String> expected) throws IOException {
        return commit(kind, writes, expected, Map.of());
    }

    public String commit(String kind, Map<String, byte[]> writes, Map<String, String> expected,
                         Map<String, String> checkedSources) throws IOException {
        synchronized (FileTransactions.class) {
            for (var source : checkedSources.entrySet()) {
                if (!hash(source.getKey()).equals(source.getValue()))
                    throw new IllegalStateException("Source changed; preview again: " + source.getKey());
            }
            for (var id : journalIds()) {
                var state = metadata(id).getProperty("state");
                if (state.equals("prepared") || state.equals("recovery-required")) throw new IOException("请先恢复未完成的事务：" + id);
            }
            if (writes.isEmpty() || writes.size() > 2000) throw new IllegalArgumentException("Transaction requires 1–2000 files");
            if (!expected.keySet().equals(writes.keySet())) throw new IllegalArgumentException("Every file requires its preview hash");
            Map<String, byte[]> before = new LinkedHashMap<>();
            for (String path : writes.keySet()) {
                if (journalFile(path)) throw new IllegalArgumentException("Cannot edit transaction or backup files");
                byte[] old = read(path);
                if (!digest(old).equals(expected.get(path))) throw new IllegalStateException("Source changed; preview again: " + path);
                before.put(path, old);
            }
            String id = UUID.randomUUID().toString();
            Properties metadata = new Properties();
            metadata.setProperty("kind", kind);
            metadata.setProperty("time", java.time.Instant.now().toString());
            metadata.setProperty("state", "prepared");
            metadata.setProperty("count", Integer.toString(writes.size()));
            int index = 0;
            for (var entry : before.entrySet()) {
                metadata.setProperty(index + ".path", entry.getKey());
                metadata.setProperty(index + ".before", digest(entry.getValue()));
                metadata.setProperty(index + ".after", digest(writes.get(entry.getKey())));
                if (entry.getValue() != null) atomic(JOURNAL + id + "/" + index + ".bak", entry.getValue());
                index++;
            }
            saveMetadata(id, metadata);
            List<String> applied = new ArrayList<>();
            try {
                for (var entry : writes.entrySet()) {
                    if (!hash(entry.getKey()).equals(expected.get(entry.getKey()))) throw new IllegalStateException("Source changed during save: " + entry.getKey());
                    atomic(entry.getKey(), entry.getValue());
                    applied.add(entry.getKey());
                    if (!hash(entry.getKey()).equals(digest(entry.getValue()))) throw new IOException("Written data verification failed: " + entry.getKey());
                }
                metadata.setProperty("state", "completed");
                saveMetadata(id, metadata);
                return id;
            } catch (IOException | RuntimeException failure) {
                boolean recovered = true;
                for (String path : applied.reversed()) {
                    try {
                        if (!hash(path).equals(digest(writes.get(path)))) throw new IOException("Source changed during rollback: " + path);
                        atomic(path, before.get(path));
                    } catch (IOException | RuntimeException recovery) {
                        recovered = false;
                        failure.addSuppressed(recovery);
                    }
                }
                metadata.setProperty("state", recovered ? "rolled-back" : "recovery-required");
                try { saveMetadata(id, metadata); } catch (IOException journalFailure) { failure.addSuppressed(journalFailure); }
                throw failure;
            }
        }
    }

    public String restore(String id) throws IOException {
        synchronized (FileTransactions.class) {
            Properties metadata = metadata(id);
            if (!metadata.getProperty("state").equals("completed")) throw new IllegalStateException("Transaction is not completed: " + id);
            Map<String, byte[]> writes = new LinkedHashMap<>();
            Map<String, String> expected = new LinkedHashMap<>();
            int count = Integer.parseInt(metadata.getProperty("count"));
            for (int index = 0; index < count; index++) {
                String path = metadata.getProperty(index + ".path");
                byte[] before = metadata.getProperty(index + ".before").equals("missing") ? null : read(journalPath(id) + index + ".bak");
                if (!digest(before).equals(metadata.getProperty(index + ".before"))) throw new IOException("Damaged transaction backup: " + id);
                writes.put(path, before);
                expected.put(path, metadata.getProperty(index + ".after"));
            }
            return commit("restore:" + id, writes, expected);
        }
    }

    public record Change(String path, String before, String after) {}
    public record Transaction(String id, String time, String kind, String state, List<Change> changes) {
        public Transaction { changes = List.copyOf(changes); }
        public boolean requiresRecovery() { return state.equals("prepared") || state.equals("recovery-required"); }
    }

    public record RecoveryPlan(Transaction transaction, Map<String, String> current) {
        public RecoveryPlan { current = Map.copyOf(current); }
    }

    public RecoveryPlan previewRecovery(String id) throws IOException {
        synchronized (FileTransactions.class) {
            var transaction = transaction(id);
            if (!transaction.requiresRecovery() && !"completed".equals(transaction.state()))
                throw new IOException("该事务已回滚，不能重复恢复");
            var current = new LinkedHashMap<String, String>();
            int index = 0;
            for (var change : transaction.changes()) {
                var path = change.path();
                if (journalFile(path) || current.containsKey(path))
                    throw new IOException("恢复目标无效：" + path);
                var hash = hash(path);
                if (!hash.equals(change.after()) && !(transaction.requiresRecovery() && hash.equals(change.before())))
                    throw new IOException("文件与事务记录不一致：" + path);
                if (!change.before().equals("missing") && !change.before().equals(hash(journalPath(id) + index + ".bak")))
                    throw new IOException("事务备份已损坏：" + path);
                current.put(path, hash);
                index++;
            }
            return new RecoveryPlan(transaction, current);
        }
    }

    public record RecoveryText(String path, String current, String restored) {}

    public RecoveryText compareRecovery(RecoveryPlan plan, int index) throws IOException {
        synchronized (FileTransactions.class) {
            var transaction = plan.transaction();
            if (!transaction.equals(transaction(transaction.id()))) throw new IOException("历史记录已变化，请重新预览");
            var change = transaction.changes().get(index);
            var current = read(change.path());
            var restored = change.before().equals("missing") ? null : read(journalPath(transaction.id()) + index + ".bak");
            if (!digest(current).equals(plan.current().get(change.path())) || !digest(restored).equals(change.before()))
                throw new IOException("文件或备份已变化，请重新预览");
            return new RecoveryText(change.path(), text(current), text(restored));
        }
    }

    private static String text(byte[] bytes) {
        return bytes == null ? null : new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    public String applyRecovery(RecoveryPlan plan) throws IOException {
        synchronized (FileTransactions.class) {
            var id = plan.transaction().id();
            if (!plan.equals(previewRecovery(id))) throw new IOException("恢复目标已变化，请重新预览");
            if (!plan.transaction().requiresRecovery()) return restore(id);
            recover(id);
            return id;
        }
    }

    private Transaction transaction(String id) throws IOException {
        var data = metadata(id);
        var changes = new ArrayList<Change>();
        int count = Integer.parseInt(data.getProperty("count"));
        if (count < 1 || count > 2000) throw new IOException("事务文件数量无效：" + id);
        for (int index = 0; index < count; index++) {
            changes.add(new Change(data.getProperty(index + ".path"), data.getProperty(index + ".before"), data.getProperty(index + ".after")));
        }
        return new Transaction(id, data.getProperty("time"), data.getProperty("kind"), data.getProperty("state"), changes);
    }

    public List<String> history() throws IOException {
        return transactions().stream().map(Transaction::id).toList();
    }

    public List<Transaction> transactions() throws IOException {
        synchronized (FileTransactions.class) {
            var result = new ArrayList<Transaction>();
            for (var id : journalIds()) result.add(transaction(id));
            result.sort(java.util.Comparator.comparing(Transaction::time).reversed());
            return List.copyOf(result);
        }
    }

    private static boolean journalFile(String path) {
        var normalized = path.replace('\\', '/');
        return normalized.startsWith("recipe_canvas/.local/");
    }

    private List<String> journalIds() throws IOException {
        Path folder = checkedPath(JOURNAL.substring(0, JOURNAL.length() - 1));
        if (!Files.exists(folder)) return List.of();
        try (var entries = Files.list(folder)) {
            return entries.filter(path -> Files.isRegularFile(path.resolve("transaction.properties"), LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString()).toList();
        }
    }

    private static String journalPath(String id) {
        if (id == null || !id.matches("[0-9a-f-]{36}")) throw new IllegalArgumentException("Invalid transaction ID");
        return JOURNAL + id + "/";
    }

    /** Roll back a process interrupted between preparing the journal and completing its writes. */
    public void recover(String id) throws IOException {
        synchronized (FileTransactions.class) {
            Properties metadata = metadata(id);
            if (!List.of("prepared", "recovery-required").contains(metadata.getProperty("state"))) throw new IllegalStateException("Transaction does not require recovery");
            Map<String, byte[]> backups = new LinkedHashMap<>();
            int count = Integer.parseInt(metadata.getProperty("count"));
            for (int index = 0; index < count; index++) {
                String path = metadata.getProperty(index + ".path");
                String current = hash(path), before = metadata.getProperty(index + ".before");
                if (!current.equals(before) && !current.equals(metadata.getProperty(index + ".after"))) throw new IllegalStateException("Source changed after interruption: " + path);
                byte[] bytes = before.equals("missing") ? null : read(journalPath(id) + index + ".bak");
                if (!digest(bytes).equals(before)) throw new IOException("Damaged transaction backup: " + id);
                backups.put(path, bytes);
            }
            for (int index = 0; index < count; index++) {
                String path = metadata.getProperty(index + ".path");
                String current = hash(path), before = metadata.getProperty(index + ".before");
                if (current.equals(before)) continue;
                if (!current.equals(metadata.getProperty(index + ".after"))) throw new IllegalStateException("恢复前文件已变化：" + path);
                atomic(path, backups.get(path));
                if (!hash(path).equals(before)) throw new IOException("恢复后文件校验失败：" + path);
            }
            metadata.setProperty("state", "rolled-back");
            saveMetadata(id, metadata);
        }
    }

    public Properties metadata(String id) throws IOException {
        Properties metadata = new Properties();
        try (InputStream stream = Files.newInputStream(resolve(journalPath(id) + "transaction.properties"))) { metadata.load(stream); }
        return metadata;
    }
    private void saveMetadata(String id, Properties metadata) throws IOException {
        var bytes = new java.io.ByteArrayOutputStream();
        metadata.store(bytes, "Recipe Canvas recipe transaction");
        atomic(journalPath(id) + "transaction.properties", bytes.toByteArray());
    }
    private void atomic(String relative, byte[] bytes) throws IOException {
        Path file = resolve(relative);
        if (bytes == null) { Files.deleteIfExists(file); return; }
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), ".recipe_canvas-", ".tmp");
        try {
            Files.write(temporary, bytes);
            resolve(relative);
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unavailable) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
}
