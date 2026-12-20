package io.github.ralfbattenfeld.maven.site.parser;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Parses an Error Prone findings file.
 *
 * <p><strong>Important:</strong> unlike PMD, SpotBugs and Checkstyle, Error Prone is a
 * {@code javac} plugin and does <em>not</em> write a dedicated report file by default; its
 * diagnostics go to the compiler output. This parser is therefore best-effort and only reads a
 * file when one has been configured (see the {@code errorProneFileName} parameter of the
 * collector). It understands two formats:</p>
 *
 * <ol>
 *   <li>A simple XML document:
 *   <pre>
 *   &lt;error-prone&gt;
 *     &lt;finding file="src/Foo.java" line="12" column="5" check="MissingOverride"
 *              severity="warning" message="..."/&gt;
 *   &lt;/error-prone&gt;
 *   </pre>
 *   </li>
 *   <li>Plain text in the standard {@code javac} diagnostic format, e.g.
 *   {@code src/Foo.java:12: warning: [MissingOverride] method does not override...}</li>
 * </ol>
 *
 * <p>If the configured file does not exist, the collector simply skips Error Prone.</p>
 */
public class ErrorProneReportParser extends AbstractReportParser {

    /** Matches {@code file:line: [severity:] [[check]] message}. */
    private static final Pattern DIAGNOSTIC = Pattern.compile(
            "^(.*?):(\\d+):\\s*(?:(error|warning|MUST_FIX|SUGGESTION|NOTE)\\s*:\\s*)?(?:\\[([^\\]]+)\\]\\s*)?(.*)$");

    public ErrorProneReportParser() {
        super(Tool.ERROR_PRONE);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        String content;
        try {
            content = Files.readString(reportFile.toPath(), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new ReportParseException("Failed to read Error Prone report " + reportFile, e);
        }
        if (content.isBlank()) {
            return new ArrayList<>();
        }
        String module = moduleName(project);
        if (content.stripLeading().startsWith("<")) {
            return parseXml(content, reportFile, project, module);
        }
        return parsePlainText(content, project, module);
    }

    private List<Finding> parseXml(String content, File reportFile, MavenProject project, String module)
            throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        XMLStreamReader reader = null;
        try {
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
            factory.setProperty(XMLInputFactory.IS_COALESCING, Boolean.TRUE);
            reader = factory.createXMLStreamReader(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT && "finding".equals(localName(reader))) {
                    String file = normalizePath(attribute(reader, "file"), project);
                    int line = attributeInt(reader, "line", 0);
                    int column = attributeInt(reader, "column", 0);
                    String check = attribute(reader, "check");
                    String message = attribute(reader, "message");
                    Severity severity = mapSeverity(attribute(reader, "severity"));
                    findings.add(new Finding(getTool(), module, file, line, column, check, message, severity));
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse Error Prone report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    private List<Finding> parsePlainText(String content, MavenProject project, String module) {
        List<Finding> findings = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new java.io.StringReader(content))) {
            String lineText;
            while ((lineText = reader.readLine()) != null) {
                String trimmed = lineText.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                Matcher matcher = DIAGNOSTIC.matcher(trimmed);
                if (!matcher.matches()) {
                    continue;
                }
                String file = normalizePath(matcher.group(1), project);
                int line = parseInt(matcher.group(2));
                Severity severity = mapSeverity(matcher.group(3));
                String check = matcher.group(4);
                String message = matcher.group(5);
                findings.add(new Finding(getTool(), module, file, line, 0, check, message, severity));
            }
        } catch (java.io.IOException e) {
            // Reading from an in-memory byte array cannot fail; ignore defensively.
        }
        return findings;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Maps an Error Prone / javac severity keyword onto the normalized scale.
     */
    static Severity mapSeverity(String severity) {
        if (severity == null) {
            return Severity.UNKNOWN;
        }
        return switch (severity.toUpperCase()) {
            case "ERROR", "MUST_FIX" -> Severity.HIGH;
            case "WARNING", "SUGGESTION" -> Severity.MEDIUM;
            case "NOTE", "INFO" -> Severity.LOW;
            default -> Severity.UNKNOWN;
        };
    }
}