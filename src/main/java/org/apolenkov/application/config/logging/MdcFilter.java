package org.apolenkov.application.config.logging;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Filter that puts request-scoped values into MDC for logging: {@code requestId} links the lines of one
 * request, {@code userRef} is a fingerprint of the signed-in login (see {@link LogFingerprint}).
 *
 * <p>Not a Spring bean on purpose: {@code SecurityConfig} adds it to the security filter chain after the
 * security context is loaded. As a bean it would also run as a separate servlet filter and replace the
 * request id in the middle of a request.</p>
 */
public final class MdcFilter implements Filter {

    private static final String REQUEST_ID_HEADER = "X-Request-ID";
    private static final String REQUEST_ID_MDC_KEY = "requestId";
    private static final String USER_REF_MDC_KEY = "userRef";
    private static final Pattern VALID_REQUEST_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {

        final HttpServletRequest httpRequest = (HttpServletRequest) request;
        final HttpServletResponse httpResponse = (HttpServletResponse) response;

        try {
            // Generate or extract request ID
            final String requestId = extractOrGenerateRequestId(httpRequest);
            MDC.put(REQUEST_ID_MDC_KEY, requestId);

            // Set response header for client correlation
            httpResponse.setHeader(REQUEST_ID_HEADER, requestId);

            // Fingerprint of the signed-in login: links a user's log lines without writing the email
            final String userRef = extractUserRef();
            if (userRef != null) {
                MDC.put(USER_REF_MDC_KEY, userRef);
            }

            chain.doFilter(request, response);

        } finally {
            // Clean up MDC to prevent memory leaks
            MDC.remove(REQUEST_ID_MDC_KEY);
            MDC.remove(USER_REF_MDC_KEY);
        }
    }

    private String extractOrGenerateRequestId(final HttpServletRequest request) {
        final String requestId = request.getHeader(REQUEST_ID_HEADER);
        // A client-supplied id goes into every log line of the request: accept only a short plain token
        if (requestId != null && VALID_REQUEST_ID.matcher(requestId).matches()) {
            return requestId;
        }
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private String extractUserRef() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName())) {
            return LogFingerprint.of(authentication.getName());
        }
        return null;
    }
}
