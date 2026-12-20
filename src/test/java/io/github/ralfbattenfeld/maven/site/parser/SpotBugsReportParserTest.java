package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.ralfbattenfeld.maven.site.model.Finding;
import io.github.ralfbattenfeld.maven.site.model.Severity;
import io.github.ralfbattenfeld.maven.site.model.Tool;

class SpotBugsReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesBugInstances() throws Exception {
        Path report = tempDir.resolve("spotbugsXml.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <BugCollection sequence="0" release="" collectionDate="2024-01-01T00:00:00">
                  <BugInstance type="NP_NULL_PARAM_DEREF" abbrev="NP" category="CORRECTNESS" rank="16" priority="1">
                    <Class classname="com.foo.Bar">
                      <SourceLine classname="com.foo.Bar" start="10" end="20"
                                  sourcepath="src/main/java/com/foo/Bar.java"/>
                    </Class>
                    <Method classname="com.foo.Bar" name="doIt" sig="()V"/>
                    <LongMessage>Null pointer dereference</LongMessage>
                    <ShortMessage>Null pointer dereference</ShortMessage>
                  </BugInstance>
                  <BugInstance type="EI_EXPOSE_REP" abbrev="EI2" category="MALICIOUS_CODE" rank="3" priority="2">
                    <Class classname="com.foo.Baz">
                      <SourceLine classname="com.foo.Baz" start="5" sourcepath="src/main/java/com/foo/Baz.java"/>
                    </Class>
                    <ShortMessage>May expose internal representation</ShortMessage>
                  </BugInstance>
                </BugCollection>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "spotbugs-module");
        List<Finding> findings = new SpotBugsReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.SPOTBUGS, first.getTool());
        assertEquals("spotbugs-module", first.getModule());
        assertEquals("src/main/java/com/foo/Bar.java", first.getFile());
        assertEquals(10, first.getLine());
        assertEquals("NP_NULL_PARAM_DEREF (CORRECTNESS)", first.getRule());
        assertEquals(Severity.HIGH, first.getSeverity());
        assertEquals("Null pointer dereference", first.getMessage());

        Finding second = findings.get(1);
        assertEquals("EI_EXPOSE_REP (MALICIOUS_CODE)", second.getRule());
        assertEquals(Severity.MEDIUM, second.getSeverity());
        assertEquals("May expose internal representation", second.getMessage());
    }

    @Test
    void fallsBackToClassNameWhenNoSourcePath() throws Exception {
        Path report = tempDir.resolve("spotbugsXml.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <BugCollection sequence="0">
                  <BugInstance type="UWF_FIELD_NOT_NULL" abbrev="UWF" category="Performance" rank="5" priority="3">
                    <Class classname="com.foo.Qux"/>
                    <Method classname="com.foo.Qux" name="init"/>
                    <ShortMessage>Field not initialized in constructor</ShortMessage>
                  </BugInstance>
                </BugCollection>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "m");
        List<Finding> findings = new SpotBugsReportParser().parse(report.toFile(), project);

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals("com.foo.Qux", finding.getFile());
        assertEquals(0, finding.getLine());
        assertEquals(Severity.LOW, finding.getSeverity());
    }

    @Test
    void mapsPriorityAndRank() {
        assertEquals(Severity.HIGH, SpotBugsReportParser.mapSeverity(1, 0));
        assertEquals(Severity.MEDIUM, SpotBugsReportParser.mapSeverity(2, 0));
        assertEquals(Severity.LOW, SpotBugsReportParser.mapSeverity(3, 0));
        assertEquals(Severity.HIGH, SpotBugsReportParser.mapSeverity(0, 2));
        assertEquals(Severity.MEDIUM, SpotBugsReportParser.mapSeverity(0, 7));
        assertEquals(Severity.LOW, SpotBugsReportParser.mapSeverity(0, 15));
        assertEquals(Severity.UNKNOWN, SpotBugsReportParser.mapSeverity(0, 0));
    }
}