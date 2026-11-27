# strmatch

A small Java 17 library that scores how alike two free-text values are: company names, person names, job titles and e-mail addresses. It has no dependencies. The library and its checks use only the Java standard library.

You pass two values and the set of algorithms you want. You get back one score per algorithm, each between 0 and 1, and combine them however your application needs.

```java
StringMatcher company = StringMatcher.forProfile(FieldProfile.COMPANY)
        .corpus(allDistinctCompanyNames)     // optional: weights each word by how rare it is
        .build();

Map<Algorithm, Double> scores = company.score(
        "University of Michigan", "Univ. of Michigen",
        EnumSet.of(Algorithm.SOFT_TFIDF, Algorithm.JARO_WINKLER));
```

## The problem it solves

Edit distance and Jaro-Winkler compare characters. Two names that share common words therefore look alike even when the one word that identifies them is different. `SOFT_TFIDF` weights each word by how rare it is, and still accepts a typo inside a word:

| Left | Right | `JARO_WINKLER` | `SOFT_TFIDF` |
|---|---|---|---|
| University of XYZ | University of XYA (typo) | 0.976 | 0.685 |
| University of XYZ | University of ABX (different) | 0.953 | 0.056 |
| Stanford University | Standford University (typo) | 0.969 | 0.902 |
| Stanford University | Stamford University (different) | 0.930 | 0.122 |
| John Smith | Jon Smith (typo) | 0.973 | 0.967 |
| John Smith | Joan Smith (different) | 0.947 | 0.500 |

The company rows take their word weights from the 53 sample names in `SampleData`, which contain both "Stanford" and "Stamford".

## Using it

Build one matcher per field and reuse it. A matcher is immutable and safe to share between threads.

```java
StringMatcher company = StringMatcher.forProfile(FieldProfile.COMPANY)
        .corpus(allDistinctCompanyNames)
        .synonym("dot", "department", "of", "transportation")   // your own abbreviations
        .build();
StringMatcher person = StringMatcher.forProfile(FieldProfile.PERSON_NAME).build();
StringMatcher email = StringMatcher.forProfile(FieldProfile.EMAIL).build();

// One value against many candidates: clean each value once.
StringMatcher.Prepared left = company.prepare(leftValue);
for (StringMatcher.Prepared candidate : preparedCandidates) {
    Map<Algorithm, Double> scores = company.score(left, candidate, algorithms);
}
```

| Builder option | Effect |
|---|---|
| `corpus(values)` | The distinct values of this field that you hold. Turns on rarity (IDF) weights. Without it, a short built-in list of low-value words is used. |
| `corpusGroupedByEntity(lists)` | The same for a master list: one list of recorded spellings per entity, so a word is counted once per entity. |
| `synonym(token, canonical...)` | Rewrites a word before comparison. |
| `attestedMinDf(n)` | Two different words that each occur in at least `n` corpus values are two words, not a typo of each other. Default 3; 0 turns it off. Not applied to person names. |

The result map is read-only. A key is missing when that algorithm had nothing to compare: a null, blank or placeholder value (`N/A`, `unknown`, `TBD` and similar), or, for the e-mail keys, text that is not an e-mail address. Scores are symmetric, and 1 when the two cleaned values are equal.

## Field profiles

Every profile lower-cases the text, removes accents, turns punctuation into spaces, reads `&` as "and" and joins apostrophes (`O'Brien` becomes `obrien`). Outside person names, a dotted acronym such as `U.S.` is read as one word. The profile adds the rest:

| Profile | What it adds |
|---|---|
| `COMPANY` | Drops a leading "The" and trailing legal forms (Inc, LLC, Ltd, GmbH and others). Expands common abbreviations (Univ, Dept, Svcs and others). |
| `PERSON_NAME` | Drops honorifics and suffixes (Dr, Jr, PhD and others). Reads "Family, Given". Treats the last word as the family name. Maps common nicknames (Bob to Robert). An initial or a shortening may stand for a given name, never for a family name. |
| `TITLE` | Expands title abbreviations (VP, CFO, Dir, Mgr and others). |
| `EMAIL` | Parses the address out of forms such as `Name <address>` and `mailto:address`, ignoring case and surrounding spaces. |
| `GENERIC` | The shared cleaning only. |

