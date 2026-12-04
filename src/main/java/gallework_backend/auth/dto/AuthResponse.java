package gallework_backend.auth.dto;

public record AuthResponse(String token, String role, long expiresInMs, UserDto user) {
}
