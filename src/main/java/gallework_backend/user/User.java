package gallework_backend.user;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "users") // "user" est un mot réservé en PostgreSQL
@Getter
@Setter
@NoArgsConstructor
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String prenom;

    @Column(nullable = false, length = 100)
    private String nom;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(length = 30)
    private String telephone;

    /** Hash BCrypt, jamais le mot de passe en clair. Null pour un compte créé via Google. */
    @Column
    private String password;

    /** Identifiant Google ("sub" de l'ID token) si le compte est lié à Google. */
    @Column(unique = true)
    private String googleId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.ROLE_USER;

    /** Mot de passe provisoire (compte créé par un admin) : à changer à la première connexion. */
    @Column(nullable = false, columnDefinition = "boolean default false not null")
    private boolean mustChangePassword;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Accès révoqué par un admin (null = compte actif) : connexion refusée et jetons déjà émis rejetés.
     * Les inscriptions et paiements sont conservés : rétablir l'accès rend tout à l'identique.
     */
    @Column
    private Instant revokedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** Lu par le filtre JWT : un compte révoqué n'est plus authentifié, même avec un jeton encore valide. */
    @Override
    public boolean isEnabled() {
        return revokedAt == null;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.name()));
    }

    @Override
    public String getUsername() {
        return email;
    }
}
