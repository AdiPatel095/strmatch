package strmatch;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import strmatch.examples.SampleData;

/**
 * The library's checks as a plain program. There is no test framework, so the project has no
 * dependency even for testing. {@code mvn verify} runs {@link #main}; a failed check throws,
 * which fails the build.
 */
public final class StringMatcherChecks {

    private static final double TOLERANCE = 5e-4;
    private static final List<String> FAILURES = new ArrayList<>();
    private static int checks;

    private StringMatcherChecks() { }

    public static void main(String[] args) {
        primitives();
        cleaning();
        companies();
        people();
        titles();
        emails();
        resultMap();
        corpusCountedPerEntity();
        randomComparisons();
        System.out.println(checks + " checks, " + FAILURES.size() + " failed");
        FAILURES.stream().limit(25).forEach(failure -> System.out.println("FAILED: " + failure));
        if (!FAILURES.isEmpty()) {
            throw new AssertionError(FAILURES.size() + " of " + checks + " checks failed");
        }
    }

    /** Textbook values for the character-level measures. */
    private static void primitives() {
        same("levenshtein kitten/sitting", Similarities.levenshtein(points("kitten"), points("sitting")), 3);
        same("levenshtein counts a swap as two edits", Similarities.levenshtein(points("abcd"), points("acbd")), 2);
        same("osa counts a swap as one edit", Similarities.osa(points("abcd"), points("acbd")), 1);
        same("osa ca/abc", Similarities.osa(points("ca"), points("abc")), 3);
        near("jaro martha/marhta", Similarities.jaro(points("martha"), points("marhta")), 0.9444);
        near("jaro-winkler martha/marhta", Similarities.jaroWinkler(points("martha"), points("marhta")), 0.9611);
        near("jaro-winkler dwayne/duane", Similarities.jaroWinkler(points("dwayne"), points("duane")), 0.8400);
        near("jaro-winkler dixon/dicksonx", Similarities.jaroWinkler(points("dixon"), points("dicksonx")), 0.8133);
    }

    /** What is left of a value before any comparison. */
    private static void cleaning() {
        same("company: article and legal form dropped",
                tokens("The University of Michigan, Inc.", FieldProfile.COMPANY),
                List.of("university", "of", "michigan"));
        same("company: abbreviation expanded",
                tokens("Univ. of Michigan", FieldProfile.COMPANY), List.of("university", "of", "michigan"));
        same("company: accents and a dotted legal form",
                tokens("Soci\u00E9t\u00E9 G\u00E9n\u00E9rale S.A.", FieldProfile.COMPANY), List.of("societe", "generale"));
        same("person: family name written first",
                tokens("Smith, John A.", FieldProfile.PERSON_NAME), List.of("john", "a", "smith"));
        same("person: honorific and suffix dropped",
                tokens("Dr. John A. Smith Jr.", FieldProfile.PERSON_NAME), List.of("john", "a", "smith"));
        same("person: a curly apostrophe joins",
                tokens("O\u2019Brien", FieldProfile.PERSON_NAME), List.of("obrien"));
        same("title: acronym expanded",
                tokens("VP, Procurement", FieldProfile.TITLE), List.of("vice", "president", "procurement"));
        same("a placeholder is no value", tokens("N/A", FieldProfile.COMPANY), List.of());
        same("null is no value", tokens(null, FieldProfile.COMPANY), List.of());

        same("e-mail: case and spaces", canonical(" John.Smith@Example.org "), "john.smith@example.org");
        same("e-mail: display name", canonical("John Smith <john.smith@example.org>"), "john.smith@example.org");
        same("e-mail: mailto prefix", canonical("mailto:john.smith@example.org"), "john.smith@example.org");
        same("e-mail: full-width at sign", canonical("john.smith\uFF20example.org"), "john.smith@example.org");
        same("e-mail: not an address", canonical("john smith"), null);
        same("e-mail: two at signs", canonical("john@@example.org"), null);
        same("e-mail: domain without a dot", canonical("john@localhost"), null);
    }

