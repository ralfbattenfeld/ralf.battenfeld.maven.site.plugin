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
 * Parses the japicmp API compatibility report
 * ({@code japicmp/japicmp.xml} by default), which compares the current build
 * against a previous release and lists every source/binary compatibility
 * change.
 *
 * <p>Expected structure:</p>
 * <pre>
 * &lt;japicmp oldVersion="1.28.0" newVersion="1.29.0-SNAPSHOT"&gt;
 *   &lt;classes&gt;
 *     &lt;class fullyQualifiedName="org.example.Foo" binaryCompatible="true"
 *             sourceCompatible="true" changeStatus="CHANGED"&gt;
 *       &lt;methods&gt;
 *         &lt;method name="bar" binaryCompatible="false" sourceCompatible="true" .../&gt;
 *         &lt;compatibilityChanges&gt;
 *           &lt;compatibilityChange type="METHOD_ADDED_TO_PUBLIC_CLASS"
 *                                 binaryCompatible="true" sourceCompatible="true"/&gt;
 *         &lt;/compatibilityChanges&gt;
 *       &lt;/methods&gt;
 *     &lt;/class&gt;
 *   &lt;/classes&gt;
 * &lt;/japicmp&gt;
 * </pre>
 *
 * <p>Every {@code <compatibilityChange>} becomes one finding: changes that
 * break source or binary compatibility are {@link Severity#HIGH}, all other
 * (compatible) modifications are {@link Severity#INFO}.</p>
 */
public class JapicmpReportParser extends AbstractReportParser {

    public JapicmpReportParser() {
        super(Tool.JAPICMP);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        String currentClass = null;
        String currentMember = null;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    if ("class".equals(element)) {
                        currentClass = attribute(reader, "fullyQualifiedName");
                    } else if ("method".equals(element) || "field".equals(element) || "constructor".equals(element)) {
                        currentMember = attribute(reader, "name");
                    } else if ("compatibilityChange".equals(element)) {
                        findings.add(toFinding(reader, module, currentClass, currentMember));
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String element = localName(reader);
                    if ("class".equals(element)) {
                        currentClass = null;
                        currentMember = null;
                    } else if ("method".equals(element) || "field".equals(element) || "constructor".equals(element)) {
                        currentMember = null;
                    }
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse japicmp report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    private Finding toFinding(XMLStreamReader reader, String module, String className, String memberName) {
        boolean binaryCompatible = !"false".equalsIgnoreCase(attribute(reader, "binaryCompatible"));
        boolean sourceCompatible = !"false".equalsIgnoreCase(attribute(reader, "sourceCompatible"));
        String type = attribute(reader, "type");

        StringBuilder message = new StringBuilder(type == null || type.isEmpty() ? "compatibility change" : type);
        if (className != null) {
            message.append(" in ").append(className);
        }
        if (memberName != null) {
            message.append('#').append(memberName);
        }
        message.append(" (source compatible: ").append(sourceCompatible ? "yes" : "NO")
                .append(", binary compatible: ").append(binaryCompatible ? "yes" : "NO").append(')');

        Severity severity = sourceCompatible && binaryCompatible ? Severity.INFO : Severity.HIGH;
        return new Finding(getTool(), module, null, 0, 0, type, message.toString(), severity);
    }
}