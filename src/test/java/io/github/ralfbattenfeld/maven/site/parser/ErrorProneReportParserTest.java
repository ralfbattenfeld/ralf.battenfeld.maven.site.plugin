package io.github.ralfbattenfeld.maven.site.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

class ErrorProneReportParserTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesXmlFindings() throws Exception {
        Path report = tempDir.resolve("error-prone.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <error-prone>
                  <finding file="src/main/java/Foo.java" line="12" column="5" check="MissingOverride"
                           severity="warning" message="Method does not override a supertype method"/>
                  <finding file="src/main/java/Bar.java" line="30" check="StrictUnusedVariable"
                           severity="error" message="Unused variable: x"/>
                </error-prone>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.ERROR_PRONE, first.getTool());
        assertEquals("ep-module", first.getModule());
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(12, first.getLine());
        assertEquals(5, first.getColumn());
        assertEquals("MissingOverride", first.getRule());
        assertEquals(Severity.MEDIUM, first.getSeverity());

        Finding second = findings.get(1);
        assertEquals("StrictUnusedVariable", second.getRule());
        assertEquals(Severity.HIGH, second.getSeverity());
    }

    @Test
    void parsesPlainTextJavacDiagnostics() throws Exception {
        Path report = tempDir.resolve("error-prone.txt");
        Files.writeString(report, """
                src/main/java/Foo.java:12: warning: [MissingOverride] method does not override a supertype method
                src/main/java/Bar.java:30: error: [StrictUnusedVariable] unused variable: x
                [INFO] some unrelated build log line that must be ignored
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding first = findings.get(0);
        assertEquals("src/main/java/Foo.java", first.getFile());
        assertEquals(12, first.getLine());
        assertEquals("MissingOverride", first.getRule());
        assertEquals(Severity.MEDIUM, first.getSeverity());
        assertEquals("method does not override a supertype method", first.getMessage());

        Finding second = findings.get(1);
        assertEquals(Severity.HIGH, second.getSeverity());
        assertEquals("StrictUnusedVariable", second.getRule());
    }

    @Test
    void parsesMavenCompilerLogLinesWithDeduplication() throws Exception {
        String base = tempDir.toRealPath() + "/src/main/java/demo/Foo.java";
        Path report = tempDir.resolve("error-prone.txt");
        Files.writeString(report, """
                [INFO] --- maven-compiler-plugin:3.13.0:compile (default-compile) @ ep-module ---
                [WARNING] %s:[9,19] [MissingOverride] toString overrides method in Date; expected @Override
                    (see https://errorprone.info/bugpattern/MissingOverride)
                [ERROR] %s:[9,19] [MissingOverride] toString overrides method in Date; expected @Override
                [INFO] ------------------------------------------------------------------------
                [ERROR] Failed to execute goal org.apache.maven.plugins:maven-compiler-plugin:3.13.0:compile
                [ERROR] %s:[9,19] [MissingOverride] toString overrides method in Date; expected @Override
                [ERROR] -> [Help 1]
                """.formatted(base, base, base));

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        // Maven prints compilation errors twice; identical diagnostics must collapse into one.
        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(Tool.ERROR_PRONE, finding.getTool());
        assertEquals("ep-module", finding.getModule());
        assertEquals("src/main/java/demo/Foo.java", finding.getFile());
        assertEquals(9, finding.getLine());
        assertEquals(19, finding.getColumn());
        assertEquals("MissingOverride", finding.getRule());
        // The [WARNING] level prefix acts as the severity.
        assertEquals(Severity.MEDIUM, finding.getSeverity());
        assertEquals("toString overrides method in Date; expected @Override", finding.getMessage());
    }

    @Test
    void parsesMavenErrorLinesAndJavacLinesWithLevelPrefix() throws Exception {
        Path report = tempDir.resolve("error-prone.txt");
        Files.writeString(report, """
                \u001B[1;31m[ERROR]\u001B[0m /abs/other/place/Bar.java:[3,1] [StrictUnusedVariable] unused variable: x
                [WARNING] src/main/java/Baz.java:7: warning: [MissingOverride] method does not override
                [INFO] unrelated line
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding error = findings.get(0);
        // Absolute paths outside the module are kept as-is (separators normalized).
        assertEquals("/abs/other/place/Bar.java", error.getFile());
        assertEquals(3, error.getLine());
        assertEquals(1, error.getColumn());
        assertEquals("StrictUnusedVariable", error.getRule());
        // The [ERROR] level prefix maps to High.
        assertEquals(Severity.HIGH, error.getSeverity());

        Finding warning = findings.get(1);
        assertEquals("src/main/java/Baz.java", warning.getFile());
        assertEquals(7, warning.getLine());
        assertEquals(0, warning.getColumn());
        // An explicit javac severity keyword wins over the log level.
        assertEquals(Severity.MEDIUM, warning.getSeverity());
    }

    @Test
    void parsesWindowsStylePathsWithCrlfLineEndings() throws Exception {
        // On Windows, Maven and javac print paths with backslashes, and captured
        // logs typically use CRLF line endings; both must parse like their Unix
        // counterparts and the separators must be normalized to '/'.
        Path report = tempDir.resolve("error-prone.txt");
        Files.write(report, String.join("\r\n",
                "[WARNING] src\\main\\java\\demo\\Foo.java:[9,19] [MissingOverride] expected @Override",
                "C:\\projects\\demo\\Bar.java:12: warning: [StrictUnusedVariable] unused variable: x",
                "").getBytes(StandardCharsets.UTF_8));

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);

        assertEquals(2, findings.size());

        Finding maven = findings.get(0);
        assertEquals("src/main/java/demo/Foo.java", maven.getFile());
        assertEquals(9, maven.getLine());
        assertEquals(19, maven.getColumn());
        assertEquals("MissingOverride", maven.getRule());
        assertEquals(Severity.MEDIUM, maven.getSeverity());

        Finding javac = findings.get(1);
        assertEquals("C:/projects/demo/Bar.java", javac.getFile());
        assertEquals(12, javac.getLine());
        assertEquals("StrictUnusedVariable", javac.getRule());
        assertEquals(Severity.MEDIUM, javac.getSeverity());
    }

    @Test
    void parsesUtf16AndBomPrefixedCaptures() throws Exception {
        // Windows PowerShell 5.1 redirects native output as UTF-16LE with a BOM,
        // and Out-File/Tee-Object prepend a UTF-8 BOM; both encodings must be
        // detected and decoded instead of producing mojibake.
        String diagnostic = "[WARNING] src/main/java/demo/Foo.java:[9,19] [MissingOverride] expected @Override\n";

        Path utf16 = tempDir.resolve("error-prone-utf16.txt");
        Files.write(utf16, ("\uFEFF" + diagnostic).getBytes(StandardCharsets.UTF_16LE));

        Path bom = tempDir.resolve("error-prone-bom.txt");
        Files.write(bom, ("\uFEFF" + diagnostic).getBytes(StandardCharsets.UTF_8));

        MavenProject project = ParserTestSupport.project(tempDir, "ep-module");

        List<Finding> fromUtf16 = new ErrorProneReportParser().parse(utf16.toFile(), project);
        assertEquals(1, fromUtf16.size());
        assertEquals("src/main/java/demo/Foo.java", fromUtf16.get(0).getFile());
        assertEquals("MissingOverride", fromUtf16.get(0).getRule());

        List<Finding> fromBom = new ErrorProneReportParser().parse(bom.toFile(), project);
        assertEquals(1, fromBom.size());
        assertEquals("src/main/java/demo/Foo.java", fromBom.get(0).getFile());
        assertEquals(9, fromBom.get(0).getLine());
    }

    @Test
    void returnsEmptyForBlankFile() throws Exception {
        Path report = tempDir.resolve("error-prone.xml");
        Files.writeString(report, "   \n  ");

        MavenProject project = ParserTestSupport.project(tempDir, "m");
        List<Finding> findings = new ErrorProneReportParser().parse(report.toFile(), project);
        assertEquals(0, findings.size());
    }

    @Test
    void mapsSeverityKeywords() {
        assertEquals(Severity.HIGH, ErrorProneReportParser.mapSeverity("error"));
        assertEquals(Severity.HIGH, ErrorProneReportParser.mapSeverity("MUST_FIX"));
        assertEquals(Severity.MEDIUM, ErrorProneReportParser.mapSeverity("warning"));
        assertEquals(Severity.MEDIUM, ErrorProneReportParser.mapSeverity("suggestion"));
        assertEquals(Severity.LOW, ErrorProneReportParser.mapSeverity("note"));
        assertEquals(Severity.UNKNOWN, ErrorProneReportParser.mapSeverity(null));
        assertEquals(Severity.UNKNOWN, ErrorProneReportParser.mapSeverity("weird"));
    }
}