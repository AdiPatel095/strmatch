package strmatch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What kind of free-text field is being compared. The profile decides how the text is
 * cleaned, which abbreviations are expanded, and how two tokens may pair up.
 * The word lists are starter lists: extend them through {@link StringMatcher.Builder}.
 */
public enum FieldProfile {
    GENERIC, COMPANY, PERSON_NAME, TITLE, EMAIL;

    private static final Set<String> STOP_WORDS = Set.of(
            "of", "the", "and", "for", "in", "at", "on", "to", "a", "an", "de", "la", "del");

    /** Used only when no corpus is supplied: organisation words that say little on their own. */
    private static final Set<String> GENERIC_ORG_WORDS = Set.of(
            "university", "college", "school", "institute", "department", "ministry", "office",
            "bureau", "agency", "administration", "authority", "commission", "committee", "council",
            "board", "government", "national", "federal", "city", "county", "municipal", "public",
            "international", "global", "group", "holdings", "services", "service", "solutions",
            "systems", "technologies", "technology", "enterprises", "industries", "associates",
            "partners", "consulting", "center", "association", "foundation", "society");

    static final Set<String> LEGAL_FORMS = Set.of(
            "inc", "incorporated", "llc", "llp", "lp", "ltd", "limited", "corp", "corporation",
            "co", "company", "plc", "gmbh", "ag", "sa", "nv", "bv", "pty", "pte", "sarl", "srl");

    static final Set<String> HONORIFICS = Set.of(
            "mr", "mrs", "ms", "miss", "mx", "dr", "prof", "professor", "sir", "madam", "hon",
            "honorable", "rev", "sen", "senator", "rep", "gov", "governor", "judge", "justice",
            "gen", "general", "col", "colonel", "capt", "captain", "lt", "maj", "major", "sgt",
            "amb", "ambassador", "minister", "mayor", "chief", "commissioner");

    static final Set<String> NAME_SUFFIXES = Set.of(
            "jr", "sr", "ii", "iii", "iv", "phd", "md", "esq", "cpa", "mba", "jd", "pe", "rn", "ret");

    Set<String> stopWords() {
        return this == PERSON_NAME || this == EMAIL ? Set.of() : STOP_WORDS;
    }

    Set<String> genericWords() {
        return this == COMPANY ? GENERIC_ORG_WORDS : Set.of();
    }

    /** token -> canonical replacement token(s), applied to both sides before any comparison. */
    Map<String, List<String>> defaultSynonyms() {
        Map<String, List<String>> m = new HashMap<>();
        switch (this) {
            case COMPANY -> {
                one(m, "university", "univ");
                one(m, "department", "dept");
                one(m, "international", "intl");
                one(m, "national", "natl");
                one(m, "government", "govt", "gov");
                one(m, "association", "assn", "assoc");
                one(m, "center", "ctr", "cntr", "centre");
                one(m, "services", "svcs");
                one(m, "service", "svc");
                one(m, "administration", "admin");
                one(m, "management", "mgmt");
                one(m, "institute", "inst");
                one(m, "technology", "tech");
                one(m, "development", "dev");
                one(m, "hospital", "hosp");
                one(m, "manufacturing", "mfg");
                m.put("us", List.of("united", "states"));
                m.put("usa", List.of("united", "states"));
            }
            case TITLE -> {
                m.put("vp", List.of("vice", "president"));
                m.put("svp", List.of("senior", "vice", "president"));
                m.put("evp", List.of("executive", "vice", "president"));
                m.put("avp", List.of("assistant", "vice", "president"));
                m.put("ceo", List.of("chief", "executive", "officer"));
                m.put("cfo", List.of("chief", "financial", "officer"));
                m.put("coo", List.of("chief", "operating", "officer"));
                m.put("cto", List.of("chief", "technology", "officer"));
                m.put("cio", List.of("chief", "information", "officer"));
                m.put("gm", List.of("general", "manager"));
                m.put("md", List.of("managing", "director"));
                m.put("hr", List.of("human", "resources"));
                one(m, "senior", "sr", "snr");
                one(m, "junior", "jr");
                one(m, "director", "dir");
                one(m, "manager", "mgr", "mngr");
                one(m, "assistant", "asst");
                one(m, "associate", "assoc");
                one(m, "executive", "exec");
                one(m, "general", "gen");
                one(m, "deputy", "dep", "dpty");
                one(m, "secretary", "sec", "secy");
                one(m, "president", "pres");
                one(m, "professor", "prof");
                one(m, "department", "dept");
                one(m, "government", "govt");
                one(m, "administrator", "admin");
                one(m, "superintendent", "supt");
                one(m, "supervisor", "supv", "supvr");
                one(m, "engineer", "engr", "eng");
                one(m, "coordinator", "coord");
                one(m, "operations", "ops");
                one(m, "marketing", "mktg");
                one(m, "management", "mgmt");
                one(m, "international", "intl");
                one(m, "national", "natl");
                one(m, "officer", "ofcr");
                one(m, "representative", "rep");
                one(m, "attorney", "atty");
            }
            case PERSON_NAME -> {
                // Only nicknames that are NOT a plain shortening. A shortening such as "Rob" or
                // "Sam" pairs by prefix instead, so "Sam" stays open to Samuel and Samantha.
                one(m, "william", "bill", "billy");
                one(m, "robert", "bob", "bobby", "robbie");
                one(m, "james", "jim", "jimmy");
                one(m, "michael", "mike", "mikey");
                one(m, "thomas", "tom", "tommy");
                one(m, "david", "dave");
                one(m, "steven", "steve", "stephen");
                one(m, "joseph", "joe", "joey");
                one(m, "richard", "dick", "rick");
                one(m, "anthony", "tony");
                one(m, "elizabeth", "liz", "beth", "betty");
                one(m, "katherine", "kate", "kathy", "katie", "cathy", "catherine", "kathryn");
                one(m, "margaret", "peggy", "maggie", "meg");
                one(m, "charles", "chuck", "charlie");
                one(m, "lawrence", "larry");
                one(m, "jeffrey", "geoff", "geoffrey");
                one(m, "edward", "ed", "eddie");
                one(m, "nicholas", "nick");
                one(m, "andrew", "andy", "drew");
                one(m, "jennifer", "jenny");
                one(m, "susan", "sue", "susie");
                one(m, "deborah", "debbie");
                one(m, "rebecca", "becky");
                one(m, "henry", "hank");
            }
            default -> { }
        }
        return m;
    }

    private static void one(Map<String, List<String>> m, String canonical, String... variants) {
        for (String v : variants) {
            m.put(v, List.of(canonical));
        }
    }
}
