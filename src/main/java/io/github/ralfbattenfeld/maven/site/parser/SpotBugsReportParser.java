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
 * Parses the SpotBugs XML report ({@code spotbugsXml.xml} by default).
 *
 * <p>Expected structure (simplified):</p>
 * <pre>
 * &lt;BugCollection ...&gt;
 *   &lt;BugInstance type="NP_NULL_PARAM_DEREF" abbrev="NP" category="CORRECTNESS"
 *                rank="16" priority="2"&gt;
 *     &lt;Class classname="com.foo.Bar"&gt;
 *       &lt;SourceLine classname="com.foo.Bar" start="10" sourcepath="com/foo/Bar.java"/&gt;
 *     &lt;/Class&gt;
 *     &lt;Method classname="com.foo.Bar" name="doIt"/&gt;
 *     &lt;LongMessage&gt;Null pointer dereference&lt;/LongMessage&gt;
 *     &lt;ShortMessage&gt;Null pointer dereference&lt;/ShortMessage&gt;
 *   &lt;/BugInstance&gt;
 * &lt;/BugCollection&gt;
 * </pre>
 */
public class SpotBugsReportParser extends AbstractReportParser {

    public SpotBugsReportParser() {
        super(Tool.SPOTBUGS);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        boolean inBug = false;
        String bugType = null;
        String bugCategory = null;
        int bugPriority = 0;
        int bugRank = 0;
        String className = null;
        String methodName = null;
        String sourceFile = null;
        int sourceLine = 0;
        StringBuilder longMessage = new StringBuilder();
        StringBuilder shortMessage = new StringBuilder();
        boolean inLongMessage = false;
        boolean inShortMessage = false;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                switch (event) {
                    case XMLStreamConstants.START_ELEMENT:
                        String element = localName(reader);
                        if ("BugInstance".equals(element)) {
                            inBug = true;
                            bugType = attribute(reader, "type");
                            bugCategory = attribute(reader, "category");
                            bugPriority = attributeInt(reader, "priority", 0);
                            bugRank = attributeInt(reader, "rank", 0);
                            className = null;
                            methodName = null;
                            sourceFile = null;
                            sourceLine = 0;
                            longMessage.setLength(0);
                            shortMessage.setLength(0);
                        } else if (inBug) {
                            switch (element) {
                                case "Class":
                                    if (className == null) {
                                        className = attribute(reader, "classname");
                                    }
                                    break;
                                case "Method":
                                    if (methodName == null) {
                                        methodName = attribute(reader, "name");
                                    }
                                    break;
                                case "SourceLine":
                                    if (sourceFile == null) {
                                        String sourcePath = attribute(reader, "sourcepath");
                                        if (sourcePath != null && !sourcePath.isEmpty()) {
                                            sourceFile = normalizePath(sourcePath, project);
                                            sourceLine = attributeInt(reader, "start", 0);
                                        }
                                    }
                                    break;
                                case "LongMessage":
                                    inLongMessage = true;
                                    longMessage.setLength(0);
                                    break;
                                case "ShortMessage":
                                    inShortMessage = true;
                                    shortMessage.setLength(0);
                                    break;
                                default:
                                    break;
                            }
                        }
                        break;
                    case XMLStreamConstants.CHARACTERS:
                        if (inLongMessage) {
                            longMessage.append(reader.getText());
                        } else if (inShortMessage) {
                            shortMessage.append(reader.getText());
                        }
                        break;
                    case XMLStreamConstants.END_ELEMENT:
                        String end = localName(reader);
                        if ("LongMessage".equals(end)) {
                            inLongMessage = false;
                        } else if ("ShortMessage".equals(end)) {
                            inShortMessage = false;
                        } else if ("BugInstance".equals(end) && inBug) {
                            inBug = false;
                            findings.add(toFinding(module, bugType, bugCategory, bugPriority, bugRank, className,
                                    methodName, sourceFile, sourceLine, longMessage, shortMessage));
                        }
                        break;
                    default:
                        break;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse SpotBugs report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    private Finding toFinding(String module, String bugType, String bugCategory, int priority, int rank,
            String className, String methodName, String sourceFile, int sourceLine, StringBuilder longMessage,
            StringBuilder shortMessage) {
        String message = firstNonBlank(longMessage.toString().trim(), shortMessage.toString().trim(), bugType);
        String file = sourceFile != null ? sourceFile : className;
        int line = sourceFile != null ? sourceLine : 0;
        String rule = bugCategory != null && !bugCategory.isEmpty() ? bugType + " (" + bugCategory + ")" : bugType;
        Severity severity = mapSeverity(priority, rank);
        // methodName is informational only; keep it out of the normalized fields but
        // append it to the message when a location is otherwise missing.
        if (file == null && methodName != null) {
            message = message + " (in " + methodName + ")";
        }
        return new Finding(getTool(), module, file, line, 0, rule, message, severity);
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Maps SpotBugs {@code priority} (1 = most important) or, as a fallback,
     * {@code rank} onto the normalized severity scale. The mapping is heuristic.
     */
    static Severity mapSeverity(int priority, int rank) {
        if (priority > 0) {
            return switch (priority) {
                case 1 -> Severity.HIGH;
                case 2 -> Severity.MEDIUM;
                default -> Severity.LOW;
            };
        }
        if (rank > 0) {
            if (rank <= 4) {
                return Severity.HIGH;
            }
            return rank <= 9 ? Severity.MEDIUM : Severity.LOW;
        }
        return Severity.UNKNOWN;
    }
}