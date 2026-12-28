package ai.swaadh.common;

import org.springframework.http.HttpStatus;

/** An expected failure with a message that is safe and useful to show on screen. */
public class Problem extends RuntimeException {
    public final HttpStatus status;
    public final String code;

    private Problem(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static Problem invalid(String message) {
        return new Problem(HttpStatus.BAD_REQUEST, "invalid", message);
    }

    public static Problem notFound(String message) {
        return new Problem(HttpStatus.NOT_FOUND, "not_found", message);
    }

    public static Problem conflict(String code, String message) {
        return new Problem(HttpStatus.CONFLICT, code, message);
    }

    public static Problem signIn(String message) {
        return new Problem(HttpStatus.UNAUTHORIZED, "sign_in", message);
    }

    public static Problem forbidden(String message) {
        return new Problem(HttpStatus.FORBIDDEN, "forbidden", message);
    }

    public static Problem unavailable(String code, String message) {
        return new Problem(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }

    public static Problem tooMany(String message) {
        return new Problem(HttpStatus.TOO_MANY_REQUESTS, "too_many", message);
    }
}
