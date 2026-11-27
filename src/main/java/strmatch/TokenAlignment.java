package strmatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pairs the tokens of two values one-to-one so that the weighted similarity is largest,
 * then scores the pairing as a cosine.
 *
 * This is SoftTFIDF (Cohen, Ravikumar, Fienberg 2003) with three changes:
 * <ul>
 * <li>One-to-one pairing. The original lets one token be matched twice, which can push the
 *     score above 1, and it is not symmetric (Moreau, Yvon, Cappe 2008).</li>
 * <li>A misspelled pair takes the LOWER of its two weights on both sides. A misspelling is
 *     rare, so its own IDF is high; treated as the common word it stands for, a typo in
 *     "university" costs as little as "university" is worth.</li>
 * <li>A second score, containment, for one value sitting inside the other.</li>
 * </ul>
 * With identical tokens only, the cosine is plain TF-IDF cosine.
 */
final class TokenAlignment {

    /** How two tokens may pair: not at all, as the same word misspelled, or as an abbreviation. */
    record Pairing(double similarity, boolean misspelling) {
        static final Pairing NONE = new Pairing(0.0, false);
        static final Pairing SAME = new Pairing(1.0, false);

        static Pairing misspelling(double similarity) {
            return new Pairing(similarity, true);
        }

        static Pairing abbreviation(double similarity) {
            return new Pairing(similarity, false);
        }
    }

    /** Up to this many tokens on the shorter side the best pairing is found exactly. */
    private static final int EXACT_SEARCH_LIMIT = 8;

    final double cosine;
    final double containment;

    private TokenAlignment(double cosine, double containment) {
        this.cosine = cosine;
        this.containment = containment;
    }

    /**
     * @param pairing pairing[i][j]: how token i of A may pair with token j of B
     * @param weightA information weight of each token of A, all positive
     * @param weightB information weight of each token of B, all positive
     */
    static TokenAlignment of(Pairing[][] pairing, double[] weightA, double[] weightB) {
        int n = weightA.length;
        int m = weightB.length;
        if (n < m) {
            Pairing[][] flipped = new Pairing[m][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < m; j++) {
                    flipped[j][i] = pairing[i][j];
                }
            }
            return of(flipped, weightB, weightA);
        }

        // Weight each side brings to a pair, and the value of making that pair.
        double[][] sideA = new double[n][m];
        double[][] sideB = new double[n][m];
        double[][] value = new double[n][m];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                boolean equalize = pairing[i][j].misspelling();
                sideA[i][j] = equalize ? Math.min(weightA[i], weightB[j]) : weightA[i];
                sideB[i][j] = equalize ? Math.min(weightA[i], weightB[j]) : weightB[j];
                value[i][j] = pairing[i][j].similarity() * sideA[i][j] * sideB[i][j];
            }
        }
        int[] partner = m <= EXACT_SEARCH_LIMIT ? exact(value, n, m) : greedy(value, n, m);

        double matched = 0;
        double squaresA = 0;
        double squaresB = 0;
        double coveredA = 0;
        double coveredB = 0;
        boolean[] pairedB = new boolean[m];
        for (int i = 0; i < n; i++) {
            int j = partner[i];
            if (j < 0) {
                squaresA += weightA[i] * weightA[i];
                continue;
            }
            double similarity = pairing[i][j].similarity();
            matched += value[i][j];
            squaresA += sideA[i][j] * sideA[i][j];
            squaresB += sideB[i][j] * sideB[i][j];
            coveredA += similarity * sideA[i][j] * sideA[i][j];
            coveredB += similarity * sideB[i][j] * sideB[i][j];
            pairedB[j] = true;
        }
        for (int j = 0; j < m; j++) {
            if (!pairedB[j]) {
                squaresB += weightB[j] * weightB[j];
            }
        }
        double cosine = matched / Math.sqrt(squaresA * squaresB);
        double containment = Math.max(coveredA / squaresA, coveredB / squaresB);
        return new TokenAlignment(Math.min(cosine, 1.0), Math.min(containment, 1.0));
    }

    /** Best one-to-one pairing by dynamic programming over subsets of the shorter side. */
    private static int[] exact(double[][] value, int n, int m) {
        int masks = 1 << m;
        double[][] best = new double[n + 1][masks];
        byte[][] choice = new byte[n][masks];
        for (int i = n - 1; i >= 0; i--) {
            for (int mask = 0; mask < masks; mask++) {
                double top = best[i + 1][mask];
                byte pick = -1;
                for (int j = 0; j < m; j++) {
                    if ((mask & (1 << j)) == 0 && value[i][j] > 0) {
                        double candidate = value[i][j] + best[i + 1][mask | (1 << j)];
                        if (candidate > top) {
                            top = candidate;
                            pick = (byte) j;
                        }
                    }
                }
                best[i][mask] = top;
                choice[i][mask] = pick;
            }
        }
        int[] partner = new int[n];
        int mask = 0;
        for (int i = 0; i < n; i++) {
            partner[i] = choice[i][mask];
            if (partner[i] >= 0) {
                mask |= 1 << partner[i];
            }
        }
        return partner;
    }

    /** For unusually long values: take the strongest remaining pair first. */
    private static int[] greedy(double[][] value, int n, int m) {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                if (value[i][j] > 0) {
                    pairs.add(new int[] {i, j});
                }
            }
        }
        pairs.sort((p, q) -> Double.compare(value[q[0]][q[1]], value[p[0]][p[1]]));
        int[] partner = new int[n];
        Arrays.fill(partner, -1);
        boolean[] taken = new boolean[m];
        for (int[] p : pairs) {
            if (partner[p[0]] < 0 && !taken[p[1]]) {
                partner[p[0]] = p[1];
                taken[p[1]] = true;
            }
        }
        return partner;
    }
}
