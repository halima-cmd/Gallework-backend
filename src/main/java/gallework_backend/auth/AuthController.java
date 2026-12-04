package gallework_backend.auth;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.auth.dto.AuthResponse;
import gallework_backend.auth.dto.ChangePasswordRequest;
import gallework_backend.auth.dto.GoogleLoginRequest;
import gallework_backend.auth.dto.LoginRequest;
import gallework_backend.auth.dto.RegisterRequest;
import gallework_backend.auth.dto.RegisterResponse;
import gallework_backend.auth.dto.UserDto;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** Connexion / inscription avec Google : reçoit l'ID token, renvoie notre JWT. */
    @PostMapping("/google")
    public AuthResponse google(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.loginWithGoogle(request);
    }

    /** Nouveau mot de passe (nécessite un JWT valide). */
    @PostMapping("/password")
    public AuthResponse changePassword(@AuthenticationPrincipal User user, @Valid @RequestBody ChangePasswordRequest request) {
        return authService.changePassword(user, request);
    }

    /** Utilisateur courant (nécessite un JWT valide). */
    @GetMapping("/me")
    public UserDto me(@AuthenticationPrincipal User user) {
        return UserDto.from(user);
    }
}
