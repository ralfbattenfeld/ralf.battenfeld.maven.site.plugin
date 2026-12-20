package io.github.ralfbattenfeld.maven.site.parser;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Parses the Maven Surefire test reports. Surefire writes one XML file per
 * test class into the module's {@code surefire-reports} directory (for example
 * {@code TEST-org.apache.commons.io.BuffersTest.xml}).
 *
 * <p>Expected structure:</p>
 * <pre>
 * &lt;testsuite name="org.example.FooTest" tests="3" failures="1" errors="0" skipped="1"&gt;
 *   &lt;testcase name="bar" classname="org.example.FooTest" time="0.1"&gt;
 *     &lt;failure message="expected true" type="org.opentest4j.AssertionFailedError"/&gt;
 *   &lt;/testcase&gt;
 * &lt;/testsuite&gt;
 * </pre>
 *
 * <p>Passed test cases do not produce a finding; only failed, errored and
 * skipped tests are collected, so a clean test run is reported as "no
 * findings". The stack trace text of a failure is deliberately not included,
 * only its short {@code message} attribute.</p>
 */
public class SurefireReportParser extends AbstractReportParser {

    private static final String TEST_FILE_PREFIX = "TEST-";
    private static final String TEST_FILE_SUFFIX = ".xml";

    public SurefireReportParser() {
        super(Tool.SUREFIRE);
    }

    /**
     * Parses the Surefire reports. The given file may either be the
     * {@code surefire-reports} directory (in which case every {@code TEST-*.xml}
     * file inside it is parsed) or a single Surefire XML report file.
     */
    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<File> reportFiles = collectReportFiles(reportFile);
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);
        for (File file : reportFiles) {
            findings.addAll(parseTestSuite(file, module));
        }
        return findings;
    }

    private static List<File> collectReportFiles(File reportFile) {
        if (reportFile.isDirectory()) {
            File[] children = reportFile.listFiles((dir, name) -> name.startsWith(TEST_FILE_PREFIX)
                    && name.endsWith(TEST_FILE_SUFFIX));
            return children == null ? List.of() : Arrays.stream(children).sorted().toList();
        }
        return List.of(reportFile);
    }

    private List<Finding> parseTestSuite(File reportFile, String module) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String currentClass = null;
        String currentTest = null;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    if ("testcase".equals(element)) {
                        currentClass = attribute(reader, "classname");
                        currentTest = attribute(reader, "name");
                    } else if (currentTest != null
                            && ("failure".equals(element) || "error".equals(element) || "skipped".equals(element))) {
                        findings.add(toFinding(reader, module, element, currentClass, currentTest));
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && "testcase".equals(localName(reader))) {
                    currentClass = null;
                    currentTest = null;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse Surefire report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    private Finding toFinding(XMLStreamReader reader, String module, String outcome, String classname,
            String testname) {
        String message = attribute(reader, "message");
        String type = attribute(reader, "type");
        StringBuilder text = new StringBuilder();
        if (testname != null) {
            text.append(testname);
        }
        if (message != null && !message.isBlank()) {
            text.append(": ").append(message);
        } else if (type != null && !type.isBlank()) {
            text.append(": ").append(type);
        }
        return new Finding(getTool(), module, null, 0, 0, simpleClassName(classname), text.toString().trim(),
                mapOutcome(outcome));
    }

    /**
     * Maps a Surefire test outcome onto the normalized severity: failures and
     * errors are high importance, skipped tests are informational.
     */
    static Severity mapOutcome(String outcome) {
        return switch (outcome) {
            case "failure", "error" -> Severity.HIGH;
            case "skipped" -> Severity.INFO;
            default -> Severity.UNKNOWN;
        };
    }

    /**
     * Reduces a fully qualified test class name to its simple name, e.g.
     * {@code org.example.FooTest} becomes {@code FooTest}.
     */
    static String simpleClassName(String classname) {
        if (classname == null || classname.isEmpty()) {
            return null;
        }
        int lastDot = classname.lastIndexOf('.');
        return lastDot >= 0 && lastDot < classname.length() - 1 ? classname.substring(lastDot + 1) : classname;
    }
}