package com.officekind.quotes.config;

import com.adventsys.platform.context.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Establishes who is calling, from the platform's signed token and nothing else.
 *
 * <p>What this replaces matters more than what it adds. The previous filter trusted
 * {@code X-Org-Id} and {@code X-User-Id} request headers and, when they were absent, fell back to
 * a hard-coded organisation — so any caller could read or write any organisation's quotes by
 * setting a header, or by setting none. Identity now comes only from a signature this service
 * verifies and cannot forge.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String token = extractBearer(request);
            if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                jwtService.validateToken(token).ifPresent(claims -> {
                    String userId = claims.getSubject();
                    String tenantId = claims.get("tenantId", String.class);

                    // A token with no tenant establishes no identity here. Every row this service
                    // owns is tenant-scoped, so there is nothing such a caller could be allowed to
                    // do — and letting it authenticate turns a bad credential into a 500 from the
                    // first repository call instead of the 403 it is.
                    if (!StringUtils.hasText(tenantId)) {
                        log.debug("Rejected a valid token with no tenantId claim");
                        return;
                    }

                    @SuppressWarnings("unchecked")
                    List<String> roles = claims.get("roles", List.class);
                    List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                    if (roles != null) {
                        roles.forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
                    }

                    var auth = new UsernamePasswordAuthenticationToken(userId, null, authorities);
                    auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(auth);

                    TenantContext.setTenantId(tenantId);
                    TenantContext.setCurrentUser(userId);
                });
            }
            filterChain.doFilter(request, response);
        } finally {
            // Tomcat pools threads; a tenant left on a thread-local is the next request's bug.
            TenantContext.clear();
        }
    }

    private String extractBearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
