package io.github.ralfbattenfeld.maven.site.parser;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Base class for the tool specific report parsers. It centralizes the creation
 * of a secure, coalescing {@link XMLStreamReader} and a few helpers for reading
 * element/attribute names in a namespace agnostic way.
 */
public abstract class AbstractReportParser implements ReportParser {

    private final Tool tool;

    protected AbstractReportParser(Tool tool) {
        this.tool = tool;
    }

    @Override
    public Tool getTool() {
        return tool;
    }

    /**
     * Creates a coalescing, XXE-safe stream reader for the given file.
     *
     * @throws ReportParseException if the file cannot be opened or is not well-formed XML
     */
    protected XMLStreamReader createReader(File file) throws ReportParseException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        // Protect against XML external entity (XXE) attacks while still allowing
        // the plain, machine generated report documents we expect.
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_COALESCING, Boolean.TRUE);
        try {
            return factory.createXMLStreamReader(new BufferedInputStream(new FileInputStream(file)));
        } catch (FileNotFoundException | XMLStreamException e) {
            throw new ReportParseException("Failed to open report file " + file, e);
        }
    }

    /**
     * Returns the local name of the current start/end element, ignoring any
     * namespace prefix. Falls back to the qualified name's local part when the
     * underlying reader is not namespace aware.
     */
    protected static String localName(XMLStreamReader reader) {
        String local = reader.getLocalName();
        if (local != null) {
            return local;
        }
        return reader.getName().getLocalPart();
    }

    /**
     * Returns the value of the attribute with the given local name, or
     * {@code null} when it is absent.
     */
    protected static String attribute(XMLStreamReader reader, String name) {
        return reader.getAttributeValue(null, name);
    }

    /**
     * Returns the integer value of the attribute with the given local name, or
     * {@code defaultValue} when it is absent or not a number.
     */
    protected static int attributeInt(XMLStreamReader reader, String name, int defaultValue) {
        String value = attribute(reader, name);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * Makes a reported source path usable for display. Absolute paths that point
     * into the module are relativized against the module base directory; already
     * relative paths are returned unchanged. Path separators are normalized to
     * {@code '/'}.
     */
    protected static String normalizePath(String path, MavenProject project) {
        if (path == null || path.isEmpty()) {
            return path;
        }
        String normalized = path.replace('\\', '/');
        File reported = new File(path);
        if (reported.isAbsolute()) {
            File baseDir = project.getBasedir();
            if (baseDir != null) {
                try {
                    String relative = baseDir.toPath().relativize(reported.toPath()).toString()
                            .replace(File.separatorChar, '/');
                    if (!relative.startsWith("..")) {
                        return relative;
                    }
                } catch (IllegalArgumentException e) {
                    // Different roots (e.g. Windows drives); keep the absolute path.
                }
            }
        }
        return normalized;
    }

    /**
     * Reads a plain-text report file as UTF-8, tolerating the encodings that
     * tools on Windows may produce when capturing output: a UTF-8 byte order
     * mark (written e.g. by PowerShell's {@code Out-File}/{@code Tee-Object})
     * and UTF-16LE/UTF-16BE files (the default redirection encoding of Windows
     * PowerShell 5.1) are detected by their BOM and decoded accordingly.
     *
     * @throws IOException if the file cannot be read
     */
    protected static String readText(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        int offset = 0;
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        return new String(bytes, offset, bytes.length - offset, StandardCharsets.UTF_8);
    }

    /**
     * Reads the text of the given file (see {@link #readText(File)}) and splits
     * it into lines, accepting CRLF, CR and LF line endings.
     *
     * @throws IOException if the file cannot be read
     */
    protected static List<String> readLines(File file) throws IOException {
        String content = readText(file);
        return content.isEmpty() ? List.of() : Arrays.asList(content.split("\\R"));
    }

    /**
     * Returns a display name for the module: its friendly name when set,
     * otherwise its artifact id.
     */
    protected static String moduleName(MavenProject project) {
        String name = project.getName();
        if (name == null || name.isBlank()) {
            name = project.getArtifactId();
        }
        return name;
    }

    /**
     * Closes the reader, swallowing any exception thrown while doing so.
     */
    protected static void closeQuietly(XMLStreamReader reader) {
        if (reader != null) {
            try {
                reader.close();
            } catch (XMLStreamException ignored) {
                // nothing meaningful to do while closing
            }
        }
    }
}