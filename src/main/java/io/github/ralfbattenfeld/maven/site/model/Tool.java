package io.github.ralfbattenfeld.maven.site.model;

/**
 * The static analysis tools whose findings are collected and summarized by
 * this plugin.
 */
public enum Tool {

    /** PMD source code analyzer, writes {@code pmd.xml}. */
    PMD("PMD"),

    /** SpotBugs static analysis, writes {@code spotbugsXml.xml}. */
    SPOTBUGS("SpotBugs"),

    /** Checkstyle coding standards checker, writes {@code checkstyle-result.xml}. */
    CHECKSTYLE("Checkstyle"),

    /** Error Prone compiler-time analysis, no dedicated file by default. */
    ERROR_PRONE("Error Prone"),

    /** Surefire test reports, one {@code TEST-*.xml} file per test class. */
    SUREFIRE("Surefire"),

    /** PMD Copy-Paste Detector, writes {@code cpd.xml}. */
    CPD("CPD"),

    /** japicmp API compatibility check, writes {@code japicmp/japicmp.xml}. */
    JAPICMP("japicmp"),

    /** Apache RAT license check, writes {@code rat.txt}. */
    RAT("RAT"),

    /** JaCoCo code coverage, writes {@code site/jacoco/jacoco.xml}. */
    JACOCO("JaCoCo"),

    /** Taglist source tag scanner, writes {@code taglist/taglist.xml}. */
    TAGLIST("Taglist"),

    /** Versions plugin update display, writes a text file only when {@code outputFile} is set. */
    VERSIONS("Versions");

    private final String displayName;

    Tool(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}