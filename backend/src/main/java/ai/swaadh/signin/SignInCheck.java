package ai.swaadh.signin;

import java.util.Set;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import ai.swaadh.common.Cookies;
import ai.swaadh.common.Problem;
import ai.swaadh.common.Tenant;
import ai.swaadh.model.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Blocks every kitchen and staff request without the right sign-in, and fixes the request to the signed-in
 * restaurant. Only signing in and creating an account are open.
 */
@Component
public class SignInCheck implements HandlerInterceptor {
    public static final String COOKIE = "swaadh_sign_in";
    private static final Set<String> OPEN = Set.of("/api/kitchen/sign-in", "/api/staff/sign-in", "/api/staff/sign-in/owner",
            "/api/staff/sign-up");

    private final SignInService signIns;

    SignInCheck(SignInService signIns) {
        this.signIns = signIns;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getServletPath();
        if (OPEN.contains(path)) {
            return true;
        }
        SignInService.Who who = signIns.who(Cookies.read(request, COOKIE)).orElseThrow(() -> Problem.signIn("Please sign in."));
        Role role = who.role();
        boolean allowed = path.startsWith("/api/kitchen/") ? role == Role.KITCHEN
                : path.startsWith("/api/staff/owner/") ? role == Role.OWNER
                : role == Role.STAFF || role == Role.OWNER;
        if (!allowed) {
            throw Problem.forbidden(role == Role.STAFF ? "Only the owner can do this. Sign in with the owner's account."
                    : "This sign-in doesn't give access to this.");
        }
        Tenant.set(who.restaurantId());
        request.setAttribute(Role.class.getName(), role);
        return true;
    }
}
