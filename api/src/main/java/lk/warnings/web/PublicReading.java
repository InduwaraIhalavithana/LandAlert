package lk.warnings.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * What everyone may read is the same for everyone, so here nobody is asked who they are. The session is in the database: looking at it
 * would close these addresses to signed-in people when the database is down. Several parts of Spring look, so the cookie is hidden from all.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)   // before the filter of Spring Session
class PublicReading extends OncePerRequestFilter {
    private static final Pattern ADDRESSES = Pattern.compile("GET /api/v1/(divisions|reports|reports/[^/]+/comments)");
    private static final String SESSION = "SESSION";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ADDRESSES.matcher(request.getMethod() + " " + request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public Cookie[] getCookies() {
                Cookie[] all = super.getCookies();
                return all == null ? null : Arrays.stream(all).filter(c -> !SESSION.equals(c.getName())).toArray(Cookie[]::new);
            }
        }, response);
    }
}
