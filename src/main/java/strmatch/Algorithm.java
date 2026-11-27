package strmatch;

/**
 * Keys of the result map. Every score is a similarity in [0, 1]; 1 means "same".
 * A key is absent from the result when that algorithm had nothing to compare
 * (blank or placeholder input, or an unparsable e-mail address).
 */
public enum Algorithm {

    // ---- whole-string metrics: blind to which words carry information ----
    /** 1 when the normalized strings are equal, else 0. */
    EXACT,
    /** 1 - Levenshtein distance / longer length. */
    LEVENSHTEIN,
    /** As LEVENSHTEIN, but a swap of two adjacent characters counts as one edit. */
    DAMERAU_LEVENSHTEIN,
    JARO,
    /** Jaro with Winkler's common-prefix boost. Built for single short names. */
    JARO_WINKLER,
    /** Shared tokens / all tokens, exact tokens, every token counted equally. */
    TOKEN_JACCARD,

    // ---- information-weighted metrics: common words count for little ----
    /** Cosine of IDF-weighted token vectors; tokens must be identical to count. */
    TFIDF_COSINE,
    /** TFIDF_COSINE, but a token may also pair with a misspelled or abbreviated partner. */
    SOFT_TFIDF,
    /** Share of the better-covered side's weight that found a partner ("X" inside "X of Y"). */
    SOFT_TFIDF_CONTAINMENT,
    /** Cosine of IDF-weighted character trigrams, spaces ignored ("Health Care" = "Healthcare"). */
    TRIGRAM_TFIDF_COSINE,

    // ---- e-mail: an identifier, compared part by part and never fuzzily ----
    /** 1 when both addresses are the same mailbox, else 0. */
    EMAIL_EXACT,
    /** 1 when the part before the @ is the same, else 0. */
    EMAIL_LOCAL_PART,
    /** 1 when the domain is the same, or one is a sub-domain of the other, else 0. */
    EMAIL_DOMAIN
}
