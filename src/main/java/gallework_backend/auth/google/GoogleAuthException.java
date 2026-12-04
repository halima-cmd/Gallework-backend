package gallework_backend.auth.google;

import org.springframework.http.HttpStatus;

import lombok.Getter;

@Getter
public class GoogleAuthException extends RuntimeException {

    private final HttpStatus status;

    public GoogleAuthException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public static GoogleAuthException invalid() {
        return new GoogleAuthException(HttpStatus.UNAUTHORIZED, "Connexion Google invalide ou expirée. Réessayez.");
    }

    public static GoogleAuthException notConfigured() {
        return new GoogleAuthException(HttpStatus.SERVICE_UNAVAILABLE, "La connexion Google n'est pas configurée sur le serveur.");
    }
}
