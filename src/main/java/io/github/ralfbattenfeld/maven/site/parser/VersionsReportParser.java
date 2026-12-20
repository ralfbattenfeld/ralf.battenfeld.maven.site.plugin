package io.github.ralfbattenfeld.maven.site.parser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Parses the versions report written by {@code versions-maven-plugin}'s display
 * goals when they are pointed at a file via {@code -Dversions.outputFile=...}
 * (for example {@code versions:display-dependency-updates} or
 * {@code versions:display-plugin-updates}). The format is the same plain text
 * the goals print to the console:
 *
 * <pre>
 * The following dependencies in Dependencies have newer versions:
 *   org.apache.commons:commons-lang3 .................... 3.12.0 -&gt; 3.22.0
 *
 * The following plugin updates are available:
 *   maven-compiler-plugin ............................ 3.10.1 -&gt; 3.16.0
 *
 * Require Maven 4.0.0-beta-3 to use the following plugin updates:
 *   maven-compiler-plugin ...................... 3.10.1 -&gt; 4.0.0-beta-1
 * </pre>
 *
 * <p>Every listed artifact becomes one finding: dependency, plugin and parent
 * updates are {@link Severity#MEDIUM}, while entries that only become available
 * with a newer Maven ({@code Require Maven ...} sections) are {@link Severity#INFO}.
 * The plugin does not write such a file by default, so the tool is skipped when
 * the file does not exist.</p>
 */
public class VersionsReportParser extends AbstractReportParser {

    /**
     * An entry line: artifact, dot padding, current version and (for updates)
     * an arrow followed by the new version. In "Require Maven ..." sections the
     * arrow is absent when the configured version itself already requires the
     * newer Maven.
     */
    private static final Pattern ENTRY =
            Pattern.compile("^\\s+(\\S+?)\\s*\\.{2,}\\s*(\\S+?)(?:\\s+->\\s+(\\S+))?\\s*$");

    /** The Maven version named in a "Require Maven ..." section header. */
    private static final Pattern REQUIRED_MAVEN = Pattern.compile("Require Maven\\s+(\\S+)");

    public VersionsReportParser() {
        super(Tool.VERSIONS);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        List<String> lines;
        try {
            lines = Files.readAllLines(reportFile.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ReportParseException("Failed to read versions report " + reportFile, e);
        }

        String rule = "update-available";
        String requiredMaven = null;
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            Matcher entry = ENTRY.matcher(line);
            if (entry.matches()) {
                Finding finding = toFinding(module, rule, requiredMaven, entry.group(1), entry.group(2),
                        entry.group(3));
                if (finding != null) {
                    findings.add(finding);
                }
            } else {
                rule = ruleFor(line);
                Matcher required = REQUIRED_MAVEN.matcher(line);
                requiredMaven = required.find() ? required.group(1) : null;
            }
        }
        return findings;
    }

    private static Finding toFinding(String module, String rule, String requiredMaven, String artifact,
            String current, String updated) {
        Severity severity;
        String message;
        if (updated != null) {
            if (requiredMaven != null) {
                severity = Severity.INFO;
                message = "Update " + current + " -> " + updated + " requires Maven " + requiredMaven + ".";
            } else {
                severity = Severity.MEDIUM;
                message = "Newer version available: " + current + " -> " + updated + ".";
            }
        } else if (requiredMaven != null) {
            // No arrow: the configured version itself already requires the newer Maven.
            severity = Severity.INFO;
            message = "Configured version " + current + " requires Maven " + requiredMaven + ".";
        } else {
            // A bare version outside a "Require Maven ..." section carries no information.
            return null;
        }
        return new Finding(Tool.VERSIONS, module, artifact, 0, 0, rule, message, severity);
    }

    /**
     * Derives the finding rule from a section header line; unrecognized headers
     * fall back to a generic rule name.
     */
    static String ruleFor(String header) {
        if (header.contains("Require Maven")) {
            return "maven-requirement";
        }
        if (header.contains("Plugin Dependencies")) {
            return "plugin-dependency-update";
        }
        if (header.contains("Dependency Management")) {
            return "dependency-management-update";
        }
        if (header.contains("plugin updates")) {
            return "plugin-update";
        }
        if (header.contains("Dependencies")) {
            return "dependency-update";
        }
        if (header.contains("parent")) {
            return "parent-update";
        }
        return "update-available";
    }
}