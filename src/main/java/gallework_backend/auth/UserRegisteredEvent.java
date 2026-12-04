package gallework_backend.auth;

/** Publié quand un compte est créé (formulaire ou Google). */
public record UserRegisteredEvent(String email, String prenom, boolean viaGoogle) {
}
