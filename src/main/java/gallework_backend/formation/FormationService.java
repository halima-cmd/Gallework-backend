package gallework_backend.formation;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.classroom.ClassroomService;
import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.formation.FormationDtos.AdminFormationDto;
import gallework_backend.formation.FormationDtos.AdminFormationListItem;
import gallework_backend.formation.FormationDtos.FormationContentDto;
import gallework_backend.formation.FormationDtos.FormationDetailDto;
import gallework_backend.formation.FormationDtos.FormationRequest;
import gallework_backend.formation.FormationDtos.FormationSummaryDto;
import gallework_backend.formation.FormationDtos.LessonRequest;
import gallework_backend.formation.FormationDtos.ModuleRequest;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.payment.PaymentService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class FormationService {

    /** Liens acceptés (image, photo, vidéo) : http(s), sans espace ni caractère pouvant sortir d'un attribut / d'un url(). */
    private static final Pattern SAFE_URL = Pattern.compile("^https?://[^\\s'\"()<>\\\\]+$");
    private static final Pattern LESSON_CODE = Pattern.compile("^[A-Za-z0-9-]{1,50}$");
    private static final String CODE_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FormationRepository formationRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final UserRepository userRepository;
    private final ClassroomService classroomService;

    // ───────────── Public ─────────────

    @Transactional(readOnly = true)
    public List<FormationSummaryDto> publishedFormations() {
        return formationRepository.findByPublishedTrueOrderByIdAsc().stream().map(FormationSummaryDto::from).toList();
    }

    @Transactional(readOnly = true)
    public FormationDetailDto publishedFormation(Long id) {
        Formation f = formationRepository.findById(id).filter(Formation::isPublished).orElseThrow(FormationService::notFound);
        return FormationDetailDto.from(f, classroomService.sessionsByModule(id));
    }

    /**
     * Contenu complet des leçons : formation gratuite ou payée (402 sinon).
     * Une formation dépubliée reste accessible aux apprenants qui l'avaient déjà commencée.
     */
    @Transactional(readOnly = true)
    public FormationContentDto content(User user, Long id) {
        Formation f = formationRepository.findById(id).orElseThrow(FormationService::notFound);
        if (!f.isPublished() && enrollmentRepository.findByUserIdAndFormationId(user.getId(), id).isEmpty()) {
            throw notFound();
        }
        if (!ClassroomService.isTeacherOf(user, f)) {
            paymentService.requireAccess(user.getId(), CatalogFormation.of(f));
        }
        return FormationContentDto.from(f, classroomService.modulesLive(f));
    }

    // ───────────── Back-office ─────────────

    @Transactional(readOnly = true)
    public List<AdminFormationListItem> adminList() {
        Map<Long, Long> enrollments = enrollmentCounts();
        return formationRepository.findAllByOrderByIdAsc().stream()
                .map(f -> new AdminFormationListItem(f.getId(), f.getType(), f.getTitle(), f.getCategory(), f.getPrice(),
                        f.getCurrency(), f.isPublished(), f.getModules().size(), f.allLessons().size(),
                        enrollments.getOrDefault(f.getId(), 0L),
                        f.getTeachers().stream().map(t -> t.getPrenom() + " " + t.getNom()).toList(), f.getUpdatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminFormationDto adminGet(Long id) {
        Formation f = formationRepository.findById(id).orElseThrow(FormationService::notFound);
        return AdminFormationDto.from(f, enrollmentRepository.countByFormationId(id));
    }

    @Transactional
    public AdminFormationDto create(FormationRequest req) {
        Formation f = new Formation();
        f.setId(formationRepository.maxId() + 1);
        apply(f, req, Set.of());
        formationRepository.saveAndFlush(f);
        return AdminFormationDto.from(f, 0);
    }

    /** Import initial : identifiants de formation et codes de leçon imposés. */
    @Transactional
    public void createWithId(Long id, FormationRequest req) {
        Formation f = new Formation();
        f.setId(id);
        apply(f, req, null);
        formationRepository.save(f);
    }

    /**
     * Remplace tout le contenu de la formation. Les leçons envoyées avec un code existant gardent ce code,
     * ce qui préserve la progression des apprenants qui les ont déjà terminées.
     */
    @Transactional
    public AdminFormationDto update(Long id, FormationRequest req) {
        Formation f = formationRepository.findById(id).orElseThrow(FormationService::notFound);
        Set<String> existingCodes = f.allLessons().stream().map(Lesson::getCode).collect(Collectors.toSet());
        existingCodes.addAll(f.getModules().stream().map(FormationModule::getCode).filter(c -> c != null).toList());
        apply(f, req, existingCodes);
        formationRepository.saveAndFlush(f);
        return AdminFormationDto.from(f, enrollmentRepository.countByFormationId(id));
    }

    @Transactional
    public AdminFormationDto setPublished(Long id, boolean published) {
        Formation f = formationRepository.findById(id).orElseThrow(FormationService::notFound);
        if (published) {
            requirePublishable(f.allLessons().size());
        }
        f.setPublished(published);
        formationRepository.saveAndFlush(f);
        return AdminFormationDto.from(f, enrollmentRepository.countByFormationId(id));
    }

    /** Suppression définitive, refusée dès qu'un apprenant a commencé ou demandé l'accès (dépublier à la place). */
    @Transactional
    public void delete(Long id) {
        Formation f = formationRepository.findById(id).orElseThrow(FormationService::notFound);
        if (enrollmentRepository.existsByFormationId(id) || paymentRepository.existsByFormationId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Des apprenants ont déjà commencé ou payé cette formation : dépubliez-la plutôt que de la supprimer.");
        }
        classroomService.deleteAllFor(id);
        formationRepository.delete(f);
    }

    // ───────────── Interne ─────────────

    /**
     * @param allowedCodes codes de leçon réutilisables (ceux de la formation) ; null = import, tout code valide est accepté.
     */
    private void apply(Formation f, FormationRequest r, Set<String> allowedCodes) {
        f.setType(r.type());
        f.setTitle(r.title().trim());
        f.setCategory(clean(r.category()));
        f.setLevel(clean(r.level()));
        f.setPrice(r.price());
        f.setCurrency("XOF");
        f.setDuration(clean(r.duration()));
        f.setImageUrl(url(r.imageUrl(), "Lien de l'image"));
        f.setDescription(clean(r.description()));
        f.getObjectives().clear();
        if (r.objectives() != null) {
            r.objectives().stream().map(String::trim).forEach(f.getObjectives()::add);
        }
        f.setTrainerName(clean(r.trainerName()));
        f.setTrainerRole(clean(r.trainerRole()));
        f.setTrainerBio(clean(r.trainerBio()));
        f.setTrainerAvatarUrl(url(r.trainerAvatarUrl(), "Lien de la photo du formateur"));
        f.getTestimonials().clear();
        if (r.testimonials() != null) {
            r.testimonials().forEach(t -> f.getTestimonials().add(new Testimonial(t.name().trim(), t.stars(), t.text().trim())));
        }

        // Codes déjà utilisés dans la requête (une leçon dupliquée côté front reçoit un nouveau code).
        Set<String> used = new HashSet<>();
        List<ModuleRequest> modules = r.modules() == null ? List.of() : r.modules();
        f.getModules().clear();
        int lessonCount = 0;
        for (ModuleRequest mr : modules) {
            FormationModule m = new FormationModule();
            String code = mr.code() == null ? null : mr.code().trim();
            boolean reusable = code != null && LESSON_CODE.matcher(code).matches()
                    && (allowedCodes == null || allowedCodes.contains(code)) && !used.contains(code);
            m.setCode(reusable ? code : newCode("m-", used));
            used.add(m.getCode());
            m.setTitle(mr.title().trim());
            m.setDuration(clean(mr.duration()));
            for (LessonRequest lr : mr.lessons()) {
                m.getLessons().add(toLesson(lr, allowedCodes, used));
                lessonCount++;
            }
            f.getModules().add(m);
        }
        if (r.published()) {
            requirePublishable(lessonCount);
        }
        f.setPublished(r.published());
        applyTeachers(f, r.teacherIds());
    }

    /** Professeurs assignés : uniquement des comptes ROLE_PROFESSEUR. null = inchangé (import initial). */
    private void applyTeachers(Formation f, List<Long> teacherIds) {
        if (teacherIds == null) {
            return;
        }
        List<User> teachers = userRepository.findAllById(teacherIds);
        if (teachers.size() != new HashSet<>(teacherIds).size()
                || teachers.stream().anyMatch(u -> u.getRole() != Role.ROLE_PROFESSEUR)) {
            throw badRequest("Seuls des comptes Professeur peuvent être assignés à une formation.");
        }
        f.getTeachers().clear();
        f.getTeachers().addAll(teachers);
    }

    private Lesson toLesson(LessonRequest lr, Set<String> allowedCodes, Set<String> used) {
        Lesson l = new Lesson();
        String code = lr.code() == null ? null : lr.code().trim();
        boolean reusable = code != null && LESSON_CODE.matcher(code).matches()
                && (allowedCodes == null || allowedCodes.contains(code)) && !used.contains(code);
        l.setCode(reusable ? code : newCode("l-", used));
        used.add(l.getCode());
        l.setTitle(lr.title().trim());
        l.setType(lr.type());
        l.setDuration(clean(lr.duration()));
        l.setContent(clean(lr.content()));
        l.setVideoUrl(url(lr.videoUrl(), "Lien vidéo de « " + l.getTitle() + " »"));
        if (lr.type() == LessonType.VIDEO && l.getVideoUrl() == null) {
            throw badRequest("La leçon vidéo « " + l.getTitle() + " » n'a pas de lien vidéo.");
        }
        return l;
    }

    private static String newCode(String prefix, Set<String> used) {
        String code;
        do {
            StringBuilder sb = new StringBuilder(prefix);
            for (int i = 0; i < 8; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            code = sb.toString();
        } while (used.contains(code));
        return code;
    }

    private static void requirePublishable(int lessonCount) {
        if (lessonCount == 0) {
            throw badRequest("Ajoutez au moins une leçon avant de publier la formation.");
        }
    }

    private Map<Long, Long> enrollmentCounts() {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : enrollmentRepository.countGroupedByFormation()) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return counts;
    }

    private static String clean(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    private static String url(String s, String label) {
        String v = clean(s);
        if (v != null && !SAFE_URL.matcher(v).matches()) {
            throw badRequest(label + " invalide : il doit commencer par https:// et ne pas contenir d'espace.");
        }
        return v;
    }

    static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Formation introuvable.");
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
