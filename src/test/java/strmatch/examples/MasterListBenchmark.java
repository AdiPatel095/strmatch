package strmatch.examples;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import strmatch.Algorithm;
import strmatch.FieldProfile;
import strmatch.StringMatcher;

/**
 * Benchmark and worked example of resolving a name against a master list: a synthetic list of
 * about 60,000 recorded company spellings mapped to about 8,500 entities. Measures an exact
 * lookup, a fuzzy lookup that scores every entry, and a fuzzy lookup that scores only the
 * entries sharing an informative word. The word index is built here, outside the library.
 */
public final class MasterListBenchmark {

    private static final String[] SYLLABLES = {"mar", "lo", "ken", "don", "bel", "ford", "ham", "ton",
            "wick", "shire", "port", "land", "field", "brook", "stone", "ridge", "wood", "dale", "mont",
            "clair", "ash", "bury", "green", "ville", "north", "haven", "lake", "view", "spring", "hill",
            "river", "side", "oak", "mead", "glen", "crest", "fair", "mount", "wes", "sal", "tor", "vin",
            "cas", "del", "ran", "sol", "tes", "mir", "nov", "pel"};
    private static final String[] SECTORS = {"Transportation", "Education", "Energy", "Health", "Finance",
            "Defense", "Justice", "Labor", "Agriculture", "Commerce", "Water", "Power", "Housing",
            "Tourism", "Environment", "Revenue", "Customs", "Police", "Parks", "Planning", "Procurement",
            "Telecommunications", "Mining", "Fisheries", "Trade", "Industry", "Culture", "Sports"};
    private static final String[] BUSINESS = {"Energy", "Logistics", "Systems", "Consulting",
            "Pharmaceuticals", "Holdings", "Industries", "Partners", "Technologies", "Solutions",
            "Engineering", "Construction", "Aerospace", "Foods", "Motors"};
    private static final String[] EXTRAS = {" - Office of Procurement", " Main Campus", " HQ",
            " Finance Dept", " (Accounts Payable)", " Regional Office"};

    /** A word found in more recorded spellings than this is not used to look entries up. */
    private static final int COMMON_WORD_LIMIT = 300;
    private static final Set<Algorithm> SOFT = EnumSet.of(Algorithm.SOFT_TFIDF);

    private static StringMatcher matcher;
    private static StringMatcher.Prepared[] prepared;
    private static int[] entityOf;
    private static Map<String, int[]> postings;
    private static String[][] wordsOfLength;
    private static int[][] masksOfLength;
    private static TreeSet<String> vocabulary;

