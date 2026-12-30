package io.github.yetounal.gsctl.client;

public class GeoServerException extends RuntimeException {

    private final int statusCode;

    public GeoServerException(String message) {
        super(message);
        this.statusCode = -1;
    }

    public GeoServerException(String message, Throwable cause) {
        super(message, cause);
        this.statusCode = -1;
    }

    public GeoServerException(int statusCode, String message) {
        super("GeoServer HTTP " + statusCode + ": " + message);
        this.statusCode = statusCode;
    }

    public int statusCode() {
        return statusCode;
    }
}
