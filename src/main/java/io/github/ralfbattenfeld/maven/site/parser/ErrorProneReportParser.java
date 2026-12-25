package io.github.ralfbattenfeld.maven.site.parser;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
 * collector). It understands three formats:</p>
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
 *   <li>A captured Maven build log (optionally with ANSI colors and {@code [ERROR]}/
 *   {@code [WARNING]}/{@code [INFO]} level prefixes), e.g.
 *   {@code [WARNING] /abs/path/src/Foo.java:[12,5] [MissingOverride] method does not
 *   override...} — the format {@code maven-compiler-plugin} prints. Lines that match none of
 *   the formats are ignored, so a raw build log can be fed in as-is.</li>
 * </ol>
 *
 * <p>Identical plain-text diagnostics are de-duplicated: Maven prints every compilation error
 * twice (once in the compilation section and once in the failure summary), and the supplied
 * {@code scripts/error-prone-capture.sh} relies on this.</p>
 *
 * <p>If the configured file does not exist, the collector simply skips Error Prone.</p>
 */
public class ErrorProneReportParser extends AbstractReportParser {

    /** Matches {@code file:line: [severity:] [[check]] message}. */
    private static final Pattern DIAGNOSTIC = Pattern.compile(
            "^(.*?):(\\d+):\\s*(?:(error|warning|MUST_FIX|SUGGESTION|NOTE)\\s*:\\s*)?(?:\\[([^\\]]+)\\]\\s*)?(.*)$");

    /** Matches {@code file:[line,column] [[check]] message} as printed by the Maven compiler plugin. */
    private static final Pattern MAVEN_DIAGNOSTIC = Pattern.compile(
            "^(.*?):\\[(\\d+)(?:,(\\d+))?\\]\\s*(?:\\[([^\\]]+)\\]\\s*)?(.*)$");

    /** Strips ANSI color escape sequences so colored console captures can be parsed, too. */
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;]*[A-Za-z]");

    /** Matches a leading Maven log level prefix such as {@code [WARNING] }. */
    private static final Pattern MAVEN_LEVEL = Pattern.compile("^\\[(ERROR|WARNING|INFO)\\]\\s*");

    public ErrorProneReportParser() {
        super(Tool.ERROR_PRONE);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        String content;
        try {
            content = readText(reportFile);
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
        Set<String> seen = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new java.io.StringReader(content))) {
            String lineText;
            while ((lineText = reader.readLine()) != null) {
                String line = ANSI.matcher(lineText).replaceAll("").trim();
                if (line.isEmpty()) {
                    continue;
                }
                // Strip an optional Maven log level prefix; it acts as the severity when the
                // diagnostic text does not carry one of its own.
                String level = null;
                Matcher levelMatcher = MAVEN_LEVEL.matcher(line);
                if (levelMatcher.lookingAt()) {
                    level = levelMatcher.group(1);
                    line = line.substring(levelMatcher.end()).trim();
                }
                Matcher mavenMatcher = MAVEN_DIAGNOSTIC.matcher(line);
                if (mavenMatcher.matches()) {
                    String file = normalizePath(mavenMatcher.group(1), project);
                    int lineNo = parseInt(mavenMatcher.group(2));
                    int column = parseInt(mavenMatcher.group(3));
                    String check = mavenMatcher.group(4);
                    String message = mavenMatcher.group(5);
                    addUnique(seen, findings,
                            new Finding(getTool(), module, file, lineNo, column, check, message,
                                    mapSeverity(level)));
                    continue;
                }
                Matcher matcher = DIAGNOSTIC.matcher(line);
                if (!matcher.matches()) {
                    continue;
                }
                String file = normalizePath(matcher.group(1), project);
                int lineNo = parseInt(matcher.group(2));
                String keyword = matcher.group(3) != null ? matcher.group(3) : level;
                Severity severity = mapSeverity(keyword);
                String check = matcher.group(4);
                String message = matcher.group(5);
                addUnique(seen, findings,
                        new Finding(getTool(), module, file, lineNo, 0, check, message, severity));
            }
        } catch (java.io.IOException e) {
            // Reading from an in-memory byte array cannot fail; ignore defensively.
        }
        return findings;
    }

    /** Adds the finding unless an identical one (file, position, check, message) was already seen. */
    private static void addUnique(Set<String> seen, List<Finding> findings, Finding finding) {
        String key = finding.getFile() + '\u0000' + finding.getLine() + '\u0000' + finding.getColumn()
                + '\u0000' + finding.getRule() + '\u0000' + finding.getMessage();
        if (seen.add(key)) {
            findings.add(finding);
        }
    }

    private static int parseInt(String value) {
        if (value == null) {
            return 0;
        }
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