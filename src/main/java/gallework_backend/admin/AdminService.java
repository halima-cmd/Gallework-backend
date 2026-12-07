package gallework_backend.admin;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.admin.AdminDtos.AdminPaymentDto;
import gallework_backend.admin.AdminDtos.AdminStatsDto;
import gallework_backend.admin.AdminDtos.AdminUserDto;
import gallework_backend.admin.AdminDtos.CreateTeacherRequest;
import gallework_backend.admin.AdminDtos.CreateUserRequest;
import gallework_backend.admin.AdminDtos.FormationRefDto;
import gallework_backend.admin.AdminDtos.TeacherAccountDto;
import gallework_backend.admin.AdminDtos.TeacherCredentialsDto;
import gallework_backend.admin.AdminDtos.UserCredentialsDto;
import gallework_backend.catalog.FormationCatalog;
import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationRepository;
import gallework_backend.user.Role;
import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.payment.Payment;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.payment.PaymentStatus;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final FormationCatalog catalog;
    private final FormationRepository formationRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    private static final String PASSWORD_CHARS = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Demandes par statut : en attente (plus anciennes d'abord), sinon plus récemment traitées d'abord. */
    @Transactional(readOnly = true)
    public List<AdminPaymentDto> payments(String status) {
        PaymentStatus s;
        try {
            s = PaymentStatus.valueOf(status);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut inconnu.");
        }
        List<Payment> list = s == PaymentStatus.PENDING
                ? paymentRepository.findByStatusOrderByCreatedAtAsc(s)
                : paymentRepository.findByStatusOrderByReviewedAtDesc(s);
        return list.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public AdminPaymentDto payment(String reference) {
        return paymentRepository.findByReference(reference).map(this::toDto)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable."));
    }

    @Transactional(readOnly = true)
    public List<AdminUserDto> users() {
        return userRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream().map(this::toUserDto).toList();
    }

    private AdminUserDto toUserDto(User u) {
        return new AdminUserDto(u.getId(), u.getPrenom(), u.getNom(), u.getPrenom() + " " + u.getNom(),
                u.getEmail(), u.getTelephone(), u.getRole().name(), u.getCreatedAt(), u.getGoogleId() != null,
                enrollmentRepository.countByUserId(u.getId()),
                paymentRepository.countByUserIdAndStatus(u.getId(), PaymentStatus.PAID),
                u.isMustChangePassword(), u.getRevokedAt());
    }

    /**
     * Compte créé depuis « Utilisateurs » : apprenant par défaut, ou professeur (sans formation, à affecter
     * ensuite dans « Professeurs »). Mot de passe provisoire à changer à la première connexion, envoyé par email.
     */
    @Transactional
    public UserCredentialsDto createUser(CreateUserRequest req) {
        Role role;
        try {
            role = req.role() == null || req.role().isBlank() ? Role.ROLE_USER : Role.valueOf(req.role());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle inconnu.");
        }
        if (role == Role.ROLE_ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le rôle administrateur ne se donne pas depuis le back-office.");
        }
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un compte existe déjà avec cet email.");
        }
        String temporary = temporaryPassword();
        User u = new User();
        u.setPrenom(req.prenom().trim());
        u.setNom(req.nom().trim());
        u.setEmail(email);
        u.setTelephone(req.telephone() == null || req.telephone().isBlank() ? null : req.telephone().trim());
        u.setPassword(passwordEncoder.encode(temporary));
        u.setRole(role);
        u.setMustChangePassword(true);
        userRepository.save(u);
        if (role == Role.ROLE_PROFESSEUR) {
            events.publishEvent(new TeacherInvitedEvent(u.getEmail(), u.getPrenom(), temporary, List.of(), false));
        } else {
            events.publishEvent(new LearnerInvitedEvent(u.getEmail(), u.getPrenom(), temporary));
        }
        return new UserCredentialsDto(toUserDto(u), temporary);
    }

    /** Révoque (revoked = true) ou rétablit l'accès. Inscriptions et paiements restent intacts. */
    @Transactional
    public AdminUserDto setAccess(User admin, Long userId, boolean revoked) {
        User u = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilisateur introuvable."));
        if (u.getId().equals(admin.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vous ne pouvez pas révoquer votre propre accès.");
        }
        if (u.getRole() == Role.ROLE_ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "L'accès d'un administrateur ne se révoque pas ici.");
        }
        if (revoked && u.getRevokedAt() == null) {
            u.setRevokedAt(Instant.now());
        } else if (!revoked) {
            u.setRevokedAt(null);
        }
        return toUserDto(u);
    }

    /** ROLE_USER <-> ROLE_PROFESSEUR. Un professeur repassé apprenant est retiré de ses formations. */
    @Transactional
    public AdminUserDto changeRole(User admin, Long userId, String role) {
        Role target;
        try {
            target = Role.valueOf(role);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rôle inconnu.");
        }
        if (target == Role.ROLE_ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le rôle administrateur ne se donne pas depuis le back-office.");
        }
        User u = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilisateur introuvable."));
        if (u.getRole() == Role.ROLE_ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le rôle d'un administrateur ne peut pas être modifié ici.");
        }
        if (u.getRole() == Role.ROLE_PROFESSEUR && target != Role.ROLE_PROFESSEUR) {
            for (Formation f : formationRepository.findByTeachersIdOrderByIdAsc(u.getId())) {
                f.getTeachers().removeIf(t -> t.getId().equals(u.getId()));
            }
        }
        u.setRole(target);
        return toUserDto(u);
    }

    @Transactional(readOnly = true)
    public List<TeacherAccountDto> teachers() {
        return userRepository.findByRoleOrderByPrenomAscNomAsc(Role.ROLE_PROFESSEUR).stream().map(this::toTeacherDto).toList();
    }

    /**
     * Crée un compte professeur avec un mot de passe provisoire (à changer à la première connexion),
     * l'affecte aux formations choisies et lui envoie ses identifiants par email.
     */
    @Transactional
    public TeacherCredentialsDto createTeacher(CreateTeacherRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Un compte existe déjà avec cet email. Pour en faire un professeur, changez son rôle dans « Utilisateurs ».");
        }
        List<Formation> formations = formationsById(req.formationIds());
        String temporary = temporaryPassword();
        User u = new User();
        u.setPrenom(req.prenom().trim());
        u.setNom(req.nom().trim());
        u.setEmail(email);
        u.setTelephone(req.telephone() == null || req.telephone().isBlank() ? null : req.telephone().trim());
        u.setPassword(passwordEncoder.encode(temporary));
        u.setRole(Role.ROLE_PROFESSEUR);
        u.setMustChangePassword(true);
        userRepository.save(u);
        formations.forEach(f -> f.getTeachers().add(u));
        events.publishEvent(new TeacherInvitedEvent(u.getEmail(), u.getPrenom(), temporary,
                formations.stream().map(Formation::getTitle).toList(), false));
        return new TeacherCredentialsDto(toTeacherDto(u, formations), temporary);
    }

    /** Remplace les formations d'un professeur par celles de la liste. */
    @Transactional
    public TeacherAccountDto setTeacherFormations(Long teacherId, List<Long> formationIds) {
        User u = requireTeacherAccount(teacherId);
        List<Formation> wanted = formationsById(formationIds);
        Set<Long> wantedIds = wanted.stream().map(Formation::getId).collect(Collectors.toSet());
        for (Formation f : formationRepository.findByTeachersIdOrderByIdAsc(u.getId())) {
            if (!wantedIds.contains(f.getId())) {
                f.getTeachers().removeIf(t -> t.getId().equals(u.getId()));
            }
        }
        wanted.forEach(f -> {
            if (f.getTeachers().stream().noneMatch(t -> t.getId().equals(u.getId()))) {
                f.getTeachers().add(u);
            }
        });
        return toTeacherDto(u, wanted);
    }

    /** Nouveau mot de passe provisoire (professeur qui a perdu le sien), renvoyé par email. */
    @Transactional
    public TeacherCredentialsDto resetTeacherPassword(Long teacherId) {
        User u = requireTeacherAccount(teacherId);
        String temporary = temporaryPassword();
        u.setPassword(passwordEncoder.encode(temporary));
        u.setMustChangePassword(true);
        List<Formation> formations = formationRepository.findByTeachersIdOrderByIdAsc(u.getId());
        events.publishEvent(new TeacherInvitedEvent(u.getEmail(), u.getPrenom(), temporary,
                formations.stream().map(Formation::getTitle).toList(), true));
        return new TeacherCredentialsDto(toTeacherDto(u, formations), temporary);
    }

    private User requireTeacherAccount(Long id) {
        User u = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Professeur introuvable."));
        if (u.getRole() != Role.ROLE_PROFESSEUR) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ce compte n'est pas un professeur.");
        }
        return u;
    }

    private List<Formation> formationsById(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Set<Long> unique = new LinkedHashSet<>(ids);
        List<Formation> found = formationRepository.findAllById(unique);
        if (found.size() != unique.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formation introuvable.");
        }
        return found.stream().sorted(Comparator.comparing(Formation::getId)).toList();
    }

    private TeacherAccountDto toTeacherDto(User u) {
        return toTeacherDto(u, formationRepository.findByTeachersIdOrderByIdAsc(u.getId()));
    }

    private static TeacherAccountDto toTeacherDto(User u, List<Formation> formations) {
        return new TeacherAccountDto(u.getId(), u.getPrenom(), u.getNom(), u.getPrenom() + " " + u.getNom(), u.getEmail(),
                u.getTelephone(), u.getCreatedAt(), u.isMustChangePassword(),
                formations.stream().map(f -> new FormationRefDto(f.getId(), f.getTitle(), f.isPublished())).toList());
    }

    /** 12 caractères sans ambiguïté de lecture (pas de 0/O, 1/l/I), à recopier facilement. */
    private static String temporaryPassword() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            sb.append(PASSWORD_CHARS.charAt(RANDOM.nextInt(PASSWORD_CHARS.length())));
        }
        return sb.toString();
    }

    @Transactional(readOnly = true)
    public AdminStatsDto stats() {
        return new AdminStatsDto(userRepository.count(),
                paymentRepository.countByStatus(PaymentStatus.PENDING),
                paymentRepository.countByStatus(PaymentStatus.PAID),
                paymentRepository.sumPaidAmount(), "XOF",
                enrollmentRepository.count(),
                enrollmentRepository.countByCompletedAtIsNotNull());
    }

    private AdminPaymentDto toDto(Payment p) {
        User u = p.getUser();
        String title = catalog.title(p.getFormationId());
        return new AdminPaymentDto(p.getReference(), p.getFormationId(), title, p.getAmount(), p.getCurrency(),
                p.getStatus().name(), p.getProvider(), p.getMethod(), p.getExternalReference(), p.getAdminNote(),
                p.getCreatedAt(), p.getPaidAt(), p.getReviewedBy(), p.getReviewedAt(),
                u.getId(), u.getPrenom() + " " + u.getNom(), u.getEmail(), u.getTelephone());
    }
}
