package gallework_backend.auth.dto;

import gallework_backend.user.User;

/** Vue publique d'un utilisateur (jamais le mot de passe). */
public record UserDto(Long id, String prenom, String nom, String nomComplet,
                      String email, String telephone, String role,
                      boolean mustChangePassword) {

    public static UserDto from(User u) {
        return new UserDto(u.getId(), u.getPrenom(), u.getNom(),
                u.getPrenom() + " " + u.getNom(),
                u.getEmail(), u.getTelephone(), u.getRole().name(), u.isMustChangePassword());
    }
}
