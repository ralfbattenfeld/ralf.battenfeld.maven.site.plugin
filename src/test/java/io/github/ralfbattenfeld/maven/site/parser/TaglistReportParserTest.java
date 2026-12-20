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

class TaglistReportParserTest {

    @TempDir
    Path tempDir;

    /**
     * Content captured from a real {@code taglist.xml} written by
     * {@code taglist-maven-plugin} 3.3.1 (namespace included, as generated).
     */
    @Test
    void reportsEveryTaggedLine() throws Exception {
        Path report = tempDir.resolve("taglist.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <report xsi:schemaLocation="https://www.mojohaus.org/TAGLISTOUTPUT/1.0.0 https://www.mojohaus.org/taglist-maven-plugin/xsd/taglistOutput-1.0.0.xsd"
                    xmlns="https://www.mojohaus.org/TAGLISTOUTPUT/1.0.0"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                  <tags>
                    <tag name="@todo" count="0" />
                    <tag name="TODO" count="2">
                      <files>
                        <file name="demo.Foo" count="2">
                          <comments>
                            <comment>
                              <lineNumber>4</lineNumber>
                              <comment>fix this later</comment>
                            </comment>
                            <comment>
                              <lineNumber>9</lineNumber>
                              <comment>add javadoc</comment>
                            </comment>
                          </comments>
                        </file>
                      </files>
                    </tag>
                    <tag name="FIXME" count="1">
                      <files>
                        <file name="demo.Foo" count="1">
                          <comments>
                            <comment>
                              <lineNumber>6</lineNumber>
                              <comment>broken when concurrency is high</comment>
                            </comment>
                          </comments>
                        </file>
                      </files>
                    </tag>
                  </tags>
                </report>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "taglist-module");
        List<Finding> findings = new TaglistReportParser().parse(report.toFile(), project);

        // The empty @todo tag contributes nothing; the two TODO and one FIXME line do.
        assertEquals(3, findings.size());

        Finding first = findings.get(0);
        assertEquals(Tool.TAGLIST, first.getTool());
        assertEquals("taglist-module", first.getModule());
        assertEquals("demo.Foo", first.getFile());
        assertEquals(4, first.getLine());
        assertEquals("TODO", first.getRule());
        assertEquals("fix this later", first.getMessage());
        assertEquals(Severity.LOW, first.getSeverity());

        assertEquals("TODO", findings.get(1).getRule());
        assertEquals(9, findings.get(1).getLine());
        assertEquals("add javadoc", findings.get(1).getMessage());

        Finding fixme = findings.get(2);
        assertEquals("FIXME", fixme.getRule());
        assertEquals(6, fixme.getLine());
        assertEquals("broken when concurrency is high", fixme.getMessage());
        assertEquals(Severity.LOW, fixme.getSeverity());
    }

    @Test
    void tagsWithoutOccurrencesMeanNoFindings() throws Exception {
        Path report = tempDir.resolve("taglist.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <report xmlns="https://www.mojohaus.org/TAGLISTOUTPUT/1.0.0">
                  <tags>
                    <tag name="@todo" count="0" />
                    <tag name="TODO" count="0" />
                  </tags>
                </report>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "taglist-module");
        List<Finding> findings = new TaglistReportParser().parse(report.toFile(), project);

        assertTrue(findings.isEmpty());
    }

    @Test
    void commentWithoutTextGetsFallbackMessage() throws Exception {
        Path report = tempDir.resolve("taglist.xml");
        Files.writeString(report, """
                <?xml version="1.0" encoding="UTF-8"?>
                <report xmlns="https://www.mojohaus.org/TAGLISTOUTPUT/1.0.0">
                  <tags>
                    <tag name="TODO" count="1">
                      <files>
                        <file name="demo.Bar" count="1">
                          <comments>
                            <comment>
                              <lineNumber>3</lineNumber>
                              <comment></comment>
                            </comment>
                          </comments>
                        </file>
                      </files>
                    </tag>
                  </tags>
                </report>
                """);

        MavenProject project = ParserTestSupport.project(tempDir, "taglist-module");
        List<Finding> findings = new TaglistReportParser().parse(report.toFile(), project);

        assertEquals(1, findings.size());
        assertEquals("TODO marker without description", findings.get(0).getMessage());
    }
}