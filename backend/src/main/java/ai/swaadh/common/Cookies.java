package ai.swaadh.common;

import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public final class Cookies {
    private Cookies() {}

    public static String read(HttpServletRequest request, String name) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (cookie.getName().equals(name)) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    /** The path keeps each cookie to its own app, or for guests to their own table. */
    public static void write(HttpServletRequest request, HttpServletResponse response, String name, String value,
            String path, Duration age) {
        ResponseCookie cookie = ResponseCookie.from(name, value).httpOnly(true).secure(request.isSecure())
                .sameSite("Strict").path(path).maxAge(age).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
