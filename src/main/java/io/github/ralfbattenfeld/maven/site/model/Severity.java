package io.github.ralfbattenfeld.maven.site.model;

/**
 * Normalized severity of a finding. Each tool expresses importance with its own
 * scale (PMD priority 1-5, SpotBugs priority/rank, Checkstyle severity strings,
 * ...); this enum provides a single vocabulary used across the generated site.
 */
public enum Severity {

    /** Highest importance, should be addressed first. */
    HIGH("High"),

    /** Moderate importance. */
    MEDIUM("Medium"),

    /** Low importance. */
    LOW("Low"),

    /** Informational only. */
    INFO("Info"),

    /** The tool did not provide a usable severity. */
    UNKNOWN("Unknown");

    private final String displayName;

    Severity(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}