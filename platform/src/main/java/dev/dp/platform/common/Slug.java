package dev.dp.platform.common;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class Slug {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9-]");
    private static final Pattern DASHES = Pattern.compile("-+");

    private Slug() {
    }

    public static String of(String raw, int maxLen) {
        if (raw == null) return "unnamed";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim()
                .replace('_', '-')
                .replace(' ', '-');
        s = NON_ALNUM.matcher(s).replaceAll("-");
        s = DASHES.matcher(s).replaceAll("-");
        s = s.replaceAll("^-|-$", "");
        if (s.isEmpty()) s = "unnamed";
        return s.length() > maxLen ? s.substring(0, maxLen).replaceAll("-$", "") : s;
    }

    public static String shortId(java.util.UUID id) {
        return id.toString().substring(0, 8);
    }

    public static String hostLabel(String name, java.util.UUID id) {
        return of(name, 20) + "-" + shortId(id).substring(0, 6);
    }
}
