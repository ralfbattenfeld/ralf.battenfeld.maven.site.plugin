package io.github.ralfbattenfeld.maven.site.parser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Parses the PMD XML report ({@code pmd.xml} by default).
 *
 * <p>Expected structure:</p>
 * <pre>
 * &lt;pmd xmlns="http://pmd.sourceforge.net/report/2.0.0" ...&gt;
 *   &lt;file name="/abs/path/Foo.java"&gt;
 *     &lt;violation beginline="10" begincolumn="8" rule="UnusedLocalVariable"
 *                ruleset="Best Practices" priority="3"&gt;
 *       Avoid unused local variables such as 'x'.
 *     &lt;/violation&gt;
 *   &lt;/file&gt;
 * &lt;/pmd&gt;
 * </pre>
 *
 * <p>PMD priority ranges from 1 (most important) to 5 (least important).</p>
 */
public class PmdReportParser extends AbstractReportParser {

    public PmdReportParser() {
        super(Tool.PMD);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        String currentFile = null;
        boolean inViolation = false;
        StringBuilder text = new StringBuilder();
        int line = 0;
        int column = 0;
        String rule = null;
        String ruleset = null;
        int priority = 0;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                switch (event) {
                    case XMLStreamConstants.START_ELEMENT:
                        String element = localName(reader);
                        if ("file".equals(element)) {
                            currentFile = normalizePath(attribute(reader, "name"), project);
                        } else if ("violation".equals(element)) {
                            inViolation = true;
                            text.setLength(0);
                            line = attributeInt(reader, "beginline", 0);
                            column = attributeInt(reader, "begincolumn", 0);
                            rule = attribute(reader, "rule");
                            ruleset = attribute(reader, "ruleset");
                            priority = attributeInt(reader, "priority", 0);
                        }
                        break;
                    case XMLStreamConstants.CHARACTERS:
                        if (inViolation) {
                            text.append(reader.getText());
                        }
                        break;
                    case XMLStreamConstants.END_ELEMENT:
                        String end = localName(reader);
                        if ("violation".equals(end) && inViolation) {
                            inViolation = false;
                            if (currentFile != null) {
                                findings.add(new Finding(getTool(), module, currentFile, line, column,
                                        ruleLabel(rule, ruleset), text.toString().trim(), mapPriority(priority)));
                            }
                        } else if ("file".equals(end)) {
                            currentFile = null;
                        }
                        break;
                    default:
                        break;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse PMD report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    /**
     * Builds a readable rule label such as {@code UnusedLocalVariable (Best
     * Practices)}.
     */
    static String ruleLabel(String rule, String ruleset) {
        if (rule == null || rule.isEmpty()) {
            return ruleset;
        }
        if (ruleset == null || ruleset.isEmpty()) {
            return rule;
        }
        return rule + " (" + ruleset + ")";
    }

    /**
     * Maps the PMD priority (1 = highest, 5 = lowest) onto the normalized scale.
     */
    static Severity mapPriority(int priority) {
        if (priority <= 0) {
            return Severity.UNKNOWN;
        }
        return switch (priority) {
            case 1, 2 -> Severity.HIGH;
            case 3 -> Severity.MEDIUM;
            case 4, 5 -> Severity.LOW;
            default -> Severity.UNKNOWN;
        };
    }
}