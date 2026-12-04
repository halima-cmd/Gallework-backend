package gallework_backend.auth.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class GoogleTokenVerifierTests {

    private static final String CLIENT_ID = "mon-client.apps.googleusercontent.com";

    private GoogleTokenVerifier verifierReturning(Consumer<Map<String, Object>> customize) {
        Jwt.Builder b = Jwt.withTokenValue("token").header("alg", "RS256")
                .issuer("https://accounts.google.com")
                .audience(List.of(CLIENT_ID))
                .subject("google-sub-123")
                .claim("email", "Awa.Diop@gmail.com")
                .claim("email_verified", true)
                .claim("given_name", "Awa")
                .claim("family_name", "Diop")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300));
        b.claims(customize);
        JwtDecoder decoder = mock(JwtDecoder.class);
        when(decoder.decode(anyString())).thenReturn(b.build());
        return new GoogleTokenVerifier(CLIENT_ID, decoder);
    }

    @Test
    void validTokenReturnsProfile() {
        GoogleProfile p = verifierReturning(c -> { }).verify("token");
        assertThat(p).isEqualTo(new GoogleProfile("google-sub-123", "awa.diop@gmail.com", "Awa", "Diop"));
    }

    @Test
    void rejectsWrongAudience() {
        assertInvalid(verifierReturning(c -> c.put("aud", List.of("autre-client"))));
    }

    @Test
    void rejectsWrongIssuer() {
        assertInvalid(verifierReturning(c -> c.put("iss", "https://evil.example")));
    }

    @Test
    void rejectsUnverifiedEmail() {
        assertInvalid(verifierReturning(c -> c.put("email_verified", false)));
    }

    @Test
    void rejectsBadSignatureOrExpiredToken() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        when(decoder.decode(anyString())).thenThrow(new BadJwtException("expired"));
        assertInvalid(new GoogleTokenVerifier(CLIENT_ID, decoder));
    }

    @Test
    void notConfiguredReturns503() {
        GoogleTokenVerifier v = new GoogleTokenVerifier("", mock(JwtDecoder.class));
        assertThatThrownBy(() -> v.verify("token"))
                .isInstanceOf(GoogleAuthException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void fallsBackWhenNamesMissing() {
        GoogleProfile p = verifierReturning(c -> { c.remove("given_name"); c.remove("family_name"); }).verify("token");
        assertThat(p.prenom()).isEqualTo("Awa.Diop");
        assertThat(p.nom()).isEqualTo("-");
    }

    private static void assertInvalid(GoogleTokenVerifier v) {
        assertThatThrownBy(() -> v.verify("token"))
                .isInstanceOf(GoogleAuthException.class)
                .extracting("status").isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
