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
 * Parses the JaCoCo coverage report ({@code site/jacoco/jacoco.xml} by default,
 * written by {@code jacoco-maven-plugin}'s {@code report} goal into the reporting
 * output directory).
 *
 * <p>Expected structure:</p>
 * <pre>
 * &lt;report name="module"&gt;
 *   &lt;package name="org/apache/foo"&gt;
 *     &lt;class name="org/apache/foo/Bar" sourcefilename="Bar.java"&gt;
 *       &lt;counter type="LINE" missed="2" covered="2"/&gt;
 *     &lt;/class&gt;
 *   &lt;/package&gt;
 * &lt;/report&gt;
 * </pre>
 *
 * <p>Every class that is not fully covered becomes one finding describing its
 * line coverage; the severity reflects how much of the class is untested:</p>
 * <ul>
 *   <li>below 50% line coverage &rarr; {@link Severity#HIGH}</li>
 *   <li>below 80% line coverage &rarr; {@link Severity#MEDIUM}</li>
 *   <li>below 100% line coverage &rarr; {@link Severity#LOW}</li>
 * </ul>
 * <p>Fully covered classes produce no findings, so a fully covered module shows
 * "no findings".</p>
 */
public class JacocoReportParser extends AbstractReportParser {

    public JacocoReportParser() {
        super(Tool.JACOCO);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);
        String currentPackage = null;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    if ("package".equals(element)) {
                        currentPackage = attribute(reader, "name");
                    } else if ("class".equals(element)) {
                        Finding finding = toFinding(reader, module, currentPackage);
                        if (finding != null) {
                            findings.add(finding);
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && "package".equals(localName(reader))) {
                    currentPackage = null;
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse JaCoCo report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    /**
     * Reads the {@code LINE} counters that are direct children of the current
     * {@code class} element (the method level counters are skipped) and turns a
     * partially covered class into a finding.
     */
    private Finding toFinding(XMLStreamReader reader, String module, String currentPackage)
            throws javax.xml.stream.XMLStreamException {
        String className = attribute(reader, "name");
        String sourceFile = attribute(reader, "sourcefilename");
        int missed = 0;
        int covered = 0;
        boolean hasLineCounter = false;

        int depth = 1;
        while (depth > 0 && reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
                if (depth == 2 && "counter".equals(localName(reader)) && "LINE".equals(attribute(reader, "type"))) {
                    missed = attributeInt(reader, "missed", 0);
                    covered = attributeInt(reader, "covered", 0);
                    hasLineCounter = true;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }

        if (!hasLineCounter || missed <= 0) {
            // Fully covered classes (or classes without line information) are not reported.
            return null;
        }
        int total = missed + covered;
        int percent = total > 0 ? covered * 100 / total : 0;
        String file = displayFile(currentPackage, sourceFile, className);
        String message = "line coverage: " + percent + "% (" + covered + " of " + total + " lines covered)";
        return new Finding(getTool(), module, file, 0, 0, "line-coverage", message, mapSeverity(percent));
    }

    /**
     * Maps the line coverage percentage onto the normalized severity scale.
     */
    static Severity mapSeverity(int percent) {
        if (percent < 50) {
            return Severity.HIGH;
        }
        if (percent < 80) {
            return Severity.MEDIUM;
        }
        return Severity.LOW;
    }

    /**
     * Builds a readable file name for the class: the source file name qualified
     * with its package path when available, otherwise the binary class name with
     * {@code '/'} turned into {@code '.'}.
     */
    static String displayFile(String currentPackage, String sourceFile, String className) {
        if (sourceFile != null && !sourceFile.isEmpty()) {
            if (currentPackage != null && !currentPackage.isEmpty()) {
                return currentPackage + "/" + sourceFile;
            }
            return sourceFile;
        }
        return className != null ? className.replace('/', '.') : null;
    }
}