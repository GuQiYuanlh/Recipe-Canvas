package dev.recipecanvas.files;

import com.google.gson.JsonObject;

public final class WorkbenchSavePolicy {
    private WorkbenchSavePolicy() {}

    public static boolean direct(int fileCount, boolean warnings, boolean confirmation) {
        return fileCount == 1 && !warnings && !confirmation;
    }

    public static boolean directMachineEdit(JsonObject preview) {
        var files = preview.getAsJsonArray("files");
        var draft = preview.getAsJsonObject("draft");
        if (!direct(files.size(), preview.has("warnings") && !preview.getAsJsonArray("warnings").isEmpty(),
                !"machine".equals(preview.get("kind").getAsString()) || draft.has("newId") || draft.has("poolRenames")
                        || preview.has("restartRequired") && preview.get("restartRequired").getAsBoolean())) return false;
        var file = files.get(0).getAsJsonObject();
        return file.has("hash") && !"missing".equals(file.get("hash").getAsString())
                && !file.get("before").getAsString().isBlank() && !file.get("after").getAsString().isBlank();
    }
}
