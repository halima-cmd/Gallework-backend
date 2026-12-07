package gallework_backend.admin;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** DTO du back-office. */
public final class AdminDtos {

    private AdminDtos() {
    }

    /** Demande / paiement vu par l'admin, avec l'apprenant concerné. */
    public record AdminPaymentDto(String reference, Long formationId, String formationTitle, long amount,
                                  String currency, String status, String provider, String method,
                                  String externalReference, String adminNote, Instant createdAt, Instant paidAt,
                                  String reviewedBy, Instant reviewedAt,
                                  Long userId, String userNomComplet, String userEmail, String userTelephone) {
    }

    public record AdminUserDto(Long id, String prenom, String nom, String nomComplet, String email,
                               String telephone, String role, Instant createdAt, boolean google,
                               long formationsSuivies, long paiementsValides,
                               boolean mustChangePassword, Instant revokedAt) {
    }

    /** Compte créé par l'admin depuis « Utilisateurs » : apprenant (par défaut) ou professeur. */
    public record CreateUserRequest(
            @NotBlank(message = "Prénom requis") @Size(max = 100) String prenom,
            @NotBlank(message = "Nom requis") @Size(max = 100) String nom,
            @NotBlank(message = "Email requis") @Email(message = "Email invalide") String email,
            @Size(max = 30) String telephone,
            String role) {
    }

    /** Réponse de création : le mot de passe provisoire n'est montré qu'une fois. */
    public record UserCredentialsDto(AdminUserDto user, String temporaryPassword) {
    }

    /** revoked = true : révoque l'accès ; false : le rétablit. */
    public record AccessRequest(@NotNull(message = "Indiquez si l'accès est révoqué") Boolean revoked) {
    }

    public record RoleRequest(@jakarta.validation.constraints.NotBlank(message = "Rôle requis") String role) {
    }

    public record AdminStatsDto(long utilisateurs, long demandesEnAttente, long paiementsValides,
                                long chiffreAffaires, String devise, long formationsSuivies, long certificats) {
    }

    /** Nouveau professeur : le mot de passe provisoire est généré par le serveur. */
    public record CreateTeacherRequest(
            @NotBlank(message = "Prénom requis") @Size(max = 100) String prenom,
            @NotBlank(message = "Nom requis") @Size(max = 100) String nom,
            @NotBlank(message = "Email requis") @Email(message = "Email invalide") String email,
            @Size(max = 30) String telephone,
            List<Long> formationIds) {
    }

    public record TeacherFormationsRequest(@NotNull(message = "Liste des formations requise") List<Long> formationIds) {
    }

    public record FormationRefDto(Long id, String title, boolean published) {
    }

    /** Professeur vu par l'admin. {@code nomComplet} et {@code email} servent aussi à l'éditeur de formation. */
    public record TeacherAccountDto(Long id, String prenom, String nom, String nomComplet, String email, String telephone,
                                    Instant createdAt, boolean mustChangePassword, List<FormationRefDto> formations) {
    }

    /** Réponse de création / réinitialisation : le mot de passe provisoire n'est montré qu'une fois. */
    public record TeacherCredentialsDto(TeacherAccountDto teacher, String temporaryPassword) {
    }
}
