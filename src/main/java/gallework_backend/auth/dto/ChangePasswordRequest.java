package gallework_backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank(message = "Mot de passe actuel requis") String currentPassword,
        @NotBlank(message = "Nouveau mot de passe requis")
        @Size(min = 8, max = 100, message = "Minimum 8 caractères") String newPassword
) {
}
