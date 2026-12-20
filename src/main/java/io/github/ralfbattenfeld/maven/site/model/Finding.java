package io.github.ralfbattenfeld.maven.site.model;

/**
 * A single finding (violation / bug / warning) reported by one of the analyzed
 * tools for one file in one module. Instances are immutable and are produced by
 * the tool specific {@code ReportParser} implementations.
 */
public class Finding {

    private final Tool tool;
    private final String module;
    private final String file;
    private final int line;
    private final int column;
    private final String rule;
    private final String message;
    private final Severity severity;

    public Finding(Tool tool, String module, String file, int line, int column, String rule, String message,
            Severity severity) {
        this.tool = tool;
        this.module = module;
        this.file = file;
        this.line = line;
        this.column = column;
        this.rule = rule;
        this.message = message;
        this.severity = severity;
    }

    public Tool getTool() {
        return tool;
    }

    /**
     * The name of the reactor module this finding belongs to.
     */
    public String getModule() {
        return module;
    }

    /**
     * The source file the finding refers to, made relative to the module base
     * directory when possible, otherwise the absolute path.
     */
    public String getFile() {
        return file;
    }

    /**
     * The line number, or {@code 0} when the tool did not report one.
     */
    public int getLine() {
        return line;
    }

    /**
     * The column number, or {@code 0} when the tool did not report one.
     */
    public int getColumn() {
        return column;
    }

    /**
     * The tool specific rule identifier (PMD rule, SpotBugs bug type, Checkstyle
     * check, Error Prone check name, ...).
     */
    public String getRule() {
        return rule;
    }

    /**
     * The human readable description of the finding.
     */
    public String getMessage() {
        return message;
    }

    public Severity getSeverity() {
        return severity;
    }

    /**
     * Returns {@code true} when this finding has a meaningful location, i.e. a
     * file name and a positive line number.
     */
    public boolean hasLocation() {
        return file != null && !file.isEmpty() && line > 0;
    }
}