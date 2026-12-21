package com.galen.arachnid.frontier;

/** The frontier could not be read or written. */
public class FrontierException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public FrontierException(String message) {
        super(message);
    }

    public FrontierException(String message, Throwable cause) {
        super(message, cause);
    }
}
