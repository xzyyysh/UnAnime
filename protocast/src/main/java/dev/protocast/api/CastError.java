package dev.protocast.api;

public final class CastError extends Exception {

    public final String code;

    public CastError(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public CastError(String code, String message) {
        this(code, message, null);
    }
}
