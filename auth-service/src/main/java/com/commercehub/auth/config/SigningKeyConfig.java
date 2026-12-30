package com.commercehub.auth.config;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
public class SigningKeyConfig {

    @Bean
    RSAKey signingKey(@Value("${auth.key-store}") Resource keyStore,
                      @Value("${auth.key-password}") char[] password,
                      @Value("${auth.key-alias}") String alias) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream stream = keyStore.getInputStream()) {
            keys.load(stream, password);
        }
        if (!(keys.getKey(alias, password) instanceof RSAPrivateKey privateKey)
                || !(keys.getCertificate(alias).getPublicKey() instanceof RSAPublicKey publicKey)
                || publicKey.getModulus().bitLength() < 2048) {
            throw new IllegalStateException("The signing alias must identify an RSA key of at least 2048 bits.");
        }
        return new RSAKey.Builder(publicKey).privateKey(privateKey).keyIDFromThumbprint().build();
    }

    @Bean
    JWKSource<SecurityContext> jwkSource(RSAKey signingKey) {
        return new ImmutableJWKSet<>(new JWKSet(signingKey));
    }

    @Bean
    JwtDecoder jwtDecoder(RSAKey signingKey) throws Exception {
        return NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
    }
}
