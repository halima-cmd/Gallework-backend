package gallework_backend.auth;

import java.util.Locale;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.auth.dto.AuthResponse;
import gallework_backend.auth.dto.ChangePasswordRequest;
import gallework_backend.auth.dto.GoogleLoginRequest;
import gallework_backend.auth.google.GoogleProfile;
import gallework_backend.auth.google.GoogleTokenVerifier;
import gallework_backend.auth.dto.LoginRequest;
import gallework_backend.auth.dto.RegisterRequest;
import gallework_backend.auth.dto.RegisterResponse;
import gallework_backend.auth.dto.UserDto;
import gallework_backend.common.EmailAlreadyUsedException;
import gallework_backend.security.JwtService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AuthService {

    static final String REVOKED_MESSAGE =
            "L'accès à ce compte a été suspendu. Contactez l'équipe GalleWork Sports pour le rétablir.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GoogleTokenVerifier googleTokenVerifier;
    private final ApplicationEventPublisher events;

    /**
     * Crée le compte SANS connecter l'utilisateur (pas de token) : il devra saisir
     * ses identifiants sur l'écran de connexion. Un email de confirmation est envoyé
     * après validation de la transaction.
     */
    @Transactional
    public RegisterResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyUsedException();
        }

        User user = new User();
        user.setPrenom(req.prenom().trim());
        user.setNom(req.nom().trim());
        user.setEmail(email);
        user.setTelephone(req.telephone().trim());
        user.setPassword(passwordEncoder.encode(req.password()));
        user.setRole(Role.ROLE_USER); // l'inscription publique ne crée jamais d'admin
        userRepository.save(user);

        events.publishEvent(new UserRegisteredEvent(user.getEmail(), user.getPrenom(), false));
        return new RegisterResponse(
                "Votre compte a été créé avec succès. Un email de confirmation vous a été envoyé.",
                user.getEmail());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        User user = userRepository.findByEmail(normalize(req.email()))
                .filter(u -> u.getPassword() != null) // compte Google sans mot de passe
                .filter(u -> passwordEncoder.matches(req.password(), u.getPassword()))
                .orElseThrow(() -> new BadCredentialsException("Email ou mot de passe incorrect."));
        requireNotRevoked(user);
        return toResponse(user);
    }

    /** Vérifié après le mot de passe : on ne révèle pas à un inconnu qu'un compte existe et qu'il est révoqué. */
    private static void requireNotRevoked(User user) {
        if (user.isRevoked()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, REVOKED_MESSAGE);
        }
    }

    /**
     * Connexion ou inscription avec Google :
     * 1. compte déjà lié à ce Google ID -> connexion ;
     * 2. compte existant avec le même email (vérifié par Google) -> on le lie, puis connexion ;
     * 3. sinon -> création d'un compte apprenant sans mot de passe.
     */
    @Transactional
    public AuthResponse loginWithGoogle(GoogleLoginRequest req) {
        GoogleProfile profile = googleTokenVerifier.verify(req.credential());

        User user = userRepository.findByGoogleId(profile.googleId())
                .or(() -> userRepository.findByEmail(profile.email()).map(existing -> {
                    existing.setGoogleId(profile.googleId());
                    return existing;
                }))
                .orElseGet(() -> {
                    User created = new User();
                    created.setPrenom(profile.prenom());
                    created.setNom(profile.nom());
                    created.setEmail(profile.email());
                    created.setGoogleId(profile.googleId());
                    created.setRole(Role.ROLE_USER);
                    User saved = userRepository.save(created);
                    events.publishEvent(new UserRegisteredEvent(saved.getEmail(), saved.getPrenom(), true));
                    return saved;
                });

        requireNotRevoked(user);
        return toResponse(user);
    }

    /**
     * Changement de mot de passe par l'utilisateur connecté (obligatoire après un mot de passe provisoire).
     * Renvoie une réponse de connexion à jour (mustChangePassword = false).
     */
    @Transactional
    public AuthResponse changePassword(User principal, ChangePasswordRequest req) {
        User user = userRepository.findById(principal.getId())
                .orElseThrow(() -> new BadCredentialsException("Session expirée, reconnectez-vous."));
        if (user.getPassword() == null || !passwordEncoder.matches(req.currentPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mot de passe actuel incorrect.");
        }
        if (passwordEncoder.matches(req.newPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choisissez un mot de passe différent du mot de passe actuel.");
        }
        user.setPassword(passwordEncoder.encode(req.newPassword()));
        user.setMustChangePassword(false);
        return toResponse(user);
    }

    private AuthResponse toResponse(User user) {
        return new AuthResponse(jwtService.generateToken(user), user.getRole().name(),
                jwtService.getExpirationMs(), UserDto.from(user));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