## Algorithms

Every algorithm runs on the cleaned text, so "Univ. of Michigan" and "The University of Michigan, Inc." are equal for all of them.

| Key | What it measures |
|---|---|
| `EXACT` | 1 when the cleaned values are equal, otherwise 0. |
| `LEVENSHTEIN` | 1 minus the edit distance divided by the longer length. |
| `DAMERAU_LEVENSHTEIN` | The same, with a swap of two adjacent characters counted as one edit (optimal string alignment). |
| `JARO`, `JARO_WINKLER` | Jaro similarity, and Jaro with Winkler's bonus for a shared prefix (scale 0.1, up to 4 characters, applied above a Jaro score of 0.7). |
| `TOKEN_JACCARD` | Shared words divided by all words. Every word counts the same. |
| `TFIDF_COSINE` | Cosine of the rarity-weighted word vectors. Words must be identical to count. |
| `SOFT_TFIDF` | As `TFIDF_COSINE`, but a word may also pair with a misspelled or abbreviated partner. |
| `SOFT_TFIDF_CONTAINMENT` | The share of the better-covered side's weight that found a partner. It is 1 when one value sits inside the other ("Michigan" in "University of Michigan"). |
| `TRIGRAM_TFIDF_COSINE` | Cosine of rarity-weighted three-character pieces with spaces ignored, so "Health Care" equals "Healthcare". |
| `EMAIL_EXACT` | 1 when both addresses are the same mailbox, otherwise 0. |
| `EMAIL_LOCAL_PART` | 1 when the part before the `@` is the same. |
| `EMAIL_DOMAIN` | 1 when the domain is the same, or one is a sub-domain of the other. |

The word-based keys ignore word order; the character-based keys do not. An e-mail address is an identifier, so compare it with the three `EMAIL_` keys: one letter of difference is a different mailbox, however similar the text looks. The e-mail keys can be requested from a matcher of any profile.

## How `SOFT_TFIDF` works

It is SoftTFIDF (Cohen, Ravikumar and Fienberg) with three changes: words are paired one-to-one, a misspelled pair uses the lower of its two weights, and a containment score is reported next to the cosine.

1. **Word weights.** With a corpus, a word's weight is `ln(1 + (N - df + 0.5) / (df + 0.5))`, where `N` is the number of values (or entities) and `df` the number that contain the word. Without a corpus, stop words weigh 0.1, generic organisation words (company profile only) 0.3, and every other word 1. An initial in a person name carries half its weight.
2. **Which different words may pair** (company, title, generic):
   - a word containing a digit never pairs with a different word ("District 9" is not "District 6");
   - two words that are both well attested in the corpus never pair;
   - if one word is the start of the other and has at least 4 characters, they pair as an abbreviation at 0.85;
   - otherwise the shorter word sets a typo budget: none up to 2 characters, one edit up to 5, two edits beyond. The pair scores 1 minus the edits divided by the longer length.
3. **Person names.** An initial pairs with a given name that starts with it at 0.7, and a shortening of 3 or more characters at 0.85. A misspelling needs at most one edit (two when the shorter part has more than 7 characters) and a Jaro-Winkler score of at least 0.88.
4. **Pairing.** Each word pairs with at most one word on the other side, chosen to maximise the total. The search is exact when the shorter value has up to 8 words and greedy beyond that. The original SoftTFIDF lets one word be matched twice, which makes it asymmetric and lets the score pass 1 (Moreau, Yvon and Cappé).
5. **A misspelled pair uses the lower of its two weights.** A misspelling is rare, so its own weight is high. Treated as the common word it stands for, a typo in "University" costs as little as "University" is worth: "Univeristy of Michigan" scores 0.990.
6. **Scores.** The cosine of the paired weights is `SOFT_TFIDF`. `SOFT_TFIDF_CONTAINMENT` is the paired share of the better-covered side.

The numbers above (0.85, 0.7, 0.88, the typo budgets) are starting values. Tune them against reviewed pairs from your own data; they are constants at the top of `StringMatcher`.

## Sample scores

These come from `Demo`. Company weights use the 53-name sample list.

