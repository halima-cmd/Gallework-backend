package gallework_backend.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** "credential" = ID token renvoyé par le bouton Google Identity Services. */
public record GoogleLoginRequest(@NotBlank(message = "Jeton Google manquant") String credential) {
}
