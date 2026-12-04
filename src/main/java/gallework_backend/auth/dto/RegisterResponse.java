package gallework_backend.auth.dto;

/** Réponse à l'inscription : pas de token, l'utilisateur doit se connecter ensuite. */
public record RegisterResponse(String message, String email) {
}
