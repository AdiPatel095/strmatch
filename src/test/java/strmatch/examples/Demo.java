package strmatch.examples;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import strmatch.Algorithm;
import strmatch.FieldProfile;
import strmatch.StringMatcher;

/** Prints scores for representative pairs of each field type, then times prepared comparisons. */
public final class Demo {

    private Demo() { }

    public static void main(String[] args) {
        companies();
        people();
        titles();
        emails();
        timing();
    }

    private static void companies() {
        StringMatcher matcher = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpus(SampleData.COMPANIES).build();
        Set<Algorithm> algorithms = EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.SOFT_TFIDF_CONTAINMENT,
                Algorithm.TFIDF_COSINE, Algorithm.TRIGRAM_TFIDF_COSINE, Algorithm.TOKEN_JACCARD,
                Algorithm.JARO_WINKLER, Algorithm.LEVENSHTEIN);
        String[][] pairs = {
                {"University of XYZ", "University of XYZ"},
                {"University of XYZ", "University of XYA"},
                {"University of XYZ", "University of ABX"},
                {"University of Michigan", "University of Michigen"},
                {"University of Michigan", "Univeristy of Michigan"},
                {"University of Michigan", "Univ. of Michigan"},
                {"University of Michigan", "The University of Michigan, Inc."},
                {"University of Michigan", "Michigan"},
                {"University of Michigan", "University"},
                {"University of Michigan", "University of Minnesota"},
                {"University of Michigan", "Michigan State University"},
                {"Department of Transportation", "Dept of Transportaton"},
                {"Department of Transportation", "Department of Education"},
                {"Stanford University", "Stamford University"},
                {"Stanford University", "Standford University"},
                {"Fabrikam Energy Services", "Fabrikam Energy Svcs LLC"},
                {"Contoso Health Care", "Contoso Healthcare"},
                {"School District 9", "School District 6"},
        };
        print("COMPANY (IDF from a 53-name sample corpus)", matcher, algorithms, pairs);

