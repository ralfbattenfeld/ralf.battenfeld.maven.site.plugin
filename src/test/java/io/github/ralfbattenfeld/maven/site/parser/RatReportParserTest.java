package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class RatReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void reportsUnapprovedAndUnknownFilesOnly() throws Exception {
        Path report = tempDir.resolve("rat.txt");
        Files.writeString(report, """
                *****************************************************
                Counters
                *****************************************************
                  Approved:           642    A count of approved licenses.
                  Unapproved:           1    A count of unapproved licenses.
                  Unknown:              1    A count of unknown file types.

                *****************************************************
                Detail
                *****************************************************

                  Documents with unapproved licenses will start with a '!'
                  The first character on the next line identifies the document type.

                  /pom.xml
                  S         text/x-pom
                  !/src/main/resources/legacy.txt
                  S         text/plain
                  /mystery.bin
                  U         application/octet-stream
                  /.gitignore
                  I         text/plain
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "rat-module");
        List<Finding> findings = new RatReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding unapproved = findings.get(0);
        assertEquals(Tool.RAT, unapproved.getTool());
        assertEquals("rat-module", unapproved.getModule());
        assertEquals(Severity.HIGH, unapproved.getSeverity());
        assertEquals("unapproved-license", unapproved.getRule());
        assertEquals("/src/main/resources/legacy.txt", unapproved.getFile());

        Finding unknown = findings.get(1);
        assertEquals(Severity.MEDIUM, unknown.getSeverity());
        assertEquals("unknown-license", unknown.getRule());
        assertEquals("/mystery.bin", unknown.getFile());
    }

    @Test
    void parsesWindowsCapturesWithCrlfAndBom() throws Exception {
        // A report captured on Windows may use CRLF line endings and carry a
        // UTF-8 BOM (Out-File/Tee-Object) or be UTF-16LE encoded; all variants
        // must yield the same findings as the plain UTF-8/LF original.
        String content = "Summary\n-------\n  Unapproved:           1\n\n"
                + "Detail\n------\n\n"
                + "  /pom.xml\n"
                + "  S         text/x-pom\n"
                + "  !/src/main/resources/legacy.txt\n"
                + "  S         text/plain\n";

        Path crlfBom = tempDir.resolve("rat-crlf-bom.txt");
        Files.write(crlfBom,
                ("\uFEFF" + content.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8));

        Path utf16 = tempDir.resolve("rat-utf16.txt");
        Files.write(utf16, ("\uFEFF" + content).getBytes(StandardCharsets.UTF_16LE));

        MavenProject project = ParserTestSupport.project(tempDir, "rat-module");

        for (Path report : List.of(crlfBom, utf16)) {
            List<Finding> findings = new RatReportParser().parse(report.toFile(), project);
            assertEquals(1, findings.size(), "unexpected finding count for " + report);
            assertEquals(Severity.HIGH, findings.get(0).getSeverity());
            assertEquals("/src/main/resources/legacy.txt", findings.get(0).getFile());
        }
    }

    @Test
    void allApprovedMeansNoFindings() throws Exception {
        Path report = tempDir.resolve("rat.txt");
        Files.writeString(report, """
                *****************************************************
                Counters
                *****************************************************
                  Approved:             7    A count of approved licenses.
                  Unapproved:           0    A count of unapproved licenses.

                *****************************************************
                Detail
                *****************************************************

                  /pom.xml
                  S         text/x-pom
                  /README.md
                  S         text/plain
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "rat-module");
        List<Finding> findings = new RatReportParser().parse(report.toFile(), project);

        assertTrue(findings.isEmpty());
    }
}