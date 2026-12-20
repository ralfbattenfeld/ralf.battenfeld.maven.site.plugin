package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class CpdReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesDuplicationAndErrors() throws Exception {
        String fileA = tempDir.resolve("src/main/java/A.java").toString();
        String fileB = tempDir.resolve("src/main/java/B.java").toString();
        Path report = tempDir.resolve("cpd.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <pmd-cpd version="1.0.0" pmdVersion="7.30.0" timestamp="2026-01-01T00:00:00"
                         xmlns="https://pmd-code.org/schema/cpd-report">
                  <file path="%s" totalNumberOfTokens="330"/>
                  <duplication lines="68" tokens="203">
                    <file path="%s" line="90" endline="157" column="42" endcolumn="31"
                          begintoken="1" endtoken="2"/>
                    <file path="%s" line="90" endline="157" column="41" endcolumn="31"
                          begintoken="3" endtoken="4"/>
                    <codefragment><![CDATA[duplicated source]]></codefragment>
                  </duplication>
                  <error filename="%s" msg="failed to read file"/>
                </pmd-cpd>
                """.formatted(fileA.replace("\\", "/"), fileB.replace("\\", "/"), fileA.replace("\\", "/"),
                        fileB.replace("\\", "/")));

        MavenProject project = ParserTestSupport.project(tempDir, "cpd-module");
        List<Finding> findings = new CpdReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding duplication = findings.get(0);
        assertEquals(Tool.CPD, duplication.getTool());
        assertEquals("cpd-module", duplication.getModule());
        assertEquals(Severity.MEDIUM, duplication.getSeverity());
        assertEquals("duplicated-code", duplication.getRule());
        assertEquals("src/main/java/B.java", duplication.getFile());
        assertEquals(90, duplication.getLine());
        assertTrue(duplication.getMessage().startsWith("68 lines, 203 tokens duplicated in 2 files:"));
        assertTrue(duplication.getMessage().contains("A.java"));
        assertTrue(duplication.getMessage().contains("B.java"));

        Finding error = findings.get(1);
        assertEquals(Severity.UNKNOWN, error.getSeverity());
        assertEquals("cpd-error", error.getRule());
        assertEquals("failed to read file", error.getMessage());
    }

    @Test
    void noDuplicationMeansNoFindings() throws Exception {
        Path report = tempDir.resolve("cpd.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <pmd-cpd version="1.0.0" pmdVersion="7.30.0" timestamp="2026-01-01T00:00:00"
                         xmlns="https://pmd-code.org/schema/cpd-report">
                  <file path="/tmp/A.java" totalNumberOfTokens="330"/>
                </pmd-cpd>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "cpd-module");
        List<Finding> findings = new CpdReportParser().parse(report.toFile(), project);

        assertTrue(findings.isEmpty());
    }

    @Test
    void buildsDuplicationMessage() {
        String message = CpdReportParser.duplicationMessage(5, 30, List.of("a.java", "b.java", "c.java"));
        assertEquals("5 lines, 30 tokens duplicated in 3 files: a.java, b.java, c.java", message);

        String single = CpdReportParser.duplicationMessage(1, 5, List.of("a.java"));
        assertEquals("1 lines, 5 tokens duplicated in 1 file: a.java", single);
    }
}