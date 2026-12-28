package ai.swaadh.config;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import ai.swaadh.common.Tenant;
import ai.swaadh.model.DiningTableRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** A guest's link names a table, and the table says which restaurant. Staff and kitchen get theirs from the sign-in. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class TenantFilter extends OncePerRequestFilter {
    private static final Pattern GUEST = Pattern.compile("^/api/tables/([A-Za-z0-9_-]{1,64})(?:/.*)?$");

    private final DiningTableRepository tables;

    TenantFilter(DiningTableRepository tables) {
        this.tables = tables;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Tenant.clear();
        try {
            Matcher guest = GUEST.matcher(request.getRequestURI());
            if (guest.matches()) {
                tables.findByQrToken(guest.group(1)).ifPresent(table -> Tenant.set(table.restaurantId));
            }
            chain.doFilter(request, response);
        } finally {
            Tenant.clear();
        }
    }
}
