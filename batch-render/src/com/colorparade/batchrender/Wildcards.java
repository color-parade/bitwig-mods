package com.colorparade.batchrender;

import java.util.Locale;

/** Building a file name from the panel: wildcards added one at a time with a separator between them. */
final class Wildcards {
    private Wildcards() {
    }

    /** The name with {@code key} added at the end, after {@code separator} unless the name is empty or already ends with it. */
    static String append(String pattern, String key, String separator) {
        String base = pattern == null ? "" : pattern;
        String sep = separator == null ? "" : separator;
        if (!base.isEmpty() && !sep.isEmpty() && !base.endsWith(sep)) {
            base += sep;
        }
        return base + key;
    }

    /** The name without its last wildcard (and the separator before it), or its last character; null when empty. */
    static String undoLast(String pattern, String separator) {
        if (pattern == null || pattern.isEmpty()) {
            return null;
        }
        String lower = pattern.toLowerCase(Locale.ROOT);
        String cut = null;
        for (String[] w : FileNames.WILDCARDS) {
            if (lower.endsWith(w[0]) && (cut == null || w[0].length() > cut.length())) {
                cut = w[0];
            }
        }
        String rest = cut != null ? pattern.substring(0, pattern.length() - cut.length())
                : pattern.substring(0, pattern.length() - 1);
        String sep = separator == null ? "" : separator;
        if (cut != null && !sep.isEmpty() && rest.endsWith(sep)) {
            rest = rest.substring(0, rest.length() - sep.length());
        }
        return rest.isEmpty() ? null : rest;
    }
}
