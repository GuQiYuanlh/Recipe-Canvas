package dev.recipecanvas.client;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.ibm.icu.text.Transliterator;
import net.neoforged.fml.ModList;

import java.util.Locale;
import java.util.regex.Pattern;

public final class WorkbenchSearch {
    private static final Pattern NAMESPACE = Pattern.compile("(?:^|\\s)#?([a-z0-9_.-]+):[^\\s]+");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern SYLLABLE = Pattern.compile("[a-z0-9]+");
    private static final ThreadLocal<Transliterator> PINYIN = ThreadLocal.withInitial(() ->
            Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower"));
    private static final Cache<String, String> SPELLINGS = CacheBuilder.newBuilder().maximumSize(16384).build();

    private WorkbenchSearch() {}

    public static boolean matchesQuery(CharSequence text, String query) {
        if (query == null || query.isBlank()) return true;
        if (text == null || text.isEmpty()) return false;
        var source = text.toString().toLowerCase(Locale.ROOT);
        for (var word : SPACE.split(query.strip().toLowerCase(Locale.ROOT))) {
            if (word.startsWith("@") && word.length() > 1) {
                if (!matchesMod(source, word.substring(1))) return false;
            } else if (!containsIgnoreCase(source, word)) return false;
        }
        return true;
    }

    private static boolean matchesMod(String source, String word) {
        var matcher = NAMESPACE.matcher(source);
        while (matcher.find()) {
            var id = matcher.group(1);
            if (id.contains(word)) return true;
            var mod = ModList.get().getModContainerById(id);
            if (mod.isPresent() && containsIgnoreCase(mod.get().getModInfo().getDisplayName(), word)) return true;
        }
        return false;
    }

    public static boolean containsIgnoreCase(CharSequence text, CharSequence query) {
        if (query == null || query.isEmpty()) return true;
        if (text == null || text.isEmpty()) return false;
        var source = text.toString().toLowerCase(Locale.ROOT);
        var word = query.toString().toLowerCase(Locale.ROOT);
        if (source.contains(word)) return true;
        if (source.codePoints().noneMatch(Character::isIdeographic)) return false;
        return SPELLINGS.asMap().computeIfAbsent(source, WorkbenchSearch::spellings).contains(word);
    }

    private static String spellings(String source) {
        var syllables = SYLLABLE.matcher(PINYIN.get().transliterate(source));
        var full = new StringBuilder();
        var initials = new StringBuilder();
        while (syllables.find()) {
            full.append(syllables.group());
            initials.append(syllables.group().charAt(0));
        }
        return full.append(' ').append(initials).toString();
    }
}
