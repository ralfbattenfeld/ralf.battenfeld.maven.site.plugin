package io.github.ralfbattenfeld.maven.site.parser;

import java.io.File;
import java.util.List;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Strategy for reading the findings file produced by a single static analysis
 * tool. Implementations turn the tool specific report file into a list of
 * normalized {@link Finding} objects.
 */
public interface ReportParser {

    /**
     * The tool this parser is responsible for.
     */
    Tool getTool();

    /**
     * Parses the given report file and returns the findings it contains. The
     * caller guarantees the file exists and is readable.
     *
     * @param reportFile the tool specific findings file, never {@code null}
     * @param project    the module the report file belongs to, used to make
     *                   file names relative and to resolve the module name
     * @return the findings found in the file, never {@code null}
     * @throws ReportParseException if the file could not be read or parsed
     */
    List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException;
}