    private static void companies() {
        StringMatcher corpus = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpus(SampleData.COMPANIES).build();
        Algorithm soft = Algorithm.SOFT_TFIDF;

        // A one-letter typo in the distinctive word scores high. A different word scores low,
        // although the two strings share most of their characters.
        near(corpus, soft, "University of XYZ", "University of XYZ", 1.0);
        atLeast(corpus, soft, "University of XYZ", "University of XYA", 0.60);
        atMost(corpus, soft, "University of XYZ", "University of ABX", 0.15);
        atLeast(corpus, Algorithm.JARO_WINKLER, "University of XYZ", "University of ABX", 0.90);

        atLeast(corpus, soft, "University of Michigan", "University of Michigen", 0.85);
        atLeast(corpus, soft, "University of Michigan", "Univeristy of Michigan", 0.95);
        near(corpus, soft, "University of Michigan", "Univ. of Michigan", 1.0);
        near(corpus, soft, "University of Michigan", "The University of Michigan, Inc.", 1.0);
        atMost(corpus, soft, "University of Michigan", "University of Minnesota", 0.20);
        atMost(corpus, soft, "University of Michigan", "University", 0.40);
        near(corpus, Algorithm.SOFT_TFIDF_CONTAINMENT, "University of Michigan", "Michigan", 1.0);
        atLeast(corpus, soft, "Department of Transportation", "Dept of Transportaton", 0.90);
        atMost(corpus, soft, "Department of Transportation", "Department of Education", 0.30);
        near(corpus, soft, "Fabrikam Energy Services", "Fabrikam Energy Svcs LLC", 1.0);
        near(corpus, Algorithm.TRIGRAM_TFIDF_COSINE, "Contoso Health Care", "Contoso Healthcare", 1.0);

        // Two words that are both well attested in the corpus are two words, not a typo.
        atMost(corpus, soft, "Stanford University", "Stamford University", 0.20);
        atLeast(corpus, soft, "Stanford University", "Standford University", 0.85);

        // Digits never pair fuzzily.
        atMost(corpus, soft, "School District 9", "School District 6", 0.70);

        // Without a corpus the built-in list of low-value words gives the same ordering.
        StringMatcher builtIn = StringMatcher.forProfile(FieldProfile.COMPANY).build();
        atLeast(builtIn, soft, "University of XYZ", "University of XYA", 0.60);
        atMost(builtIn, soft, "University of XYZ", "University of ABX", 0.15);
    }

    private static void people() {
        StringMatcher names = StringMatcher.forProfile(FieldProfile.PERSON_NAME).build();
        Algorithm soft = Algorithm.SOFT_TFIDF;

        near(names, soft, "John Smith", "Smith, John", 1.0);
        atLeast(names, soft, "John Smith", "Dr. John A. Smith Jr.", 0.90);
        atLeast(names, soft, "John Smith", "J. Smith", 0.80);
        atLeast(names, soft, "John Smith", "Jon Smith", 0.95);
        atLeast(names, soft, "John Smith", "Jonh Smith", 0.95);
        atLeast(names, soft, "John Smith", "John Smyth", 0.90);
        near(names, soft, "Robert Johnson", "Bob Johnson", 1.0);
        atLeast(names, soft, "Robert Johnson", "Rob Johnson", 0.90);
        near(names, soft, "Katherine O'Brien", "Kathy OBrien", 1.0);
        atLeast(names, soft, "Christopher Nguyen", "Chris Nguyen", 0.90);
        atLeast(names, soft, "Sam Jones", "Samantha Jones", 0.90);

        // Different people whose names are a letter or two apart ...
        atMost(names, soft, "John Smith", "Joan Smith", 0.55);
        atMost(names, soft, "John Smith", "Jane Smith", 0.55);
        atMost(names, soft, "John Smith", "John Smithson", 0.55);
        near(names, soft, "John Smith", "Mary Jones", 0.0);
        // ... which a whole-string measure rates as nearly identical.
        atLeast(names, Algorithm.JARO_WINKLER, "John Smith", "Joan Smith", 0.90);
    }

    private static void titles() {
        StringMatcher titles = StringMatcher.forProfile(FieldProfile.TITLE).build();
        Algorithm soft = Algorithm.SOFT_TFIDF;

        atLeast(titles, soft, "Vice President of Procurement", "VP, Procurement", 0.99);
        near(titles, soft, "Chief Financial Officer", "CFO", 1.0);
        atLeast(titles, soft, "Director of Public Works", "Public Works Director", 0.99);
        atLeast(titles, soft, "Procurement Officer", "Procurment Officer", 0.90);
        atMost(titles, soft, "Deputy Secretary", "Secretary", 0.75);
        near(titles, Algorithm.SOFT_TFIDF_CONTAINMENT, "Deputy Secretary", "Secretary", 1.0);
        atMost(titles, soft, "Senior Procurement Officer", "Procurement Manager", 0.50);
        near(titles, soft, "Mayor", "City Manager", 0.0);
    }

