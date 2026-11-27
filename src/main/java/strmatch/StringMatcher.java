package strmatch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import strmatch.TokenAlignment.Pairing;

/**
 * Compares two free-text values with the algorithms the caller selects and returns one
 * score per algorithm. Build one matcher per field (company, person name, title, e-mail)
 * and reuse it: it is immutable and safe to share between threads.
 *
 * <pre>
 * StringMatcher company = StringMatcher.forProfile(FieldProfile.COMPANY)
 *         .corpus(allDistinctCompanyNames)      // optional, turns on real IDF weights
 *         .build();
 * Map&lt;Algorithm, Double&gt; scores = company.score(leftCompany, rightCompany,
 *         EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.TRIGRAM_TFIDF_COSINE));
 * </pre>
 */
public final class StringMatcher {

    // Starting values. Tune them against reviewed pairs from your own data.
    private static final double STOP_WORD_WEIGHT = 0.1;
    private static final double GENERIC_WORD_WEIGHT = 0.3;
    private static final double INITIAL_WEIGHT_FACTOR = 0.5;   // "J" carries less than "John"
    private static final double INITIAL_CREDIT = 0.7;          // "J" paired with "John"
    private static final double PREFIX_CREDIT = 0.85;          // "Rob" paired with "Robert"
    private static final double NAME_JARO_WINKLER_MIN = 0.88;

    private final FieldProfile profile;
    private final Map<String, List<String>> synonyms;
    private final CorpusStats stats;          // null when no corpus was supplied
    private final int attestedMinDf;

