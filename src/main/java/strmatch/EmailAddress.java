package strmatch;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** A cleaned e-mail address, or null from {@link #parse} when the text is not one. */
record EmailAddress(String local, String domain) {

    /** Quotes, spaces and trailing punctuation around the address. */
    private static final Pattern EDGES = Pattern.compile("^[\"'\\s]+|[\"'\\s.,;]+$");

    static EmailAddress parse(String raw) {
        if (raw == null || (raw.indexOf('@') < 0 && raw.indexOf('\uFF20') < 0)) {
            return null;                                  // no @, not even the full-width form
        }
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);
        int open = s.lastIndexOf('<');
        int close = s.lastIndexOf('>');
        if (open >= 0 && close > open) {
            s = s.substring(open + 1, close).trim();      // "John Smith <john@x.gov>"
        }
        if (s.startsWith("mailto:")) {
            s = s.substring("mailto:".length());
        }
        s = EDGES.matcher(s).replaceAll("");
        int at = s.indexOf('@');
        if (at <= 0 || at != s.lastIndexOf('@') || s.chars().anyMatch(Character::isWhitespace)) {
            return null;
        }
        String domain = s.substring(at + 1);
        if (domain.indexOf('.') <= 0 || domain.endsWith(".")) {
            return null;
        }
        return new EmailAddress(s.substring(0, at), domain);
    }

    String canonical() {
        return local + "@" + domain;
    }

    boolean sameDomainOrSubdomain(EmailAddress other) {
        return domain.equals(other.domain)
                || domain.endsWith("." + other.domain)
                || other.domain.endsWith("." + domain);
    }
}