    private static void emails() {
        StringMatcher emails = StringMatcher.forProfile(FieldProfile.EMAIL).build();

        near(emails, Algorithm.EMAIL_EXACT, " John.Smith@Example.org ", "john.smith@example.org", 1.0);
        near(emails, Algorithm.EMAIL_EXACT,
                "John Smith <john.smith@example.org>", "mailto:john.smith@example.org", 1.0);

        // One letter apart is a different mailbox, however alike the text looks.
        near(emails, Algorithm.EMAIL_EXACT, "john.smith@example.org", "joan.smith@example.org", 0.0);
        atLeast(emails, Algorithm.DAMERAU_LEVENSHTEIN, "john.smith@example.org", "joan.smith@example.org", 0.90);
        near(emails, Algorithm.EMAIL_DOMAIN, "john.smith@example.org", "joan.smith@example.org", 1.0);

        near(emails, Algorithm.EMAIL_LOCAL_PART, "john.smith@example.org", "john.smith@example.com", 1.0);
        near(emails, Algorithm.EMAIL_DOMAIN, "john.smith@example.org", "john.smith@example.com", 0.0);
        near(emails, Algorithm.EMAIL_DOMAIN, "john.smith@example.org", "john.smith@mail.example.org", 1.0);
        near(emails, Algorithm.EMAIL_EXACT, "john.smith@example.org", "john.smith@mail.example.org", 0.0);
        same("e-mail against a placeholder gives no scores",
                emails.score("john.smith@example.org", "N/A", EnumSet.allOf(Algorithm.class)), Map.of());
    }

    /** The contract of the result: one entry per selected algorithm that had something to compare. */
    private static void resultMap() {
        StringMatcher company = StringMatcher.forProfile(FieldProfile.COMPANY).build();
        Set<Algorithm> all = EnumSet.allOf(Algorithm.class);

        same("only the selected keys come back",
                company.score("Acme Inc", "Acme", EnumSet.of(Algorithm.JARO)).keySet(), EnumSet.of(Algorithm.JARO));
        same("no algorithms selected, no scores",
                company.score("Acme", "Acme", EnumSet.noneOf(Algorithm.class)), Map.of());
        same("null gives no scores", company.score(null, "Acme", all), Map.of());
        same("blank gives no scores", company.score("   ", "Acme", all), Map.of());
        same("a placeholder gives no scores", company.score("N/A", "Acme", all), Map.of());

        Map<Algorithm, Double> scores = company.score("Acme Inc", "Acme", all);
        check(scores.containsKey(Algorithm.EXACT) && !scores.containsKey(Algorithm.EMAIL_EXACT),
                "text keys are present and e-mail keys absent for values that are not addresses: " + scores);
        boolean readOnly = false;
        try {
            scores.put(Algorithm.EXACT, 0.0);
        } catch (UnsupportedOperationException expected) {
            readOnly = true;
        }
        check(readOnly, "the result map is read-only");

        same("prepared values score like raw strings",
                company.score(company.prepare("Acme Supply Co"), company.prepare("Acme Suply"), all),
                company.score("Acme Supply Co", "Acme Suply", all));
        near(company, Algorithm.EMAIL_EXACT, "j.doe@example.org", "J.Doe@Example.org", 1.0);
    }

    /**
     * With a master list, a word is counted once per entity. Twelve recorded spellings of one
     * entity must not make its name look like a common word.
     */
    private static void corpusCountedPerEntity() {
        List<String> zenith = new ArrayList<>();
        for (String suffix : List.of("", " Group", " Europe", " Asia", " Americas", " Trading", " Capital",
                " Logistics", " Research", " Ventures", " Foundation", " Head Office")) {
            zenith.add("Zenith Mining" + suffix);
        }
        List<List<String>> perEntity = new ArrayList<>();
        List<String> everySpelling = new ArrayList<>(zenith);
        perEntity.add(zenith);
        for (String name : SampleData.COMPANIES) {
            perEntity.add(List.of(name));
            everySpelling.add(name);
        }
        StringMatcher perEntityCounts = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpusGroupedByEntity(perEntity).build();
        StringMatcher perSpellingCounts = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpus(everySpelling).build();
        double grouped = score(perEntityCounts, Algorithm.SOFT_TFIDF, "Zenith Mining", "Zenith Works");
        double ungrouped = score(perSpellingCounts, Algorithm.SOFT_TFIDF, "Zenith Mining", "Zenith Works");
        check(grouped > ungrouped + 0.10, "a name shared by one entity's spellings keeps its weight when "
                + "counted per entity: " + grouped + " against " + ungrouped + " counted per spelling");
    }