        StringMatcher noCorpus = StringMatcher.forProfile(FieldProfile.COMPANY).build();
        print("COMPANY (no corpus, built-in low-value word list)", noCorpus,
                EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.JARO_WINKLER),
                new String[][] {
                        {"University of XYZ", "University of XYA"},
                        {"University of XYZ", "University of ABX"},
                        {"University of Michigan", "University of Michigen"},
                        {"University of Michigan", "University of Minnesota"},
                });
    }

    private static void people() {
        StringMatcher matcher = StringMatcher.forProfile(FieldProfile.PERSON_NAME).build();
        Set<Algorithm> algorithms = EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.SOFT_TFIDF_CONTAINMENT,
                Algorithm.JARO_WINKLER, Algorithm.LEVENSHTEIN);
        String[][] pairs = {
                {"John Smith", "John Smith"},
                {"John Smith", "Smith, John"},
                {"John Smith", "Dr. John A. Smith Jr."},
                {"John Smith", "J. Smith"},
                {"John Smith", "Jon Smith"},
                {"John Smith", "Jonh Smith"},
                {"John Smith", "John Smyth"},
                {"Robert Johnson", "Bob Johnson"},
                {"Robert Johnson", "Rob Johnson"},
                {"Katherine O'Brien", "Kathy OBrien"},
                {"Christopher Nguyen", "Chris Nguyen"},
                {"Sam Jones", "Samantha Jones"},
                {"John A. Smith", "Smith, John Andrew"},
                {"John A. Smith", "John B. Smith"},
                {"John Smith", "Joan Smith"},
                {"John Smith", "Jane Smith"},
                {"John Smith", "John Smithson"},
                {"John Smith", "Mary Jones"},
        };
        print("PERSON NAME (no corpus)", matcher, algorithms, pairs);
    }

    private static void titles() {
        StringMatcher matcher = StringMatcher.forProfile(FieldProfile.TITLE).build();
        Set<Algorithm> algorithms = EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.SOFT_TFIDF_CONTAINMENT,
                Algorithm.JARO_WINKLER, Algorithm.LEVENSHTEIN);
        String[][] pairs = {
                {"Vice President of Procurement", "VP, Procurement"},
                {"Chief Financial Officer", "CFO"},
                {"Director of Public Works", "Dir. Public Works"},
                {"Director of Public Works", "Public Works Director"},
                {"Procurement Officer", "Procurment Officer"},
                {"Deputy Secretary", "Secretary"},
                {"Senior Procurement Officer", "Procurement Manager"},
                {"Mayor", "City Manager"},
        };
        print("TITLE (no corpus)", matcher, algorithms, pairs);
    }

    private static void emails() {
        StringMatcher matcher = StringMatcher.forProfile(FieldProfile.EMAIL).build();
        Set<Algorithm> algorithms = EnumSet.of(Algorithm.EMAIL_EXACT, Algorithm.EMAIL_LOCAL_PART,
                Algorithm.EMAIL_DOMAIN, Algorithm.DAMERAU_LEVENSHTEIN, Algorithm.JARO_WINKLER);
        String[][] pairs = {
                {" John.Smith@Example.org ", "john.smith@example.org"},
                {"John Smith <john.smith@example.org>", "mailto:john.smith@example.org"},
                {"john.smith@example.org", "joan.smith@example.org"},
                {"john.smith@example.org", "jsmith@example.org"},
                {"john.smith@example.org", "john.smith@example.com"},
                {"john.smith@example.org", "john.smith@mail.example.org"},
                {"john.smith@example.org", "N/A"},
        };
        print("EMAIL", matcher, algorithms, pairs);
    }

    private static void print(String title, StringMatcher matcher, Set<Algorithm> algorithms, String[][] pairs) {
        System.out.println();
        System.out.println("== " + title + " ==");
        StringBuilder header = new StringBuilder(String.format("%-36s %-36s", "left", "right"));
        for (Algorithm a : algorithms) {
            header.append(String.format(" %12.12s", shortName(a)));
        }
        System.out.println(header);
        for (String[] pair : pairs) {
            Map<Algorithm, Double> scores = matcher.score(pair[0], pair[1], algorithms);
            StringBuilder row = new StringBuilder(String.format("%-36s %-36s", pair[0], pair[1]));
            for (Algorithm a : algorithms) {
                Double value = scores.get(a);
                row.append(value == null ? String.format(" %12s", "-") : String.format(" %12.3f", value));
            }
            System.out.println(row);
        }
    }

    private static String shortName(Algorithm a) {
        return switch (a) {
            case SOFT_TFIDF_CONTAINMENT -> "SOFT_CONTAIN";
            case TRIGRAM_TFIDF_COSINE -> "TRIGRAM_IDF";
            case DAMERAU_LEVENSHTEIN -> "DAMERAU_LEV";
            case EMAIL_LOCAL_PART -> "EMAIL_LOCAL";
            default -> a.name();
        };
    }

    /** One prepared value against every prepared corpus name: the shape of a candidate scan. */
    private static void timing() {
        StringMatcher matcher = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpus(SampleData.COMPANIES).build();
        Set<Algorithm> algorithms = EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.SOFT_TFIDF_CONTAINMENT,
                Algorithm.TRIGRAM_TFIDF_COSINE);
        List<StringMatcher.Prepared> candidates = SampleData.COMPANIES.stream().map(matcher::prepare).toList();
        StringMatcher.Prepared query = matcher.prepare("Univeristy of Michigen Health System");
        double sink = 0;
        long pairs = 0;
        long start = 0;
        for (int round = 0; round < 6000; round++) {
            if (round == 1000) {                          // the first rounds warm the JIT up
                start = System.nanoTime();
                pairs = 0;
            }
            for (StringMatcher.Prepared candidate : candidates) {
                sink += matcher.score(query, candidate, algorithms).get(Algorithm.SOFT_TFIDF);
                pairs++;
            }
        }
        double micros = (System.nanoTime() - start) / 1000.0 / pairs;
        System.out.println();
        System.out.println("== TIMING ==");
        System.out.printf("%d prepared pairs, 3 algorithms each: %.2f microseconds per pair (checksum %.1f)%n",
                pairs, micros, sink);
    }
}
