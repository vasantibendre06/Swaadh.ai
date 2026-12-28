package ai.swaadh.config;

import java.io.IOException;

import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import ai.swaadh.signin.SignInCheck;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Page addresses for the three web apps, and the sign-in check on kitchen and staff requests. */
@Configuration
class WebConfig implements WebMvcConfigurer {
    private final SignInCheck signInCheck;

    WebConfig(SignInCheck signInCheck) {
        this.signInCheck = signInCheck;
    }

    @Override
    public void addViewControllers(ViewControllerRegistry pages) {
        pages.addViewController("/t/{table}").setViewName("forward:/customer/index.html");
        pages.addViewController("/kitchen").setViewName("forward:/kitchen/index.html");
        pages.addViewController("/staff").setViewName("forward:/staff/index.html");
        // The owner uses the same app as staff, at their own address.
        pages.addViewController("/owner").setViewName("forward:/staff/index.html");
        pages.addViewController("/").setViewName("forward:/index.html");
    }

    @Override
    public void addInterceptors(InterceptorRegistry checks) {
        checks.addInterceptor(signInCheck).addPathPatterns("/api/kitchen/**", "/api/staff/**");
    }

    @Component
    static class SecurityHeaders extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("X-Frame-Options", "DENY");
            // The table's secret code is in the page address, so it must not leak to other sites.
            response.setHeader("Referrer-Policy", "no-referrer");
            response.setHeader("Content-Security-Policy",
                    "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'");
            // Dish photos are public and change address when they change, so phones may keep them.
            String path = request.getRequestURI();
            if (path.startsWith("/api/") && !path.matches("/api/dishes/\\d+/image")) {
                response.setHeader("Cache-Control", "no-store");
            } else if (path.matches("/(?:customer|kitchen|staff)/assets/.+")) {
                // Built files carry a fingerprint in their name, so a new version always has a new address.
                response.setHeader("Cache-Control", "public, max-age=31536000, immutable");
            } else if (!path.startsWith("/api/")) {
                // Pages must be checked every time, or a phone keeps showing an old version of the app.
                response.setHeader("Cache-Control", "no-cache");
            }
            chain.doFilter(request, response);
        }
    }
}
