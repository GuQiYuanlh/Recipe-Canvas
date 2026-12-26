package dev.recipecanvas.mmcr.design;

import com.google.gson.JsonParser;
import dev.recipecanvas.files.FileTransactions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Checks old interrupted saves without modifying their records or backups. */
final class LegacyMmcrJournal {
    private static final String DIRECTORY = "workbench/.local/mmcr-source";

    private LegacyMmcrJournal() {}

    static void check(FileTransactions transactions) throws IOException {
        Path directory = transactions.checkedPath(DIRECTORY);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
        try (var entries = Files.list(directory)) {
            for (Path entry : entries.filter(path -> path.toString().endsWith(".json")).sorted().toList()) {
                String relative = DIRECTORY + "/" + entry.getFileName();
                try {
                    if (Files.size(transactions.resolve(relative)) > 8_000_000) throw new IOException("记录超出大小上限");
                    var record = JsonParser.parseString(Files.readString(transactions.resolve(relative))).getAsJsonObject();
                    String state = record.get("status").getAsString();
                    if (state.equals("completed") || state.equals("restored") || state.equals("rolled-back")) continue;
                    for (var element : record.getAsJsonArray("files")) {
                        var file = element.getAsJsonObject();
                        String expected = file.get("existed").getAsBoolean() ? file.get("hash").getAsString() : "missing";
                        String source = file.get("path").getAsString();
                        if (!transactions.hash(source).equals(expected)) throw new IOException("文件尚未恢复：" + source);
                    }
                } catch (IOException | RuntimeException error) {
                    throw new IOException("请先检查旧 机器 保存记录 " + relative + "：" + error.getMessage(), error);
                }
            }
        }
    }
}
