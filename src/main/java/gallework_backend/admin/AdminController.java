package gallework_backend.admin;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.admin.AdminDtos.AccessRequest;
import gallework_backend.admin.AdminDtos.AdminPaymentDto;
import gallework_backend.admin.AdminDtos.AdminStatsDto;
import gallework_backend.admin.AdminDtos.AdminUserDto;
import gallework_backend.admin.AdminDtos.CreateTeacherRequest;
import gallework_backend.admin.AdminDtos.CreateUserRequest;
import gallework_backend.admin.AdminDtos.RoleRequest;
import gallework_backend.admin.AdminDtos.TeacherAccountDto;
import gallework_backend.admin.AdminDtos.TeacherCredentialsDto;
import gallework_backend.admin.AdminDtos.TeacherFormationsRequest;
import gallework_backend.admin.AdminDtos.UserCredentialsDto;
import gallework_backend.payment.PaymentService;
import gallework_backend.payment.dto.PaymentDtos.RejectRequest;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Back-office. Toutes les routes /api/admin/** exigent ROLE_ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final PaymentService paymentService;

    @GetMapping("/stats")
    public AdminStatsDto stats() {
        return adminService.stats();
    }

    @GetMapping("/users")
    public List<AdminUserDto> users() {
        return adminService.users();
    }

    /** Crée un apprenant ou un professeur avec un mot de passe provisoire (envoyé par email, renvoyé une seule fois ici). */
    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserCredentialsDto createUser(@Valid @RequestBody CreateUserRequest request) {
        return adminService.createUser(request);
    }

    /** Révoque ou rétablit l'accès d'un compte (jamais un admin, jamais soi-même). */
    @PatchMapping("/users/{id}/access")
    public AdminUserDto setAccess(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                  @Valid @RequestBody AccessRequest request) {
        return adminService.setAccess(admin, id, request.revoked());
    }

    /** Passe un compte en Professeur ou le repasse en Apprenant (les comptes admin ne sont pas modifiables ici). */
    @PatchMapping("/users/{id}/role")
    public AdminUserDto changeRole(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                   @Valid @RequestBody RoleRequest request) {
        return adminService.changeRole(admin, id, request.role());
    }

    /** Professeurs et leurs formations (sert aussi à l'éditeur de formation : id, nomComplet, email). */
    @GetMapping("/teachers")
    public List<TeacherAccountDto> teachers() {
        return adminService.teachers();
    }

    /** Crée un professeur (mot de passe provisoire envoyé par email et renvoyé une seule fois ici). */
    @PostMapping("/teachers")
    @ResponseStatus(HttpStatus.CREATED)
    public TeacherCredentialsDto createTeacher(@Valid @RequestBody CreateTeacherRequest request) {
        return adminService.createTeacher(request);
    }

    @PutMapping("/teachers/{id}/formations")
    public TeacherAccountDto setTeacherFormations(@PathVariable Long id, @Valid @RequestBody TeacherFormationsRequest request) {
        return adminService.setTeacherFormations(id, request.formationIds());
    }

    @PostMapping("/teachers/{id}/reset-password")
    public TeacherCredentialsDto resetTeacherPassword(@PathVariable Long id) {
        return adminService.resetTeacherPassword(id);
    }

    @GetMapping("/payments")
    public List<AdminPaymentDto> payments(@RequestParam(defaultValue = "PENDING") String status) {
        return adminService.payments(status);
    }

    @PostMapping("/payments/{reference}/validate")
    public AdminPaymentDto validate(@AuthenticationPrincipal User admin, @PathVariable String reference) {
        paymentService.validate(admin, reference);
        return adminService.payment(reference);
    }

    @PostMapping("/payments/{reference}/reject")
    public AdminPaymentDto reject(@AuthenticationPrincipal User admin, @PathVariable String reference,
                                  @Valid @RequestBody(required = false) RejectRequest request) {
        paymentService.reject(admin, reference, request == null ? null : request.note());
        return adminService.payment(reference);
    }
}
