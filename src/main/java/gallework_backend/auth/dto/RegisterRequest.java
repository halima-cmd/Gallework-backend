package gallework_backend.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Prénom requis") @Size(max = 100) String prenom,
        @NotBlank(message = "Nom requis") @Size(max = 100) String nom,
        @NotBlank(message = "Email requis") @Email(message = "Email invalide") String email,
        @NotBlank(message = "Téléphone requis") @Size(max = 30) String telephone,
        @NotBlank @Size(min = 6, max = 100, message = "Minimum 6 caractères") String password
) {
}
