package dev.omatheusmesmo.ahem.application.web;

import java.text.Normalizer;
import java.util.Locale;

/** The slug of a name typed in the web UI, in the shape the API accepts. */
final class Slugs {

    private static final int MAX_LENGTH = 120;

    private Slugs() {
    }

    static String of(String name, String fallback) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).toLowerCase(Locale.ROOT);
        StringBuilder slug = new StringBuilder();
        boolean separate = false;
        for (int index = 0; index < plain.length() && slug.length() < MAX_LENGTH; index++) {
            char character = plain.charAt(index);
            if (character >= 'a' && character <= 'z' || character >= '0' && character <= '9') {
                if (separate && !slug.isEmpty()) {
                    slug.append('-');
                }
                slug.append(character);
                separate = false;
            } else if (Character.getType(character) != Character.NON_SPACING_MARK) {
                separate = true;
            }
        }
        return slug.isEmpty() ? fallback : slug.toString();
    }
}
