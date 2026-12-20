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
 * Parses the PMD Copy-Paste Detector (CPD) report ({@code cpd.xml} by default),
 * which lists duplicated code fragments across the module's sources.
 *
 * <p>Expected structure (CPD report schema 1.0.0):</p>
 * <pre>
 * &lt;pmd-cpd version="1.0.0" ...&gt;
 *   &lt;file path="/abs/path/Foo.java" totalNumberOfTokens="330"/&gt;
 *   &lt;duplication lines="68" tokens="203"&gt;
 *     &lt;file path="/abs/path/A.java" line="90" endline="157" .../&gt;
 *     &lt;file path="/abs/path/B.java" line="90" endline="157" .../&gt;
 *     &lt;codefragment&gt;...&lt;/codefragment&gt;
 *   &lt;/duplication&gt;
 *   &lt;error filename="/abs/path/Broken.java" msg="..."/&gt;
 * &lt;/pmd-cpd&gt;
 * </pre>
 *
 * <p>CPD does not assign severities; duplicated code is reported as
 * {@link Severity#MEDIUM} and CPD processing errors as {@link Severity#UNKNOWN}.
 * The legacy {@code <duplicatedCode>} element name used by very old CPD
 * versions is accepted as well.</p>
 */
public class CpdReportParser extends AbstractReportParser {

    /** CPD does not grade duplicates; they are actionable but not critical. */
    static final Severity DUPLICATION_SEVERITY = Severity.MEDIUM;

    public CpdReportParser() {
        super(Tool.CPD);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        boolean inDuplication = false;
        int lines = 0;
        int tokens = 0;
        List<String> locations = new ArrayList<>();
        String firstFile = null;
        int firstLine = 0;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    if ("duplication".equals(element) || "duplicatedCode".equals(element)) {
                        inDuplication = true;
                        lines = attributeInt(reader, "lines", 0);
                        tokens = attributeInt(reader, "tokens", 0);
                        locations.clear();
                        firstFile = null;
                        firstLine = 0;
                    } else if (inDuplication && "file".equals(element)) {
                        String path = normalizePath(attribute(reader, "path"), project);
                        if (path != null) {
                            locations.add(path);
                            if (firstFile == null) {
                                firstFile = path;
                                firstLine = attributeInt(reader, "line", 0);
                            }
                        }
                    } else if ("error".equals(element)) {
                        String message = attribute(reader, "msg");
                        findings.add(new Finding(getTool(), module,
                                normalizePath(attribute(reader, "filename"), project), 0, 0, "cpd-error",
                                message, Severity.UNKNOWN));
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String element = localName(reader);
                    if (inDuplication && ("duplication".equals(element) || "duplicatedCode".equals(element))) {
                        inDuplication = false;
                        if (!locations.isEmpty()) {
                            findings.add(new Finding(getTool(), module, firstFile, firstLine, 0, "duplicated-code",
                                    duplicationMessage(lines, tokens, locations), DUPLICATION_SEVERITY));
                        }
                    }
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse CPD report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    /**
     * Builds the human readable description of a duplicated code fragment,
     * listing every file involved.
     */
    static String duplicationMessage(int lines, int tokens, List<String> locations) {
        StringBuilder message = new StringBuilder();
        message.append(lines).append(" lines, ").append(tokens).append(" tokens duplicated in ")
                .append(locations.size()).append(locationWord(locations.size())).append(": ");
        message.append(String.join(", ", locations));
        return message.toString();
    }

    private static String locationWord(int count) {
        return count == 1 ? " file" : " files";
    }
}