    /** Every score is in [0, 1], is symmetric, and is 1 for a value compared with itself. */
    private static void randomComparisons() {
        Random random = new Random(42);
        String[] words = {"university", "of", "michigan", "michigen", "state", "dept", "department",
                "j", "john", "jon", "smith", "smyth", "vp", "director", "the", "inc", "xyz", "xya",
                "o'brien", "health", "care", "healthcare", "9", "district", "jos\u00E9", "U.S.", "&"};
        Set<Algorithm> all = EnumSet.allOf(Algorithm.class);
        for (FieldProfile profile : FieldProfile.values()) {
            List<String> values = new ArrayList<>();
            for (int i = 0; i < 300; i++) {
                StringBuilder sb = new StringBuilder();
                int count = 1 + random.nextInt(14);
                for (int k = 0; k < count; k++) {
                    sb.append(words[random.nextInt(words.length)]).append(random.nextInt(8) == 0 ? ", " : " ");
                }
                values.add(sb.toString());
            }
            values.add("john.smith@example.org");
            values.add("Jon.Smith@mail.example.org");
            values.add("");
            values.add(null);
            for (StringMatcher matcher : List.of(
                    StringMatcher.forProfile(profile).build(),
                    StringMatcher.forProfile(profile).corpus(values).build())) {
                for (int i = 0; i < 4000; i++) {
                    String x = values.get(random.nextInt(values.size()));
                    String y = random.nextInt(10) == 0 ? x : values.get(random.nextInt(values.size()));
                    Map<Algorithm, Double> xy = matcher.score(x, y, all);
                    Map<Algorithm, Double> yx = matcher.score(y, x, all);
                    String problem = xy.keySet().equals(yx.keySet()) ? null : "key sets differ";
                    for (Map.Entry<Algorithm, Double> e : xy.entrySet()) {
                        double v = e.getValue();
                        Double w = yx.get(e.getKey());
                        if (Double.isNaN(v) || v < 0 || v > 1) {
                            problem = e.getKey() + " out of range " + v;
                        } else if (w != null && Math.abs(v - w) > 1e-9) {
                            problem = e.getKey() + " not symmetric " + v + " vs " + w;
                        } else if (x != null && x.equals(y) && Math.abs(v - 1.0) > 1e-9) {
                            problem = e.getKey() + " self-score " + v;
                        }
                    }
                    check(problem == null, problem + ": " + profile + " [" + x + "] [" + y + "]");
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private static int[] points(String s) {
        return Similarities.codePoints(s);
    }

    private static List<String> tokens(String raw, FieldProfile profile) {
        return TextNormalizer.tokens(raw, profile, profile.defaultSynonyms());
    }

    private static String canonical(String raw) {
        EmailAddress address = EmailAddress.parse(raw);
        return address == null ? null : address.canonical();
    }

    /** NaN when the algorithm returned no score, which fails every comparison below. */
    private static double score(StringMatcher matcher, Algorithm algorithm, String left, String right) {
        Double value = matcher.score(left, right, EnumSet.of(algorithm)).get(algorithm);
        return value == null ? Double.NaN : value;
    }

    private static void atLeast(StringMatcher matcher, Algorithm algorithm, String left, String right,
            double minimum) {
        double value = score(matcher, algorithm, left, right);
        check(value >= minimum, describe(algorithm, left, right, value) + ", expected at least " + minimum);
    }

    private static void atMost(StringMatcher matcher, Algorithm algorithm, String left, String right,
            double maximum) {
        double value = score(matcher, algorithm, left, right);
        check(value <= maximum, describe(algorithm, left, right, value) + ", expected at most " + maximum);
    }

    private static void near(StringMatcher matcher, Algorithm algorithm, String left, String right,
            double expected) {
        double value = score(matcher, algorithm, left, right);
        check(Math.abs(value - expected) <= TOLERANCE,
                describe(algorithm, left, right, value) + ", expected " + expected);
    }

    private static void near(String what, double actual, double expected) {
        check(Math.abs(actual - expected) <= TOLERANCE, what + " = " + actual + ", expected " + expected);
    }

    private static void same(String what, Object actual, Object expected) {
        check(Objects.equals(actual, expected), what + ": got " + actual + ", expected " + expected);
    }

    private static String describe(Algorithm algorithm, String left, String right, double value) {
        return algorithm + " [" + left + "] [" + right + "] = " + value;
    }

    private static void check(boolean passed, String failure) {
        checks++;
        if (!passed) {
            FAILURES.add(failure);
        }
    }
}
