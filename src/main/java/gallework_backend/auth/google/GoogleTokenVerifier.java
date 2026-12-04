package gallework_backend.auth.google;

import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Vérifie un ID token émis par Google Identity Services ("credential" côté front) :
 * signature (clés publiques de Google), expiration, émetteur, audience (notre client ID)
 * et email vérifié.
 */
@Component
public class GoogleTokenVerifier {

    static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> GOOGLE_ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final String clientId;
    private final JwtDecoder decoder;

    @Autowired
    public GoogleTokenVerifier(@Value("${app.google.client-id:}") String clientId) {
        this(clientId, NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWKS_URI).build());
    }

    GoogleTokenVerifier(String clientId, JwtDecoder decoder) {
        this.clientId = clientId == null ? "" : clientId.trim();
        this.decoder = decoder;
    }

    public boolean isConfigured() {
        return StringUtils.hasText(clientId);
    }

    public GoogleProfile verify(String credential) {
        if (!isConfigured()) {
            throw GoogleAuthException.notConfigured();
        }

        Jwt jwt;
        try {
            jwt = decoder.decode(credential); // signature + exp/nbf
        } catch (JwtException e) {
            throw GoogleAuthException.invalid();
        }

        String issuer = jwt.getClaimAsString("iss");
        boolean emailVerified = Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"));
        String email = jwt.getClaimAsString("email");

        if (!GOOGLE_ISSUERS.contains(issuer)
                || jwt.getAudience() == null || !jwt.getAudience().contains(clientId)
                || !StringUtils.hasText(jwt.getSubject())
                || !StringUtils.hasText(email) || !emailVerified) {
            throw GoogleAuthException.invalid();
        }

        String prenom = jwt.getClaimAsString("given_name");
        String nom = jwt.getClaimAsString("family_name");
        if (!StringUtils.hasText(prenom)) {
            prenom = StringUtils.hasText(jwt.getClaimAsString("name"))
                    ? jwt.getClaimAsString("name") : email.substring(0, email.indexOf('@'));
        }
        if (!StringUtils.hasText(nom)) {
            nom = "-";
        }

        return new GoogleProfile(jwt.getSubject(), email.trim().toLowerCase(Locale.ROOT), prenom, nom);
    }
}