    public static void main(String[] args) {
        Random random = new Random(7);

        // ---- synthetic master list: spelling -> entity
        List<String> places = new ArrayList<>(distinctPlaces(random, 6000));
        List<String> spellings = new ArrayList<>();
        List<Integer> entities = new ArrayList<>();
        List<List<String>> spellingsPerEntity = new ArrayList<>();
        Set<String> names = new HashSet<>();
        while (spellings.size() < 60_000) {
            String name = entityName(random, places);
            if (!names.add(name)) {
                continue;
            }
            int wanted = Math.min(60, 1 + (int) (-Math.log(1 - random.nextDouble()) * 6.5));
            Set<String> group = new LinkedHashSet<>();
            group.add(name);
            for (int attempt = 0; group.size() < wanted && attempt < wanted * 4; attempt++) {
                String variant = vary(name, random);
                group.add(random.nextInt(10) < 3 ? vary(variant, random) : variant);
            }
            for (String spelling : group) {
                spellings.add(spelling);
                entities.add(spellingsPerEntity.size());
            }
            spellingsPerEntity.add(new ArrayList<>(group));
        }
        int n = spellings.size();
        entityOf = entities.stream().mapToInt(Integer::intValue).toArray();

        // ---- one-time build
        long heapBefore = usedHeap();
        long t0 = System.nanoTime();
        matcher = StringMatcher.forProfile(FieldProfile.COMPANY)
                .corpusGroupedByEntity(spellingsPerEntity).build();
        long t1 = System.nanoTime();
        prepared = new StringMatcher.Prepared[n];
        Map<String, Integer> exact = new HashMap<>();
        int conflicts = 0;
        for (int i = 0; i < n; i++) {
            prepared[i] = matcher.prepare(spellings.get(i));
            Integer earlier = exact.putIfAbsent(prepared[i].normalized(), entityOf[i]);
            if (earlier != null && earlier != entityOf[i]) {
                conflicts++;
            }
        }
        long t2 = System.nanoTime();
        Map<String, List<Integer>> postingLists = new HashMap<>();
        for (int i = 0; i < n; i++) {
            for (String word : new HashSet<>(prepared[i].tokens())) {
                postingLists.computeIfAbsent(word, w -> new ArrayList<>()).add(i);
            }
        }
        postings = new HashMap<>();
        vocabulary = new TreeSet<>(postingLists.keySet());
        Map<Integer, List<String>> byLength = new HashMap<>();
        for (Map.Entry<String, List<Integer>> e : postingLists.entrySet()) {
            postings.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).toArray());
            byLength.computeIfAbsent(e.getKey().length(), k -> new ArrayList<>()).add(e.getKey());
        }
        int longest = vocabulary.stream().mapToInt(String::length).max().orElse(0);
        wordsOfLength = new String[longest + 3][];
        masksOfLength = new int[longest + 3][];
        for (int length = 0; length < wordsOfLength.length; length++) {
            List<String> words = byLength.getOrDefault(length, List.of());
            wordsOfLength[length] = words.toArray(new String[0]);
            masksOfLength[length] = words.stream().mapToInt(MasterListBenchmark::letterMask).toArray();
        }
        postingLists = null;
        long t3 = System.nanoTime();
        long heapAfter = usedHeap();

        System.out.printf("master list: %,d recorded spellings, %,d entities, %,d distinct cleaned keys, "
                + "%,d distinct words%n", n, spellingsPerEntity.size(), exact.size(), vocabulary.size());
        System.out.printf("cleaned keys pointing at two entities: %,d%n", conflicts);
        System.out.printf("one-time build: word weights %.0f ms, cleaned values and exact-lookup map %.0f ms, "
                + "word index %.0f ms; about %d MB heap in total%n",
                (t1 - t0) / 1e6, (t2 - t1) / 1e6, (t3 - t2) / 1e6, (heapAfter - heapBefore) / (1024 * 1024));

        // ---- queries: a recorded spelling with one fresh change, not itself in the list
        List<String> queries = new ArrayList<>();
        List<Integer> expected = new ArrayList<>();
        int exactHits = 0;
        int drawn = 0;
        while (queries.size() < 2000) {
            int pick = random.nextInt(n);
            String query = vary(spellings.get(pick), random);
            drawn++;
            if (exact.containsKey(matcher.prepare(query).normalized())) {
                exactHits++;
                continue;
            }
            queries.add(query);
            expected.add(entityOf[pick]);
        }
        System.out.printf("%,d changed spellings drawn: %,d resolved by the exact lookup alone, "
                + "%,d left for the fuzzy lookup%n", drawn, exactHits, queries.size());

        // ---- exact lookup
        long sink = 0;
        for (int round = 0; round < 6; round++) {
            long start = System.nanoTime();
            for (String spelling : spellings) {
                sink += exact.get(matcher.prepare(spelling).normalized());
            }
            if (round == 5) {
                System.out.printf("exact lookup (clean the text + hash lookup): %.2f microseconds each%n",
                        (System.nanoTime() - start) / 1000.0 / n);
            }
        }

        // ---- fuzzy lookup through the word index
        int[] indexed = new int[queries.size()];
        long scored = 0;
        for (int round = 0; round < 3; round++) {
            scored = 0;
            long start = System.nanoTime();
            for (int q = 0; q < queries.size(); q++) {
                StringMatcher.Prepared query = matcher.prepare(queries.get(q));
                int[] candidates = candidates(query);
                scored += candidates.length;
                indexed[q] = best(query, candidates);
            }
            if (round == 2) {
                System.out.printf("fuzzy lookup, word index: %.3f ms each, %.0f entries scored on average%n",
                        (System.nanoTime() - start) / 1e6 / queries.size(), (double) scored / queries.size());
            }
        }

        // ---- fuzzy lookup scoring every entry, on a sample
        int sample = 150;
        int[] all = new int[n];
        for (int i = 0; i < n; i++) {
            all[i] = i;
        }
        int agree = 0;
        int bruteRight = 0;
        long start = System.nanoTime();
        for (int q = 0; q < sample; q++) {
            int brute = best(matcher.prepare(queries.get(q)), all);
            agree += brute == indexed[q] ? 1 : 0;
            bruteRight += brute == expected.get(q) ? 1 : 0;
        }
        System.out.printf("fuzzy lookup, every entry scored: %.1f ms each%n",
                (System.nanoTime() - start) / 1e6 / sample);
        System.out.printf("same top entity as scoring every entry: %d of %d%n", agree, sample);
        int indexRight = 0;
        for (int q = 0; q < queries.size(); q++) {
            indexRight += indexed[q] == expected.get(q) ? 1 : 0;
        }
        System.out.printf("top entity is the intended one: word index %d of %d, every entry %d of %d%n",
                indexRight, queries.size(), bruteRight, sample);
        System.out.println("(checksum " + sink + ")");
    }

    /** The entity of the best-scoring entry; -1 when nothing scores above zero. */
    private static int best(StringMatcher.Prepared query, int[] candidates) {
        double top = 0;
        int entity = -1;
        for (int id : candidates) {
            double score = matcher.score(query, prepared[id], SOFT).getOrDefault(Algorithm.SOFT_TFIDF, 0.0);
            if (score > top || (score == top && score > 0 && entityOf[id] < entity)) {
                top = score;
                entity = entityOf[id];
            }
        }
        return entity;
    }

    /**
     * Entries that share an informative word with the query, exactly or within the typo budget.
     * A common word, or a misspelling of one ("univeristy"), is not informative: the library
     * gives it the common word's low weight, so it cannot carry a match on its own.
     */
    private static int[] candidates(StringMatcher.Prepared query) {
        Set<String> words = new LinkedHashSet<>(query.tokens());
        Map<String, List<String>> similar = new HashMap<>();
        BitSet hits = new BitSet(prepared.length);
        for (String word : words) {
            List<String> near = similarWords(word);
            similar.put(word, near);
            boolean common = frequency(word) > COMMON_WORD_LIMIT;
            for (String other : near) {
                common |= frequency(other) > COMMON_WORD_LIMIT;
            }
            if (common) {
                continue;
            }
            add(hits, word);
            for (String other : near) {
                add(hits, other);
            }
        }
        if (hits.isEmpty()) {
            // Only common words ("State University"): fall back to the rarest one, or its near spellings.
            String rarest = null;
            for (String word : words) {
                List<String> options = new ArrayList<>(similar.get(word));
                options.add(word);
                for (String option : options) {
                    if (frequency(option) > 0 && (rarest == null || frequency(option) < frequency(rarest))) {
                        rarest = option;
                    }
                }
            }
            if (rarest != null) {
                add(hits, rarest);
            }
        }
        return hits.stream().toArray();
    }

    private static void add(BitSet hits, String word) {
        int[] ids = postings.get(word);
        if (ids != null) {
            for (int id : ids) {
                hits.set(id);
            }
        }
    }

    private static int frequency(String word) {
        int[] ids = postings.get(word);
        return ids == null ? 0 : ids.length;
    }

    /** Other words in the list that the library could pair with this one: a typo or a shortening. */
    private static List<String> similarWords(String word) {
        List<String> out = new ArrayList<>();
        if (word.length() <= 2 || word.chars().anyMatch(Character::isDigit)) {
            return out;
        }
        int mask = letterMask(word);
        int last = Math.min(word.length() + 2, wordsOfLength.length - 1);
        for (int length = Math.max(3, word.length() - 2); length <= last; length++) {
            int allowed = Math.min(length, word.length()) <= 5 ? 1 : 2;
            if (Math.abs(length - word.length()) > allowed) {
                continue;
            }
            String[] words = wordsOfLength[length];
            int[] masks = masksOfLength[length];
            for (int i = 0; i < words.length; i++) {
                // One edit changes which letters are present by at most two, so most words
                // are ruled out by comparing two integers, before any edit distance is computed.
                if (Integer.bitCount(mask ^ masks[i]) <= 2 * allowed
                        && !words[i].equals(word) && osa(word, words[i]) <= allowed) {
                    out.add(words[i]);
                }
            }
        }
        if (word.length() >= 4) {
            for (String longer : vocabulary.subSet(word, false, word + Character.MAX_VALUE, true)) {
                out.add(longer);                                   // "mich" -> "michigan"
            }
            for (int cut = 4; cut < word.length(); cut++) {
                if (vocabulary.contains(word.substring(0, cut))) {
                    out.add(word.substring(0, cut));               // "michigan" -> "mich"
                }
            }
        }
        return out;
    }

    /** One bit per letter present in the word. */
    private static int letterMask(String word) {
        int mask = 0;
        for (int i = 0; i < word.length(); i++) {
            mask |= 1 << (word.charAt(i) % 32);
        }
        return mask;
    }

    private static int osa(String a, String b) {
        int[] prev2 = new int[b.length() + 1];
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    v = Math.min(v, prev2[j - 2] + 1);
                }
                cur[j] = v;
            }
            int[] t = prev2;
            prev2 = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    // ---------------------------------------------------------------- synthetic data

    private static Set<String> distinctPlaces(Random random, int count) {
        Set<String> places = new LinkedHashSet<>();
        while (places.size() < count) {
            StringBuilder sb = new StringBuilder();
            for (int i = 2 + random.nextInt(2); i > 0; i--) {
                sb.append(SYLLABLES[random.nextInt(SYLLABLES.length)]);
            }
            places.add(Character.toUpperCase(sb.charAt(0)) + sb.substring(1));
        }
        return places;
    }

    private static String entityName(Random random, List<String> places) {
        String place = places.get(random.nextInt(places.size()));
        String sector = SECTORS[random.nextInt(SECTORS.length)];
        return switch (random.nextInt(10)) {
            case 0 -> "University of " + place;
            case 1 -> place + " State University";
            case 2 -> place + " College";
            case 3 -> place + " Department of " + sector;
            case 4 -> "City of " + place;
            case 5 -> place + " County";
            case 6 -> "Ministry of " + sector + " of " + place;
            case 7 -> place + " " + places.get(random.nextInt(places.size())) + " "
                    + BUSINESS[random.nextInt(BUSINESS.length)] + " Inc";
            case 8 -> place + " " + sector + " Authority";
            default -> place + " Tribal Council";
        };
    }

    /** One change of the kind free-text entry produces. */
    private static String vary(String s, Random random) {
        switch (random.nextInt(9)) {
            case 0:
                return "The " + s;
            case 1:
                return s + (random.nextBoolean() ? ", Inc." : " LLC");
            case 2:
                return s.replace("University", "Univ.").replace("Department", "Dept");
            case 3:
                return s.toUpperCase(Locale.ROOT);
            case 4:
                return s.replace(" of ", " ");
            case 5:
                return s + EXTRAS[random.nextInt(EXTRAS.length)];
            case 6:
                if (s.startsWith("University of ")) {
                    return s.substring("University of ".length()) + " University";
                }
                return typo(s, random);
            default:
                return typo(s, random);
        }
    }

    private static String typo(String s, Random random) {
        String[] words = s.split(" ");
        List<Integer> long5 = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            if (words[i].length() >= 5 && words[i].chars().allMatch(Character::isLetter)) {
                long5.add(i);
            }
        }
        if (long5.isEmpty()) {
            return s;
        }
        int w = long5.get(random.nextInt(long5.size()));
        StringBuilder word = new StringBuilder(words[w]);
        int at = 1 + random.nextInt(word.length() - 2);
        char letter = (char) ('a' + random.nextInt(26));
        switch (random.nextInt(4)) {
            case 0 -> {
                char c = word.charAt(at);
                word.setCharAt(at, word.charAt(at + 1));
                word.setCharAt(at + 1, c);
            }
            case 1 -> word.deleteCharAt(at);
            case 2 -> word.setCharAt(at, letter);
            default -> word.insert(at, letter);
        }
        words[w] = word.toString();
        return String.join(" ", words);
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        for (int i = 0; i < 3; i++) {
            runtime.gc();
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
