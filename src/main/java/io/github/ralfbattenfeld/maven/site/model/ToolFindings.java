package io.github.ralfbattenfeld.maven.site.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * All findings collected for a single {@link Tool} across the reactor, together
 * with convenience counters used by the site renderer.
 */
public class ToolFindings {

    private final Tool tool;
    private final List<Finding> findings = new ArrayList<>();

    public ToolFindings(Tool tool) {
        this.tool = tool;
    }

    public Tool getTool() {
        return tool;
    }

    public void add(Finding finding) {
        findings.add(finding);
    }

    public void addAll(List<Finding> more) {
        findings.addAll(more);
    }

    public List<Finding> getFindings() {
        return Collections.unmodifiableList(findings);
    }

    public int getTotal() {
        return findings.size();
    }

    public boolean isEmpty() {
        return findings.isEmpty();
    }

    /**
     * Counts the findings grouped by {@link Severity}. Severities with zero
     * findings are omitted.
     */
    public Map<Severity, Integer> countBySeverity() {
        Map<Severity, Integer> counts = new EnumMap<>(Severity.class);
        for (Finding finding : findings) {
            counts.merge(finding.getSeverity(), 1, Integer::sum);
        }
        return counts;
    }

    /**
     * Counts the findings grouped by module name. Modules with zero findings
     * are omitted.
     */
    public Map<String, Integer> countByModule() {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (Finding finding : findings) {
            counts.merge(finding.getModule(), 1, Integer::sum);
        }
        return counts;
    }
}