| Left | Right | `JARO_WINKLER` | `SOFT_TFIDF` | `SOFT_TFIDF_CONTAINMENT` | `TRIGRAM_TFIDF_COSINE` |
|---|---|---|---|---|---|
| University of Michigan | University of Michigen | 0.982 | 0.890 | 0.890 | 0.671 |
| University of Michigan | Univeristy of Michigan | 0.991 | 0.990 | 0.990 | 0.708 |
| University of Michigan | The University of Michigan, Inc. | 1.000 | 1.000 | 1.000 | 1.000 |
| University of Michigan | Michigan | 0.393 | 0.938 | 1.000 | 0.804 |
| University of Michigan | University | 0.891 | 0.311 | 1.000 | 0.310 |
| University of Michigan | University of Minnesota | 0.909 | 0.105 | 0.121 | 0.304 |
| University of Michigan | Michigan State University | 0.536 | 0.843 | 0.976 | 0.701 |
| Department of Transportation | Dept of Transportaton | 0.993 | 0.943 | 0.943 | 0.845 |
| Department of Transportation | Department of Education | 0.880 | 0.203 | 0.203 | 0.346 |
| Contoso Health Care | Contoso Healthcare | 0.989 | 0.717 | 0.905 | 1.000 |
| School District 9 | School District 6 | 0.976 | 0.667 | 0.667 | 0.886 |

| Left | Right | `JARO_WINKLER` | `SOFT_TFIDF` |
|---|---|---|---|
| John Smith | Smith, John | 1.000 | 1.000 |
| John Smith | Dr. John A. Smith Jr. | 0.967 | 0.943 |
| John Smith | J. Smith | 0.781 | 0.854 |
| John Smith | John Smyth | 0.960 | 0.947 |
| Robert Johnson | Bob Johnson | 1.000 | 1.000 |
| Robert Johnson | Rob Johnson | 0.950 | 0.925 |
| Sam Jones | Samantha Jones | 0.865 | 0.925 |
| John A. Smith | John B. Smith | 0.967 | 0.889 |
| John Smith | Jane Smith | 0.880 | 0.500 |
| John Smith | John Smithson | 0.954 | 0.500 |
| John Smith | Mary Jones | 0.422 | 0.000 |
| Vice President of Procurement | VP, Procurement | 0.968 | 0.998 |
| Chief Financial Officer | CFO | 1.000 | 1.000 |
| Director of Public Works | Public Works Director | 0.570 | 0.998 |
| Procurement Officer | Procurment Officer | 0.934 | 0.955 |
| Deputy Secretary | Secretary | 0.706 | 0.707 |
| Senior Procurement Officer | Procurement Manager | 0.633 | 0.408 |
| Mayor | City Manager | 0.450 | 0.000 |

| Left | Right | `DAMERAU_LEVENSHTEIN` | `EMAIL_EXACT` | `EMAIL_LOCAL_PART` | `EMAIL_DOMAIN` |
|---|---|---|---|---|---|
| `John Smith <john.smith@example.org>` | `mailto:john.smith@example.org` | 1.000 | 1 | 1 | 1 |
| `john.smith@example.org` | `joan.smith@example.org` | 0.955 | 0 | 0 | 1 |
| `john.smith@example.org` | `jsmith@example.org` | 0.818 | 0 | 0 | 1 |
| `john.smith@example.org` | `john.smith@example.com` | 0.864 | 0 | 1 | 0 |
| `john.smith@example.org` | `john.smith@mail.example.org` | 0.815 | 0 | 1 | 1 |
| `john.smith@example.org` | `N/A` | no score | no score | no score | no score |

## Matching against a master list

If you keep a list that maps every spelling you have seen to a known entity, resolve each side to an entity and compare the entities. That is what tells "University of Michigan" from "Michigan State University", which score 0.843 as plain text.

1. Build the matcher with `corpusGroupedByEntity(...)`. Counting a word once per entity keeps an entity with many recorded spellings from making its own name look like a common word.
2. Key every recorded spelling by `matcher.prepare(spelling).normalized()` and look a new value up by the same key. Most values that differ only in case, punctuation, legal form or a known abbreviation are found here.
3. For a value that is not found, score it against the entries that share an informative word with it, and take the best entity above your own threshold. Do not score every entry.
4. Fall back to comparing the two strings when either side cannot be resolved.

