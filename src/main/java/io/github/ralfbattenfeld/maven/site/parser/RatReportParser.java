package io.github.ralfbattenfeld.maven.site.parser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.maven.project.MavenProject;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

/**
 * Parses the Apache RAT (Release Audit Tool) license report ({@code rat.txt}
 * by default). Unlike the XML based tools, RAT's text report is plain text;
 * the interesting part is the "Detail" section, which lists every scanned
 * file followed by a one character type code:
 *
 * <pre>
 *   /.asf.yaml
 *   I         text/x-yaml
 *   !/src/main/resources/legacy.txt
 *   S         text/plain
 * </pre>
 *
 * <p>Files whose path is prefixed with {@code !} have an unapproved license
 * and become {@link Severity#HIGH} findings; files of unknown type ({@code U})
 * become {@link Severity#MEDIUM} findings. Properly licensed files are not
 * reported, so a clean license check shows "no findings".</p>
 */
public class RatReportParser extends AbstractReportParser {

    /** A detail entry path line, e.g. {@code "  /src/main/java/Foo.java"} or {@code "  !/path"}. */
    private static final Pattern PATH_LINE = Pattern.compile("^\\s{2}(!?)(\\S+)$");

    /** A detail entry type line, e.g. {@code "  I         text/x-yaml"}; group 1 is the type code. */
    private static final Pattern TYPE_LINE = Pattern.compile("^\\s+([!ABINSU])\\s{2,}\\S.*$");

    public RatReportParser() {
        super(Tool.RAT);
    }

    @Override
    public List<Finding> parse(File reportFile, MavenProject project) throws ReportParseException {
        List<Finding> findings = new ArrayList<>();
        String module = moduleName(project);

        List<String> lines;
        try {
            lines = Files.readAllLines(reportFile.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ReportParseException("Failed to read RAT report " + reportFile, e);
        }

        String pendingPath = null;
        boolean pendingUnapproved = false;
        for (String line : lines) {
            Matcher type = TYPE_LINE.matcher(line);
            if (type.matches()) {
                if (pendingPath != null) {
                    Finding finding = toFinding(module, pendingPath, pendingUnapproved, type.group(1).charAt(0));
                    if (finding != null) {
                        findings.add(finding);
                    }
                }
                pendingPath = null;
                pendingUnapproved = false;
                continue;
            }
            Matcher path = PATH_LINE.matcher(line);
            if (path.matches()) {
                pendingPath = normalizePath(path.group(2), project);
                pendingUnapproved = !path.group(1).isEmpty();
            } else {
                pendingPath = null;
                pendingUnapproved = false;
            }
        }
        return findings;
    }

    private static Finding toFinding(String module, String file, boolean unapproved, char typeCode) {
        if (unapproved) {
            return new Finding(Tool.RAT, module, file, 0, 0, "unapproved-license",
                    "File has an unapproved license.", Severity.HIGH);
        }
        if (typeCode == 'U') {
            return new Finding(Tool.RAT, module, file, 0, 0, "unknown-license",
                    "File type/license is unknown.", Severity.MEDIUM);
        }
        return null;
    }
}