    private StringMatcher(Builder b) {
        this.profile = b.profile;
        this.synonyms = Map.copyOf(b.synonyms);
        this.attestedMinDf = b.attestedMinDf;
        if (b.corpus == null) {
            this.stats = null;
        } else {
            List<List<List<String>>> documents = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Collection<String> group : b.corpus) {
                List<List<String>> document = new ArrayList<>();
                for (String value : group) {
                    List<String> tokens = tokenize(value);
                    // Ungrouped values: the same cleaned value counts once.
                    if (b.groupedByEntity || seen.add(String.join(" ", tokens))) {
                        document.add(tokens);
                    }
                }
                documents.add(document);
            }
            this.stats = new CorpusStats(documents);
        }
    }

    public static Builder forProfile(FieldProfile profile) {
        return new Builder(profile);
    }

    public static final class Builder {
        private final FieldProfile profile;
        private final Map<String, List<String>> synonyms;
        private Collection<? extends Collection<String>> corpus;
        private boolean groupedByEntity;
        private int attestedMinDf = 3;

        private Builder(FieldProfile profile) {
            this.profile = profile;
            this.synonyms = new HashMap<>(profile.defaultSynonyms());
        }

        /**
         * The distinct values of this field across both sources. Enables IDF weights for the
         * TFIDF algorithms. Without it a small built-in list of low-value words is used.
         */
        public Builder corpus(Collection<String> values) {
            List<List<String>> single = new ArrayList<>();
            for (String value : values) {
                single.add(Collections.singletonList(value));      // a null value is allowed
            }
            this.corpus = single;
            this.groupedByEntity = false;
            return this;
        }

        /**
         * As {@link #corpus}, for a master list: one inner collection per entity holding every
         * spelling recorded for it. A word is then counted once per ENTITY, so an entity with
         * 200 recorded spellings does not make its own name look common.
         */
        public Builder corpusGroupedByEntity(Collection<? extends Collection<String>> spellingsPerEntity) {
            this.corpus = spellingsPerEntity;
            this.groupedByEntity = true;
            return this;
        }

        /** Rewrites a token before comparison, e.g. synonym("dot", "department", "of", "transportation"). */
        public Builder synonym(String token, String... canonical) {
            this.synonyms.put(token, List.of(canonical));
            return this;
        }

        /**
         * Two different tokens that EACH occur in at least this many corpus values are treated
         * as two real words, not as a typo of one another ("stanford" / "stamford"). 0 turns
         * the rule off. Has no effect without a corpus, and is not applied to person names.
         */
        public Builder attestedMinDf(int minDf) {
            this.attestedMinDf = minDf;
            return this;
        }

        public StringMatcher build() {
            return new StringMatcher(this);
        }
    }

    /** A value cleaned once, for comparing one value against many candidates. */
    public final class Prepared {
        private final String raw;
        private final List<String> tokens;
        private final String text;
        private final double[] weights;
        private final EmailAddress email;                    // parsed up front only for the EMAIL profile
        private volatile Map<String, Double> trigramVector;  // built on first use

        private Prepared(String raw) {
            this.raw = raw;
            if (profile == FieldProfile.EMAIL) {
                this.email = EmailAddress.parse(raw);
                this.tokens = email == null ? List.of() : List.of(email.canonical());
            } else {
                this.email = null;
                this.tokens = tokenize(raw);
            }
            this.text = String.join(" ", tokens);
            this.weights = new double[tokens.size()];
            for (int i = 0; i < weights.length; i++) {
                weights[i] = weight(tokens.get(i));
            }
        }

        /** The cleaned text, e.g. the key for an exact lookup. Empty when there is no usable value. */
        public String normalized() {
            return text;
        }

        /** The cleaned words, e.g. for building a word index over a master list. */
        public List<String> tokens() {
            return tokens;
        }

        private EmailAddress email() {
            return profile == FieldProfile.EMAIL ? email : EmailAddress.parse(raw);
        }

        private Map<String, Double> trigramVector() {
            Map<String, Double> vector = trigramVector;
            if (vector == null) {
                vector = new HashMap<>();
                for (String gram : CorpusStats.trigrams(String.join("", tokens))) {
                    vector.merge(gram, stats == null ? 1.0 : stats.trigramIdf(gram), Double::sum);
                }
                trigramVector = vector;
            }
            return vector;
        }
    }

    public Prepared prepare(String raw) {
        return new Prepared(raw);
    }

    /** The service method: one score per selected algorithm, keyed by algorithm. */
    public Map<Algorithm, Double> score(String left, String right, Set<Algorithm> algorithms) {
        return score(prepare(left), prepare(right), algorithms);
    }

    public Map<Algorithm, Double> score(Prepared left, Prepared right, Set<Algorithm> algorithms) {
        Map<Algorithm, Double> scores = new EnumMap<>(Algorithm.class);
        boolean hasText = !left.tokens.isEmpty() && !right.tokens.isEmpty();
        EmailAddress leftEmail = null;
        EmailAddress rightEmail = null;
        boolean emailsParsed = false;
        TokenAlignment soft = null;
        int[] a = null;
        int[] b = null;

        for (Algorithm algorithm : algorithms) {
            switch (algorithm) {
                case EMAIL_EXACT, EMAIL_LOCAL_PART, EMAIL_DOMAIN -> {
                    if (!emailsParsed) {
                        leftEmail = left.email();
                        rightEmail = right.email();
                        emailsParsed = true;
                    }
                    if (leftEmail != null && rightEmail != null) {
                        scores.put(algorithm, flag(switch (algorithm) {
                            case EMAIL_EXACT -> leftEmail.equals(rightEmail);
                            case EMAIL_LOCAL_PART -> leftEmail.local().equals(rightEmail.local());
                            default -> leftEmail.sameDomainOrSubdomain(rightEmail);
                        }));
                    }
                }
                default -> {
                    if (!hasText) {
                        continue;
                    }
                    if (a == null) {
                        a = Similarities.codePoints(left.text);
                        b = Similarities.codePoints(right.text);
                    }
                    switch (algorithm) {
                        case EXACT -> scores.put(algorithm, flag(left.text.equals(right.text)));
                        case LEVENSHTEIN -> scores.put(algorithm,
                                Similarities.fromDistance(Similarities.levenshtein(a, b), a.length, b.length));
                        case DAMERAU_LEVENSHTEIN -> scores.put(algorithm,
                                Similarities.fromDistance(Similarities.osa(a, b), a.length, b.length));
                        case JARO -> scores.put(algorithm, Similarities.jaro(a, b));
                        case JARO_WINKLER -> scores.put(algorithm, Similarities.jaroWinkler(a, b));
                        case TOKEN_JACCARD -> scores.put(algorithm, tokenJaccard(left.tokens, right.tokens));
                        case TFIDF_COSINE -> scores.put(algorithm, align(left, right, false).cosine);
                        case TRIGRAM_TFIDF_COSINE -> scores.put(algorithm,
                                cosine(left.trigramVector(), right.trigramVector()));
                        case SOFT_TFIDF, SOFT_TFIDF_CONTAINMENT -> {
                            if (soft == null) {
                                soft = align(left, right, true);
                            }
                            scores.put(algorithm,
                                    algorithm == Algorithm.SOFT_TFIDF ? soft.cosine : soft.containment);
                        }
                        default -> throw new IllegalStateException("Unhandled algorithm " + algorithm);
                    }
                }
            }
        }
        return Collections.unmodifiableMap(scores);
    }

    // ---------------------------------------------------------------- internals

    private List<String> tokenize(String raw) {
        return TextNormalizer.tokens(raw, profile, synonyms);
    }

    private double weight(String token) {
        double w;
        if (stats != null) {
            w = stats.tokenIdf(token);
        } else if (profile.stopWords().contains(token)) {
            w = STOP_WORD_WEIGHT;
        } else if (profile.genericWords().contains(token)) {
            w = GENERIC_WORD_WEIGHT;
        } else {
            w = 1.0;
        }
        if (profile == FieldProfile.PERSON_NAME && token.length() == 1) {
            w *= INITIAL_WEIGHT_FACTOR;
        }
        return w;
    }

    private TokenAlignment align(Prepared left, Prepared right, boolean fuzzy) {
        if (left.text.compareTo(right.text) > 0) {
            return align(right, left, fuzzy);             // one fixed order, so score(a, b) == score(b, a)
        }
        int n = left.tokens.size();
        int m = right.tokens.size();
        boolean person = profile == FieldProfile.PERSON_NAME;
        Pairing[][] pairing = new Pairing[n][m];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                String x = left.tokens.get(i);
                String y = right.tokens.get(j);
                if (x.equals(y)) {
                    pairing[i][j] = Pairing.SAME;
                } else if (!fuzzy || hasDigit(x) || hasDigit(y)) {
                    pairing[i][j] = Pairing.NONE;         // "District 9" is not "District 6"
                } else if (person) {
                    boolean familyName = (n > 1 && i == n - 1) || (m > 1 && j == m - 1);
                    pairing[i][j] = pairNameParts(x, y, familyName);
                } else {
                    pairing[i][j] = pairWords(x, y);
                }
            }
        }
        return TokenAlignment.of(pairing, left.weights, right.weights);
    }

    /** How two DIFFERENT words of a company or title may pair up. */
    private Pairing pairWords(String x, String y) {
        if (bothAttested(x, y)) {
            return Pairing.NONE;                          // two real words, not a typo of each other
        }
        int[] a = Similarities.codePoints(x);
        int[] b = Similarities.codePoints(y);
        int shortLength = Math.min(a.length, b.length);
        if (shortLength >= 4 && (x.startsWith(y) || y.startsWith(x))) {
            return Pairing.abbreviation(PREFIX_CREDIT);   // "Mich" / "Michigan"
        }
        // Typo budget grows with length: none up to 2 characters, one up to 5, two beyond.
        if (shortLength <= 2) {
            return Pairing.NONE;
        }
        int distance = Similarities.osa(a, b);
        return distance > (shortLength <= 5 ? 1 : 2)
                ? Pairing.NONE
                : Pairing.misspelling(Similarities.fromDistance(distance, a.length, b.length));
    }

    /**
     * How two DIFFERENT parts of a person name may pair up. An initial or a shortening may
     * stand for a given name only: "Smith" must not pair with "Smithson".
     */
    private Pairing pairNameParts(String x, String y, boolean familyName) {
        int[] a = Similarities.codePoints(x);
        int[] b = Similarities.codePoints(y);
        int shortLength = Math.min(a.length, b.length);
        if (!familyName) {
            if (shortLength == 1) {                       // "J" / "John"
                return a[0] == b[0] ? Pairing.abbreviation(INITIAL_CREDIT) : Pairing.NONE;
            }
            if (shortLength >= 3 && (x.startsWith(y) || y.startsWith(x))) {
                return Pairing.abbreviation(PREFIX_CREDIT);        // "Rob" / "Robert"
            }
        }
        // A misspelling must pass two tests: few edits, and a high Jaro-Winkler score,
        // which is the long-standing comparator for single name parts.
        if (shortLength < 3 || Similarities.osa(a, b) > (shortLength <= 7 ? 1 : 2)) {
            return Pairing.NONE;
        }
        double jaroWinkler = Similarities.jaroWinkler(a, b);
        return jaroWinkler >= NAME_JARO_WINKLER_MIN ? Pairing.misspelling(jaroWinkler) : Pairing.NONE;
    }

    private boolean bothAttested(String x, String y) {
        return stats != null && attestedMinDf > 0
                && stats.tokenDf(x) >= attestedMinDf && stats.tokenDf(y) >= attestedMinDf;
    }

    private static boolean hasDigit(String s) {
        return s.chars().anyMatch(Character::isDigit);
    }

    private static double tokenJaccard(List<String> left, List<String> right) {
        Set<String> union = new HashSet<>(left);
        union.addAll(right);
        Set<String> shared = new HashSet<>(left);
        shared.retainAll(new HashSet<>(right));
        return (double) shared.size() / union.size();
    }

    private static double cosine(Map<String, Double> u, Map<String, Double> v) {
        double dot = 0;
        for (Map.Entry<String, Double> e : u.entrySet()) {
            Double other = v.get(e.getKey());
            if (other != null) {
                dot += e.getValue() * other;
            }
        }
        double norm = Math.sqrt(squares(u) * squares(v));
        return norm == 0 ? 0.0 : Math.min(1.0, dot / norm);
    }

    private static double squares(Map<String, Double> vector) {
        double sum = 0;
        for (double x : vector.values()) {
            sum += x * x;
        }
        return sum;
    }

    private static double flag(boolean same) {
        return same ? 1.0 : 0.0;
    }
}
