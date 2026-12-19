package com.loingr.studio.engine;

/** Any failure of the conversion engine. {@code code} is a stable machine-readable id. */
public class ApkException extends Exception {
    public final String code;

    public ApkException(String code, String message) {
        super(message);
        this.code = code;
    }

    public ApkException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
}
