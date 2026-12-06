package com.shelfsync;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

@Configuration
class ApiSecurity {
    @Bean
    SecurityContextRepository securityContexts() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, SecurityContextRepository contexts, GoogleSignIn google) throws Exception {
        if (google.enabled()) {
            http.oauth2Login(oauth -> oauth.clientRegistrationRepository(google.clients())
                .authorizedClientRepository(GoogleSignIn.NO_TOKEN_STORAGE)
                .successHandler(google::success).failureHandler(google::failure));
        }
        return http.securityContext(context -> context.securityContextRepository(contexts))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/api/v1/auth/csrf", "/api/v1/auth/login",
                    "/api/v1/auth/reset", "/api/v1/auth/recover", "/api/v1/auth/accept",
                    "/api/v1/provisioning", "/api/v1/auth/providers",
                    GoogleSignIn.START, "/login/oauth2/code/google").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, cause) ->
                response.sendError(401)))
            .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
            .build();
    }
}
