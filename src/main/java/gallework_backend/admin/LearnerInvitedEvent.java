package gallework_backend.admin;

/**
 * Compte apprenant créé par un admin : l'email d'accès part après le commit.
 * Le mot de passe provisoire n'est jamais enregistré en clair : il ne vit que dans cet événement.
 */
public record LearnerInvitedEvent(String email, String prenom, String temporaryPassword) {
}
