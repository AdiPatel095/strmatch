package strmatch;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Turns free text into canonical tokens. An empty list means "no usable value". */
final class TextNormalizer {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** Straight, curly, backtick and acute-accent apostrophes. */
    private static final String APOSTROPHES = "'\u2018\u2019`\u00B4";
    /** "U.S." or "V.P" as a stand-alone word. */
    private static final Pattern DOTTED_ACRONYM =
            Pattern.compile("(?<![\\p{L}\\p{N}])(?:\\p{L}\\.){2,}(?:\\p{L}(?![\\p{L}\\p{N}]))?");
    private static final Set<String> PLACEHOLDERS = Set.of(
            "n a", "none", "unknown", "tbd", "null", "not applicable", "not available", "not provided");

    private TextNormalizer() { }

    /**
     * For a person name with two or more tokens the family name is always the LAST token:
     * "Smith, John A." comes back as [john, a, smith].
     */
    static List<String> tokens(String raw, FieldProfile profile, Map<String, List<String>> synonyms) {
        // Placeholders are short, so longer values skip this extra pass.
        if (raw == null || (raw.length() <= 24 && PLACEHOLDERS.contains(clean(raw, false)))) {
            return List.of();
        }
        boolean person = profile == FieldProfile.PERSON_NAME;
        List<String> words = person ? personWords(raw) : new ArrayList<>(split(clean(raw, true)));

        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            // A family name is never rewritten as a nickname ("Rich", "Bill").
            boolean familyName = person && words.size() > 1 && i == words.size() - 1;
            List<String> canonical = familyName ? null : synonyms.get(words.get(i));
            if (canonical != null) {
                tokens.addAll(canonical);
            } else {
                tokens.add(words.get(i));
            }
        }
        if (profile == FieldProfile.COMPANY) {
            dropLeading(tokens, Set.of("the"));
            dropTrailing(tokens, FieldProfile.LEGAL_FORMS);
        }
        return List.copyOf(tokens);
    }

    /** Lower-case letters and digits separated by single spaces. */
    private static String clean(String raw, boolean collapseAcronyms) {
        String s = raw;
        if (!isAscii(s)) {
            // NFKD splits an accented letter into letter + mark and folds full-width and ligature forms.
            s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFKD)).replaceAll("");
        }
        s = s.toLowerCase(Locale.ROOT);
        if (collapseAcronyms && s.indexOf('.') >= 0) {
            s = DOTTED_ACRONYM.matcher(s).replaceAll(m -> m.group().replace(".", ""));
        }
        StringBuilder out = new StringBuilder(s.length() + 8);
        boolean gap = false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLetterOrDigit(c)) {
                if (gap && out.length() > 0) {
                    out.append(' ');
                }
                gap = false;
                out.appendCodePoint(c);
            } else if (c == '&') {
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append("and");
                gap = true;
            } else if (APOSTROPHES.indexOf(c) < 0) {
                gap = true;                               // an apostrophe joins: O'Brien -> obrien
            }
        }
        return out.toString();
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 128) {
                return false;
            }
        }
        return true;
    }

    private static List<String> split(String cleaned) {
        return cleaned.isEmpty() ? List.of() : Arrays.asList(cleaned.split(" "));
    }

    /** Strips titles and suffixes, and turns "Family, Given" into "Given Family". */
    private static List<String> personWords(String raw) {
        List<List<String>> segments = new ArrayList<>();
        for (String part : raw.split(",")) {
            // In a person name "J.R." stays two initials, so acronyms are not collapsed.
            List<String> words = new ArrayList<>(split(clean(part, false)));
            dropLeading(words, FieldProfile.HONORIFICS);
            dropTrailing(words, FieldProfile.NAME_SUFFIXES);
            boolean onlySuffix = words.size() == 1 && FieldProfile.NAME_SUFFIXES.contains(words.get(0));
            if (!words.isEmpty() && !(onlySuffix && !segments.isEmpty())) {
                segments.add(words);
            }
        }
        List<String> words = new ArrayList<>();
        if (segments.size() == 2) {
            words.addAll(segments.get(1));
            words.addAll(segments.get(0));
        } else {
            segments.forEach(words::addAll);
        }
        return words;
    }

    private static void dropLeading(List<String> tokens, Set<String> words) {
        while (tokens.size() > 1 && words.contains(tokens.get(0))) {
            tokens.remove(0);
        }
    }

    private static void dropTrailing(List<String> tokens, Set<String> words) {
        while (tokens.size() > 1 && words.contains(tokens.get(tokens.size() - 1))) {
            tokens.remove(tokens.size() - 1);
        }
    }
}
