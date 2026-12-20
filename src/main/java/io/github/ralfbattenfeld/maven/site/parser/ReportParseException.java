package io.github.ralfbattenfeld.maven.site.parser;

/**
 * Signals that a tool specific findings file could not be read or parsed. This
 * is never fatal for the overall collection: the collector logs it and continues
 * with the remaining modules and tools.
 */
public class ReportParseException extends Exception {

    private static final long serialVersionUID = 1L;

    public ReportParseException(String message) {
        super(message);
    }

    public ReportParseException(String message, Throwable cause) {
        super(message, cause);
    }
}