package com.miniecommerce.gateway.adapter.in.web;

import java.nio.charset.StandardCharsets;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

/**
 * Internal money commands always require a service permission, even with the dev public bypass.
 */
@Component
public class InternalServiceAuthorizationGatewayFilterFactory
        extends AbstractGatewayFilterFactory<InternalServiceAuthorizationGatewayFilterFactory.Config> {
    private final NimbusReactiveJwtDecoder decoder;
    private final GatewayErrorResponseWriter errors;

    public InternalServiceAuthorizationGatewayFilterFactory(GatewayErrorResponseWriter errors,
                                                            @Value("${security.jwt.secret:mini-ecommerce-auth-dev-secret-key-change-me}") String secret) {
        super(Config.class);
        this.errors = errors;
        decoder = NimbusReactiveJwtDecoder.withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("auth_service"));
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7))
                return errors.write(exchange, HttpStatus.UNAUTHORIZED, "Service token required");
            return decoder.decode(header.substring(7).trim()).flatMap(jwt -> {
                var permissions = jwt.getClaimAsStringList("permissions");
                if (permissions == null || !permissions.contains("ledger.write"))
                    return errors.write(exchange, HttpStatus.FORBIDDEN, "ledger.write permission required");
                return chain.filter(exchange);
            }).onErrorResume(JwtException.class, error -> errors.write(exchange, HttpStatus.UNAUTHORIZED, "Invalid service token"));
        };
    }

    public static class Config {
    }
}
