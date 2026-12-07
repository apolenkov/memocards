package org.apolenkov.application.config.security;

import com.vaadin.flow.spring.security.VaadinSecurityConfigurer;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.config.logging.MdcFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.header.HeaderWriterFilter;

/**
 * Spring Security configuration for the application.
 * Provides authentication, authorization, and security headers.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

    /**
     * Content Security Policy for the Vaadin UI. Vaadin Flow needs 'unsafe-inline' and 'unsafe-eval'
     * for its bootstrap script and for the JavaScript the server sends to the client engine
     * (see the Vaadin security docs), so the policy mainly blocks foreign origins, plugins and framing.
     */
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; "
            + "script-src 'self' 'unsafe-inline' 'unsafe-eval'; "
            + "style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; "
            + "font-src 'self' data:; "
            + "connect-src 'self'; "
            + "object-src 'none'; "
            + "base-uri 'self'; "
            + "form-action 'self'; "
            + "frame-ancestors 'none'";

    private final MdcFilter mdcFilter = new MdcFilter();

    /**
     * Configures HTTP security including CSRF protection and security headers.
     *
     * @param http the HttpSecurity builder
     * @return configured SecurityFilterChain
     */
    @Bean
    public SecurityFilterChain securityFilterChain(final HttpSecurity http) {
        // Configure public resources and actuator endpoints
        http.authorizeHttpRequests(auth -> auth
                // Public static resources (icons, images, etc.)
                .requestMatchers("/icons/**", "/styles/memocards/**")
                .permitAll()
                // Actuator: health and info are public. Prometheus scrapes /actuator/prometheus
                // inside the Docker network; the edge proxy returns 404 for it. Everything else
                // under /actuator needs the ADMIN role.
                .requestMatchers(
                        RouteConstants.ACTUATOR_HEALTH,
                        RouteConstants.ACTUATOR_INFO,
                        RouteConstants.ACTUATOR_PROMETHEUS)
                .permitAll()
                .requestMatchers(RouteConstants.ACTUATOR_BASE_PATH)
                .hasAuthority(SecurityConstants.ROLE_ADMIN));

        // Configure Vaadin's security using VaadinSecurityConfigurer
        http.with(
                VaadinSecurityConfigurer.vaadin(),
                configurer -> configurer.loginView(
                        RouteConstants.ROOT_PATH + RouteConstants.LOGIN_ROUTE, RouteConstants.ROOT_PATH));

        // Authentication and access control
        http.exceptionHandling(ex -> ex.authenticationEntryPoint(
                new LoginUrlAuthenticationEntryPoint(RouteConstants.ROOT_PATH + RouteConstants.LOGIN_ROUTE)));

        // Logout configuration with session cleanup
        http.logout(logout -> logout.logoutUrl(RouteConstants.ROOT_PATH + RouteConstants.LOGOUT_ROUTE)
                .logoutSuccessUrl(RouteConstants.ROOT_PATH + RouteConstants.HOME_ROUTE)
                .deleteCookies("JSESSIONID", "remember-me")
                .invalidateHttpSession(true));

        // Enhanced security headers for protection against common attacks
        http.headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                .contentTypeOptions(contentTypeOptions -> {}) // MIME sniffing protection
                .httpStrictTransportSecurity(
                        hstsConfig -> hstsConfig.maxAgeInSeconds(31536000)) // Enforce HTTPS for 1 year
                .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                // Vaadin forwards page requests to its own servlet; headers written lazily on
                // commit were lost on that path, so write them before the request is handled.
                .withObjectPostProcessor(writeHeadersEagerly()));

        // Add filters for request processing
        // Right after the security context is loaded, so header, CSRF and logout lines carry requestId and userRef
        http.addFilterAfter(mdcFilter, SecurityContextHolderFilter.class);

        return http.build();
    }

    /**
     * Makes the header filter write security headers before the request is handled.
     *
     * @return post-processor for {@link HeaderWriterFilter}
     */
    private static ObjectPostProcessor<HeaderWriterFilter> writeHeadersEagerly() {
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends HeaderWriterFilter> O postProcess(final O filter) {
                filter.setShouldWriteHeadersEagerly(true);
                return filter;
            }
        };
    }

    /**
     * Creates the provider that checks sign-ins: the password check of the user store, behind a limit on
     * failed sign-ins per client address. Form login and the login page both use it.
     *
     * @param userDetailsService user store
     * @param passwordEncoder password encoder
     * @param failedLoginMonitor counter of failed sign-ins per client address
     * @return authentication provider for the authentication manager
     */
    @Bean
    public AuthenticationProvider authenticationProvider(
            final UserDetailsService userDetailsService,
            final PasswordEncoder passwordEncoder,
            final FailedLoginMonitor failedLoginMonitor) {
        final DaoAuthenticationProvider passwordProvider = new DaoAuthenticationProvider(userDetailsService);
        passwordProvider.setPasswordEncoder(passwordEncoder);
        return new RateLimitedAuthenticationProvider(passwordProvider, failedLoginMonitor);
    }

    /**
     * Creates password encoder for secure password hashing.
     *
     * @return BCrypt password encoder
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
