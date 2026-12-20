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
 * Parses the taglist report ({@code taglist/taglist.xml} by default) written by
 * {@code taglist-maven-plugin}'s {@code taglist} goal. The report lists every
 * occurrence of the configured tags (by default {@code TODO} and {@code FIXME})
 * grouped by tag, class and line:
 *
 * <pre>
 * &lt;report xmlns="https://www.mojohaus.org/TAGLISTOUTPUT/1.0.0"&gt;
 *   &lt;tags&gt;
 *     &lt;tag name="TODO" count="2"&gt;
 *       &lt;files&gt;
 *         &lt;file name="demo.Foo" count="2"&gt;
 *           &lt;comments&gt;
 *             &lt;comment&gt;
 *               &lt;lineNumber&gt;4&lt;/lineNumber&gt;
 *               &lt;comment&gt;fix this later&lt;/comment&gt;
 *             &lt;/comment&gt;
 *           &lt;/comments&gt;
 *         &lt;/file&gt;
 *       &lt;/files&gt;
 *     &lt;/tag&gt;
 *   &lt;/tags&gt;
 * &lt;/report&gt;
 * </pre>
 *
 * <p>Every tagged line becomes one {@link Severity#LOW} finding named after the
 * tag; tags without occurrences contribute nothing, so a clean source tree shows
 * "no findings".</p>
 */
public class TaglistReportParser extends AbstractReportParser {

    public TaglistReportParser() {
        super(Tool.TAGLIST);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);
        String currentTag = null;
        String currentFile = null;

        XMLStreamReader reader = null;
        try {
            reader = createReader(reportFile);
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String element = localName(reader);
                    switch (element) {
                        case "tag" -> currentTag = attribute(reader, "name");
                        case "file" -> currentFile = attribute(reader, "name");
                        case "comment" -> {
                            // The container element; its lineNumber/comment children
                            // are consumed up to the matching end element.
                            Finding finding = readComment(reader, module, currentTag, currentFile);
                            if (finding != null) {
                                findings.add(finding);
                            }
                        }
                        default -> {
                            // ignore the remaining elements (tags, files, comments wrappers)
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String element = localName(reader);
                    if ("file".equals(element)) {
                        currentFile = null;
                    } else if ("tag".equals(element)) {
                        currentTag = null;
                    }
                }
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new ReportParseException("Failed to parse taglist report " + reportFile, e);
        } finally {
            closeQuietly(reader);
        }
        return findings;
    }

    /**
     * Reads the children of a {@code comment} container element ({@code lineNumber}
     * and the nested text {@code comment}) and turns them into a finding. The
     * reader is positioned on the container's start element; it is advanced to
     * the container's end element before returning.
     */
    private Finding readComment(XMLStreamReader reader, String module, String tag, String file)
            throws javax.xml.stream.XMLStreamException {
        int line = 0;
        StringBuilder text = new StringBuilder();
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String element = localName(reader);
                if ("lineNumber".equals(element)) {
                    String value = reader.getElementText().trim();
                    try {
                        line = Integer.parseInt(value);
                    } catch (NumberFormatException ignored) {
                        line = 0;
                    }
                } else if ("comment".equals(element)) {
                    // Nested text element carrying the tag's comment.
                    text.append(reader.getElementText().trim());
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                // The children consume their own end events with their text, so
                // the first end event seen here closes the container element.
                break;
            }
        }
        if (tag == null) {
            return null;
        }
        String message = text.length() > 0 ? text.toString() : tag + " marker without description";
        return new Finding(getTool(), module, file, line, 0, tag, message, Severity.LOW);
    }
}