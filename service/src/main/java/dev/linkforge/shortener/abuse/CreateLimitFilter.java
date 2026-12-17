package dev.linkforge.shortener.abuse;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Limits link creation per client before the body is read. Redirects are never limited. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class CreateLimitFilter extends OncePerRequestFilter {

    private final CreateLimiter limiter;

    CreateLimitFilter(CreateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Duration wait = limiter.tryAcquire(ClientKey.of(request.getRemoteAddr()));
        if (wait.isZero()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(wait.plusMillis(999).toSeconds()));
        response.setContentType("application/problem+json");
        response.getWriter().write("""
                {"title":"Too Many Requests","status":429,"detail":"link creation limit reached"}""");
    }
}
