package gallework_backend.admin;

import java.util.List;

/**
 * Compte professeur créé par un admin (ou mot de passe provisoire régénéré) : l'email part après le commit.
 * Le mot de passe provisoire n'est jamais enregistré en clair : il ne vit que dans cet événement.
 */
public record TeacherInvitedEvent(String email, String prenom, String temporaryPassword, List<String> formationTitles,
                                  boolean reset) {
}
