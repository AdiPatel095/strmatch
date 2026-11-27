package strmatch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Document frequencies over the DISTINCT values of one field (for example every distinct
 * company name found in the two systems being matched). A token that appears in many
 * names ("university") gets a weight near zero; a token seen once or never gets the most.
 */
final class CorpusStats {

    private final int documents;
    private final Map<String, Integer> tokenDf = new HashMap<>();
    private final Map<String, Integer> trigramDf = new HashMap<>();

    /**
     * @param documents each document is counted once: a single value, or every alias of one
     *                  entity. Counting per entity keeps an entity with 200 recorded spellings
     *                  from making its own name look like a common word.
     */
    CorpusStats(Collection<? extends Collection<List<String>>> documents) {
        int count = 0;
        for (Collection<List<String>> document : documents) {
            Set<String> tokens = new HashSet<>();
            Set<String> grams = new HashSet<>();
            for (List<String> value : document) {
                if (!value.isEmpty()) {
                    tokens.addAll(value);
                    grams.addAll(trigrams(String.join("", value)));
                }
            }
            if (tokens.isEmpty()) {
                continue;
            }
            count++;
            for (String token : tokens) {
                tokenDf.merge(token, 1, Integer::sum);
            }
            for (String gram : grams) {
                trigramDf.merge(gram, 1, Integer::sum);
            }
        }
        this.documents = count;
    }

    int tokenDf(String token) {
        return tokenDf.getOrDefault(token, 0);
    }

    double tokenIdf(String token) {
        return idf(tokenDf(token));
    }

    double trigramIdf(String gram) {
        return idf(trigramDf.getOrDefault(gram, 0));
    }

    /** BM25 form of IDF: always positive, finite for unseen terms, near zero for ubiquitous ones. */
    private double idf(int df) {
        return Math.log(1.0 + (documents - df + 0.5) / (df + 0.5));
    }

    static List<String> trigrams(String compact) {
        if (compact.length() <= 3) {
            return List.of(compact);
        }
        List<String> grams = new ArrayList<>(compact.length() - 2);
        for (int i = 0; i + 3 <= compact.length(); i++) {
            grams.add(compact.substring(i, i + 3));
        }
        return grams;
    }
}