`MasterListBenchmark` builds such a word index outside the library and measures it on a synthetic list of 60,000 recorded spellings for 8,555 entities:

| Step | Measured |
|---|---|
| One-time build: word weights, cleaned values, word index | 0.3 to 0.4 s, about 30 MB of heap |
| Exact lookup: clean the text, then a hash lookup | 0.7 to 0.8 microseconds |
| Fuzzy lookup through the word index | 0.75 to 1.1 ms, 55 entries scored on average |
| Fuzzy lookup that scores all 60,000 entries | 197 to 210 ms |

Of 4,443 altered spellings, 2,443 were resolved by the exact lookup alone. For the other 2,000 the word index picked the intended entity 1,974 times, and it picked the same entity as scoring every entry in 150 of 150 sampled lookups. The figures are from three runs on an Apple M4 laptop with JDK 17, and the list is made up, so measure on your own list before relying on them. A prepared comparison with three algorithms took 3.4 to 5.0 microseconds on the same machine (`Demo`).

## Build and run

You need JDK 17 or later.

```sh
mvn verify
```

This compiles the library, runs the checks and builds `target/strmatch-0.1.0.jar`. The checks are a plain Java program, `StringMatcherChecks`: expectations on named pairs, plus 40,000 random comparisons that verify every score is between 0 and 1, symmetric, and 1 for a value compared with itself. A failed check fails the build.

```sh
java -cp target/classes:target/test-classes strmatch.examples.Demo
java -cp target/classes:target/test-classes strmatch.examples.MasterListBenchmark
```

Without Maven (on Windows, use `;` instead of `:` in the class path):

```sh
javac --release 17 -d out/main $(find src/main/java -name '*.java')
javac --release 17 -cp out/main -d out/test $(find src/test/java -name '*.java')
java -cp out/main:out/test strmatch.StringMatcherChecks
```

To use the library in another project, either run `mvn install` and depend on it:

```xml
<dependency>
  <groupId>io.github.adipatel095</groupId>
  <artifactId>strmatch</artifactId>
  <version>0.1.0</version>
</dependency>
```

or copy the eight files in `src/main/java/strmatch` into your own source tree. They need nothing else.

## Limits

- The thresholds are starting values, not calibrated ones. Review scored pairs from your own data before choosing cut-offs.
- The word lists (legal forms, honorifics, abbreviations, nicknames, low-value words) are short and English. Add abbreviations with `synonym(...)`.
- The library scores one field at a time. Combining company, name, title and e-mail scores into one decision about a record is left to the caller; the Fellegi-Sunter model is the usual starting point.
- Two entities built from the same distinctive word stay close as text ("University of Michigan" and "Michigan State University", 0.843). Use a master list for those.
- Conflicting middle initials lower a name score only a little ("John A. Smith" and "John B. Smith", 0.889).
- This is version 0.1.0. The API may still change.

## References

- W. Cohen, P. Ravikumar, S. Fienberg. [A Comparison of String Distance Metrics for Name-Matching Tasks](https://www.cs.cmu.edu/~wcohen/postscript/ijcai-ws-2003.pdf). IIWeb workshop, 2003. The source of SoftTFIDF.
- E. Moreau, F. Yvon, O. Cappé. [Robust Similarity Measures for Named Entities Matching](https://aclanthology.org/C08-1075.pdf). COLING 2008. The defects of SoftTFIDF that one-to-one pairing removes.
- P. Christen. [A Comparison of Personal Name Matching: Techniques and Practical Issues](https://openresearch-repository.anu.edu.au/server/api/core/bitstreams/9f455e2b-8715-4e05-a11f-1f52a5ce7d15/content). Australian National University, TR-CS-06-02, 2006. Jaro-Winkler for name parts, a table for nicknames.
- Elasticsearch reference, [Fuzziness](https://www.elastic.co/guide/en/elasticsearch/reference/current/common-options.html). The length bands for the typo budget.
- Splink documentation, [Term frequency adjustments](https://moj-analytical-services.github.io/splink/topic_guides/comparisons/term-frequency.html) and [The Fellegi-Sunter model](https://moj-analytical-services.github.io/splink/topic_guides/theory/fellegi_sunter.html). The model for the lower-weight rule, and for combining field scores.
