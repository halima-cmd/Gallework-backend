package gallework_backend.auth.google;

/** Informations extraites d'un ID token Google vérifié. */
public record GoogleProfile(String googleId, String email, String prenom, String nom) {
}
