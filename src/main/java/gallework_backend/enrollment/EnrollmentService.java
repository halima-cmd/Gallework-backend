package gallework_backend.enrollment;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.catalog.FormationCatalog;
import gallework_backend.enrollment.dto.EnrollRequest;
import gallework_backend.enrollment.dto.EnrollmentDto;
import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationRepository;
import gallework_backend.payment.PaymentService;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EnrollmentService {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sans 0/O/1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final FormationCatalog catalog;
    private final FormationRepository formationRepository;
    private final PaymentService paymentService;
    private final PlatformTransactionManager transactionManager;

    @Transactional(readOnly = true)
    public List<EnrollmentDto> myEnrollments(User user) {
        List<Enrollment> list = enrollmentRepository.findByUserIdOrderByLastActivityAtDesc(user.getId());
        Map<Long, Formation> formations = formationRepository
                .findAllById(list.stream().map(Enrollment::getFormationId).distinct().toList())
                .stream().collect(Collectors.toMap(Formation::getId, Function.identity()));
        return list.stream()
                .filter(e -> formations.containsKey(e.getFormationId()))
                .map(e -> EnrollmentDto.from(e, formations.get(e.getFormationId())))
                .toList();
    }

    private EnrollmentDto toDto(Enrollment e) {
        Formation f = formationRepository.findById(e.getFormationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Formation introuvable."));
        return EnrollmentDto.from(e, f);
    }

    /**
     * Commence une formation. Idempotent : renvoie le suivi existant si déjà commencée.
     * Formation payante : uniquement après paiement confirmé (sinon 402).
     * Formation dépubliée : seuls ceux qui l'avaient déjà commencée peuvent la reprendre (sinon 404).
     * Sûr en cas d'appels simultanés (double clic, deux onglets, double effet React en dev) :
     * si deux requêtes créent le suivi en même temps, la contrainte d'unicité (user, formation)
     * rejette la seconde, qui relit alors le suivi créé par la première.
     */
    public EnrollmentDto enroll(User user, EnrollRequest req) {
        CatalogFormation f = catalog.get(req.formationId());
        paymentService.requireAccess(user.getId(), f);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> toDto(enrollmentRepository
                    .findByUserIdAndFormationId(user.getId(), f.id())
                    .orElseGet(() -> {
                        if (!f.published()) {
                            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Formation introuvable.");
                        }
                        Enrollment e = new Enrollment();
                        e.setUser(userRepository.getReferenceById(user.getId()));
                        e.setFormationId(f.id());
                        e.setTotalLessons(f.totalLessons());
                        return enrollmentRepository.saveAndFlush(e);
                    })));
        } catch (DataIntegrityViolationException alreadyCreated) {
            return tx.execute(status -> toDto(enrollmentRepository
                    .findByUserIdAndFormationId(user.getId(), f.id())
                    .orElseThrow(() -> alreadyCreated)));
        }
    }

    /** Marque une leçon comme terminée ; délivre le certificat à la dernière leçon. */
    @Transactional
    public EnrollmentDto completeLesson(User user, Long formationId, String lessonId) {
        CatalogFormation f = catalog.get(formationId);
        if (!f.lessonIds().contains(lessonId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Leçon invalide.");
        }
        Enrollment e = enrollmentRepository.findByUserIdAndFormationId(user.getId(), formationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Vous n'avez pas commencé cette formation."));
        paymentService.requireAccess(user.getId(), f);
        e.setTotalLessons(f.totalLessons()); // la formation fait foi

        if (!e.isCompleted()) {
            e.getCompletedLessons().add(lessonId);
            e.setLastActivityAt(Instant.now());
            // Terminée quand toutes les leçons actuelles le sont (les leçons supprimées depuis ne comptent plus).
            if (e.getCompletedLessons().containsAll(f.lessonIds())) {
                e.setCompletedAt(Instant.now());
                e.setCertificateCode(newCertificateCode());
            }
        }
        return toDto(e);
    }

    private String newCertificateCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder("GW-").append(Year.now().getValue()).append('-');
            for (int i = 0; i < 8; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            code = sb.toString();
        } while (enrollmentRepository.existsByCertificateCode(code));
        return code;
    }
}
