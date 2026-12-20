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
 * Parses the Checkstyle XML report ({@code checkstyle-result.xml} by default).
 *
 * <p>Expected structure:</p>
 * <pre>
 * &lt;checkstyle version="..."&gt;
 *   &lt;file name="/abs/path/Foo.java"&gt;
 *     &lt;error line="10" column="5" severity="warning" message="..." source="..."/&gt;
 *   &lt;/file&gt;
 * &lt;/checkstyle&gt;
 * </pre>
 */
public class CheckstyleReportParser extends AbstractReportParser {

    public CheckstyleReportParser() {
        super(Tool.CHECKSTYLE);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);
        String currentFile = null;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    if ("file".equals(element)) {
                        currentFile = normalizePath(attribute(reader, "name"), project);
                    } else if ("error".equals(element) && currentFile != null) {
                        findings.add(toFinding(reader, module, currentFile));
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && "file".equals(localName(reader))) {
                    currentFile = null;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse Checkstyle report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    private Finding toFinding(XMLStreamReader reader, String module, String file) {
        int line = attributeInt(reader, "line", 0);
        int column = attributeInt(reader, "column", 0);
        String message = attribute(reader, "message");
        String source = attribute(reader, "source");
        Severity severity = mapSeverity(attribute(reader, "severity"));
        String rule = deriveRule(source);
        return new Finding(getTool(), module, file, line, column, rule, message, severity);
    }

    /**
     * Maps the Checkstyle {@code severity} attribute onto the normalized scale.
     */
    static Severity mapSeverity(String severity) {
        if (severity == null) {
            return Severity.UNKNOWN;
        }
        return switch (severity.toLowerCase()) {
            case "error" -> Severity.HIGH;
            case "warning" -> Severity.MEDIUM;
            case "info" -> Severity.LOW;
            default -> Severity.UNKNOWN;
        };
    }

    /**
     * Derives a short, readable rule name from the fully qualified Checkstyle
     * check source, e.g. {@code com.puppycrawl...UnusedImportsCheck$CheckOption}
     * becomes {@code UnusedImports}.
     */
    static String deriveRule(String source) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        String rule = source;
        int lastDot = rule.lastIndexOf('.');
        if (lastDot >= 0 && lastDot < rule.length() - 1) {
            rule = rule.substring(lastDot + 1);
        }
        int dollar = rule.indexOf('$');
        if (dollar >= 0) {
            rule = rule.substring(0, dollar);
        }
        if (rule.endsWith("Check")) {
            rule = rule.substring(0, rule.length() - "Check".length());
        }
        return rule;
    }
}