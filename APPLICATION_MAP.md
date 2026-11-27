# Application Map: strmatch

Java 17 library with no dependencies that scores how alike two free-text values are (company names, person names, job titles, e-mail addresses).

- Build and test: `mvn verify` (JDK 17 or later; verified with Maven 3.9.16).
- Run the demo: `java -cp target/classes:target/test-classes strmatch.examples.Demo`
- Last verified: 2026-11-27 @ 40e3007

## Layout

| Path | Responsibility |
|---|---|
| `pom.xml` | Maven build. No `<dependencies>`. `exec-maven-plugin` runs the checks in the `test` phase. |
| `src/main/java/strmatch/` | The library, 8 files. This is all that ships in the jar. |
| `src/test/java/strmatch/StringMatcherChecks.java` | The checks, as a plain `main` program (no test framework). |
| `src/test/java/strmatch/examples/` | `Demo`, `MasterListBenchmark`, `SampleData`. |
| `README.md` | Usage, rules, sample scores, benchmark figures, references. |

## Entry points

- API: `StringMatcher.forProfile(FieldProfile)` → `StringMatcher.Builder` → `build()`; then `StringMatcher.score(String, String, Set<Algorithm>)`, or `StringMatcher.prepare(String)` with `score(Prepared, Prepared, Set<Algorithm>)`.
- Programs: `strmatch.StringMatcherChecks.main`, `strmatch.examples.Demo.main`, `strmatch.examples.MasterListBenchmark.main`.

## Key flows

1. **Build a matcher:** `StringMatcher.Builder.corpus` or `corpusGroupedByEntity` → `StringMatcher(Builder)` → `TextNormalizer.tokens` per value → `CorpusStats` (document frequencies of words and trigrams).
2. **Clean a value:** `StringMatcher.prepare` → `StringMatcher.Prepared` → `TextNormalizer.tokens` (`clean`, `personWords`, synonyms from `FieldProfile.defaultSynonyms`) → `StringMatcher.weight` per word. The `EMAIL` profile uses `EmailAddress.parse` instead.
3. **Score:** `StringMatcher.score` switches on `Algorithm`:
   - whole-string keys → `Similarities` (`levenshtein`, `osa`, `jaro`, `jaroWinkler`);
   - `TFIDF_COSINE`, `SOFT_TFIDF`, `SOFT_TFIDF_CONTAINMENT` → `StringMatcher.align` → `pairWords` or `pairNameParts` → `TokenAlignment.of`;
   - `TRIGRAM_TFIDF_COSINE` → `Prepared.trigramVector` → `StringMatcher.cosine`;
   - `EMAIL_*` → `EmailAddress`.
4. **Master-list lookup (example, not library code):** `MasterListBenchmark.main` → exact map keyed by `Prepared.normalized()` → `candidates` (word index, `similarWords`) → `best`.

## Boundaries and contracts

- Public API: `StringMatcher`, `StringMatcher.Builder`, `StringMatcher.Prepared`, `Algorithm`, `FieldProfile`. Everything else is package-private.
- Result: a read-only `Map<Algorithm, Double>`; scores in [0, 1]; symmetric; a key is absent when the algorithm had nothing to compare.
- Dependencies: none. Main code uses `java.base` only.
- Maven coordinates: `io.github.adipatel095:strmatch:0.1.0`.

## Change recipes

- **Add an algorithm:** key in `Algorithm`; `case` in `StringMatcher.score`; expectations in `StringMatcherChecks`; row in the README algorithm table. `StringMatcherChecks.randomComparisons` covers range, symmetry and self-score for every key automatically.
- **Add an abbreviation or nickname:** `FieldProfile.defaultSynonyms`; a case in `StringMatcherChecks.cleaning`.
- **Tune a threshold:** constants at the top of `StringMatcher`, typo budgets in `pairWords` and `pairNameParts`; run the checks; refresh the README tables from `Demo` output.
- **Change text cleaning:** `TextNormalizer.clean` or `personWords`; `StringMatcherChecks.cleaning`.

## Invariants and gotchas

- Java sources are pure ASCII. Write any other character as `\uXXXX`, so the build does not depend on the platform encoding.
- `StringMatcher.align` puts the two sides in a fixed order before pairing. That is what keeps `score(a, b)` equal to `score(b, a)`.
- In `TokenAlignment.of` a misspelled pair uses the lower of the two word weights on both sides; an abbreviation pair keeps each side's own weight.
- In a person name the family name is the last token (`TextNormalizer.personWords` reorders "Family, Given"). Initial and prefix credit apply to given names only.
- The checks are not JUnit tests, so Surefire reports nothing. The `checks` execution of `exec-maven-plugin` is what fails the build.
- The README score tables and benchmark figures are copied from program output. They do not update themselves.
