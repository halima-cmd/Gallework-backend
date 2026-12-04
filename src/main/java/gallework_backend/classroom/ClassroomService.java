package gallework_backend.classroom;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.classroom.ClassroomDtos.DocumentDto;
import gallework_backend.classroom.ClassroomDtos.JoinDto;
import gallework_backend.classroom.ClassroomDtos.ModuleLiveDto;
import gallework_backend.classroom.ClassroomDtos.MyDocumentDto;
import gallework_backend.classroom.ClassroomDtos.MySessionDto;
import gallework_backend.classroom.ClassroomDtos.NextSessionDto;
import gallework_backend.classroom.ClassroomDtos.ParticipantDto;
import gallework_backend.classroom.ClassroomDtos.ScheduleRequest;
import gallework_backend.classroom.ClassroomDtos.SessionDto;
import gallework_backend.classroom.ClassroomDtos.SessionStatus;
import gallework_backend.classroom.ClassroomDtos.TeacherFormationDto;
import gallework_backend.classroom.ClassroomDtos.TeacherFormationItem;
import gallework_backend.enrollment.Enrollment;
import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationModule;
import gallework_backend.formation.FormationRepository;
import gallework_backend.formation.Lesson;
import gallework_backend.payment.Payment;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.payment.PaymentService;
import gallework_backend.payment.PaymentStatus;
import gallework_backend.user.Role;
import gallework_backend.user.User;

/**
 * Séances en visioconférence (Jitsi Meet) et documents PDF des modules.
 * - Professeur : formations qui lui sont assignées (l'admin : toutes) ; planifie, anime, dépose les PDF.
 * - Apprenant : formations auxquelles il a accès (gratuite ou paiement validé) ; rejoint, télécharge.
 */
@Service
public class ClassroomService {

    /** Les apprenants peuvent entrer dans la salle 15 min avant le début, jusqu'à la fin. */
    static final Duration LEARNER_EARLY = Duration.ofMinutes(15);
    /** Le professeur peut ouvrir la salle 1 h avant et jusqu'à 1 h après la fin. */
    static final Duration TEACHER_MARGIN = Duration.ofHours(1);
    static final long MAX_PDF_BYTES = 20L * 1024 * 1024;
    private static final String ROOM_CHARS = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FormationRepository formationRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final ModuleSessionRepository sessionRepository;
    private final ModuleDocumentRepository documentRepository;
    private final DocumentStorage storage;
    private final String visioBaseUrl;

    public ClassroomService(FormationRepository formationRepository, EnrollmentRepository enrollmentRepository,
                            PaymentRepository paymentRepository, PaymentService paymentService,
                            ModuleSessionRepository sessionRepository, ModuleDocumentRepository documentRepository,
                            DocumentStorage storage, @Value("${app.visio.base-url:https://meet.jit.si}") String visioBaseUrl) {
        this.formationRepository = formationRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.paymentRepository = paymentRepository;
        this.paymentService = paymentService;
        this.sessionRepository = sessionRepository;
        this.documentRepository = documentRepository;
        this.storage = storage;
        this.visioBaseUrl = visioBaseUrl.replaceAll("/+$", "");
    }

    // ───────────── Lecture (utilisé aussi par FormationService) ─────────────

    @Transactional(readOnly = true)
    public List<ModuleLiveDto> modulesLive(Formation f) {
        Map<String, ModuleSession> sessions = sessionRepository.findByFormationId(f.getId()).stream()
                .collect(Collectors.toMap(ModuleSession::getModuleCode, Function.identity()));
        Map<String, List<ModuleDocument>> docs = documentRepository.findByFormationIdOrderByUploadedAtAsc(f.getId()).stream()
                .collect(Collectors.groupingBy(ModuleDocument::getModuleCode));
        Instant now = Instant.now();
        List<ModuleLiveDto> out = new ArrayList<>();
        List<FormationModule> modules = f.getModules();
        for (int i = 0; i < modules.size(); i++) {
            FormationModule m = modules.get(i);
            ModuleSession s = sessions.get(m.getCode());
            out.add(new ModuleLiveDto(m.getCode(), i, m.getTitle(), m.getDuration(),
                    s == null ? null : sessionDto(s, now),
                    docs.getOrDefault(m.getCode(), List.of()).stream().map(ClassroomService::documentDto).toList()));
        }
        return out;
    }

    /** Début de la séance de chaque module planifié (fiche publique). */
    @Transactional(readOnly = true)
    public Map<String, ModuleSession> sessionsByModule(Long formationId) {
        return sessionRepository.findByFormationId(formationId).stream()
                .collect(Collectors.toMap(ModuleSession::getModuleCode, Function.identity()));
    }

    // ───────────── Professeur ─────────────

    @Transactional(readOnly = true)
    public List<TeacherFormationItem> teacherFormations(User user) {
        List<Formation> formations = user.getRole() == Role.ROLE_ADMIN
                ? formationRepository.findAllByOrderByIdAsc()
                : formationRepository.findByTeachersIdOrderByIdAsc(user.getId());
        Instant now = Instant.now();
        return formations.stream().map(f -> {
            List<ModuleLiveDto> modules = modulesLive(f);
            NextSessionDto next = modules.stream()
                    .filter(m -> m.session() != null && m.session().status() != SessionStatus.ENDED)
                    .min(Comparator.comparing(m -> m.session().startsAt()))
                    .map(m -> new NextSessionDto(m.code(), m.title(), m.session().startsAt(), m.session().status()))
                    .orElse(null);
            return new TeacherFormationItem(f.getId(), f.getTitle(), f.getImageUrl(), f.getCategory(), f.isPublished(),
                    modules.size(), (int) modules.stream().filter(m -> m.session() != null).count(),
                    modules.stream().mapToInt(m -> m.documents().size()).sum(),
                    participants(f).size(), next);
        }).toList();
    }

    @Transactional(readOnly = true)
    public TeacherFormationDto teacherFormation(User user, Long formationId) {
        Formation f = requireTeacher(user, formationId);
        return new TeacherFormationDto(f.getId(), f.getTitle(), f.getImageUrl(), f.isPublished(), modulesLive(f),
                participants(f));
    }

    @Transactional
    public ModuleLiveDto schedule(User user, Long formationId, String moduleCode, ScheduleRequest req) {
        Formation f = requireTeacher(user, formationId);
        requireModule(f, moduleCode);
        if (!req.startsAt().plus(Duration.ofMinutes(req.durationMinutes())).isAfter(Instant.now())) {
            throw badRequest("Cette date est déjà passée : choisissez une date et une heure à venir.");
        }
        ModuleSession s = sessionRepository.findByFormationIdAndModuleCode(formationId, moduleCode).orElseGet(() -> {
            ModuleSession n = new ModuleSession();
            n.setFormationId(formationId);
            n.setModuleCode(moduleCode);
            n.setRoomName(newRoomName());
            return n;
        });
        s.setStartsAt(req.startsAt());
        s.setDurationMinutes(req.durationMinutes());
        s.setScheduledBy(user.getEmail());
        s.setUpdatedAt(Instant.now());
        sessionRepository.save(s);
        return moduleLive(f, moduleCode);
    }

    @Transactional
    public ModuleLiveDto unschedule(User user, Long formationId, String moduleCode) {
        Formation f = requireTeacher(user, formationId);
        requireModule(f, moduleCode);
        sessionRepository.findByFormationIdAndModuleCode(formationId, moduleCode).ifPresent(sessionRepository::delete);
        return moduleLive(f, moduleCode);
    }

    @Transactional(readOnly = true)
    public JoinDto teacherJoin(User user, Long formationId, String moduleCode) {
        Formation f = requireTeacher(user, formationId);
        requireModule(f, moduleCode);
        ModuleSession s = requireSession(formationId, moduleCode);
        Instant now = Instant.now();
        if (now.isBefore(s.getStartsAt().minus(TEACHER_MARGIN)) || now.isAfter(s.endsAt().plus(TEACHER_MARGIN))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La salle s'ouvre 1 h avant le début de la séance et se ferme 1 h après la fin.");
        }
        return join(s, user.getPrenom() + " " + user.getNom() + " (Professeur)");
    }

    @Transactional
    public DocumentDto upload(User user, Long formationId, String moduleCode, MultipartFile file, String title) {
        Formation f = requireTeacher(user, formationId);
        requireModule(f, moduleCode);
        if (file == null || file.isEmpty()) {
            throw badRequest("Choisissez un fichier PDF.");
        }
        if (file.getSize() > MAX_PDF_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Fichier trop volumineux (20 Mo maximum).");
        }
        String storedName;
        try (InputStream raw = file.getInputStream(); BufferedInputStream in = new BufferedInputStream(raw)) {
            in.mark(8);
            byte[] head = in.readNBytes(5);
            in.reset();
            if (!Arrays.equals(head, "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
                throw badRequest("Ce fichier n'est pas un PDF valide.");
            }
            storedName = storage.store(in);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "L'enregistrement du fichier a échoué.");
        }
        ModuleDocument d = new ModuleDocument();
        d.setFormationId(formationId);
        d.setModuleCode(moduleCode);
        d.setTitle(documentTitle(title, file.getOriginalFilename()));
        d.setStoredName(storedName);
        d.setSizeBytes(file.getSize());
        d.setUploadedBy(user.getEmail());
        d.setUploadedByName(user.getPrenom() + " " + user.getNom());
        documentRepository.save(d);
        return documentDto(d);
    }

    @Transactional
    public void deleteDocument(User user, Long documentId) {
        ModuleDocument d = documentRepository.findById(documentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document introuvable."));
        requireTeacher(user, d.getFormationId());
        documentRepository.delete(d);
        storage.delete(d.getStoredName());
    }

    // ───────────── Apprenant ─────────────

    @Transactional(readOnly = true)
    public JoinDto learnerJoin(User user, Long formationId, String moduleCode) {
        Formation f = formationRepository.findById(formationId).orElseThrow(ClassroomService::formationNotFound);
        if (isTeacherOf(user, f)) {
            return teacherJoin(user, formationId, moduleCode);
        }
        requireLearnerAccess(user, f);
        requireModule(f, moduleCode);
        ModuleSession s = requireSession(formationId, moduleCode);
        Instant now = Instant.now();
        if (now.isBefore(s.getStartsAt().minus(LEARNER_EARLY))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La séance n'a pas encore commencé : la salle ouvre 15 minutes avant le début.");
        }
        if (now.isAfter(s.endsAt())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette séance est terminée.");
        }
        return join(s, user.getPrenom() + " " + user.getNom());
    }

    /** Séances à venir ou en cours des formations suivies, de la plus proche à la plus lointaine. */
    @Transactional(readOnly = true)
    public List<MySessionDto> mySessions(User user) {
        Map<Long, Formation> formations = myFormations(user);
        Instant now = Instant.now();
        List<MySessionDto> out = new ArrayList<>();
        for (ModuleSession s : sessionRepository.findByFormationIdIn(formations.keySet())) {
            Formation f = formations.get(s.getFormationId());
            int idx = moduleIndex(f, s.getModuleCode());
            SessionDto dto = sessionDto(s, now);
            if (idx < 0 || dto.status() == SessionStatus.ENDED) {
                continue;
            }
            out.add(new MySessionDto(f.getId(), f.getTitle(), f.getImageUrl(), s.getModuleCode(), idx,
                    f.getModules().get(idx).getTitle(), dto));
        }
        out.sort(Comparator.comparing(m -> m.session().startsAt()));
        return out;
    }

    /** PDF de toutes les formations suivies, par formation puis par module. */
    @Transactional(readOnly = true)
    public List<MyDocumentDto> myDocuments(User user) {
        Map<Long, Formation> formations = myFormations(user);
        List<MyDocumentDto> out = new ArrayList<>();
        for (ModuleDocument d : documentRepository.findByFormationIdInOrderByUploadedAtAsc(formations.keySet())) {
            Formation f = formations.get(d.getFormationId());
            int idx = moduleIndex(f, d.getModuleCode());
            if (idx < 0) {
                continue; // module supprimé de la formation
            }
            out.add(new MyDocumentDto(d.getId(), d.getTitle(), d.getSizeBytes(), d.getUploadedAt(), d.getUploadedByName(),
                    f.getId(), f.getTitle(), d.getModuleCode(), idx, f.getModules().get(idx).getTitle()));
        }
        out.sort(Comparator.comparing(MyDocumentDto::formationTitle).thenComparing(MyDocumentDto::moduleIndex)
                .thenComparing(MyDocumentDto::uploadedAt));
        return out;
    }

    public record DocumentFile(ModuleDocument document, Resource resource) {
    }

    /** Fichier PDF : apprenant ayant accès à la formation, ou son professeur / un admin. */
    @Transactional(readOnly = true)
    public DocumentFile documentFile(User user, Long documentId) {
        ModuleDocument d = documentRepository.findById(documentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document introuvable."));
        Formation f = formationRepository.findById(d.getFormationId()).orElseThrow(ClassroomService::formationNotFound);
        if (!isTeacherOf(user, f)) {
            requireLearnerAccess(user, f);
            if (moduleIndex(f, d.getModuleCode()) < 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document introuvable.");
            }
        }
        Resource r = storage.load(d.getStoredName());
        if (!r.exists()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier introuvable sur le serveur.");
        }
        return new DocumentFile(d, r);
    }

    // ───────────── Suppression d'une formation ─────────────

    @Transactional
    public void deleteAllFor(Long formationId) {
        sessionRepository.deleteByFormationId(formationId);
        List<ModuleDocument> docs = documentRepository.findByFormationIdOrderByUploadedAtAsc(formationId);
        documentRepository.deleteAll(docs);
        docs.forEach(d -> storage.delete(d.getStoredName()));
    }

    // ───────────── Interne ─────────────

    public static boolean isTeacherOf(User user, Formation f) {
        return user.getRole() == Role.ROLE_ADMIN
                || (user.getRole() == Role.ROLE_PROFESSEUR
                    && f.getTeachers().stream().anyMatch(t -> t.getId().equals(user.getId())));
    }

    private Formation requireTeacher(User user, Long formationId) {
        Formation f = formationRepository.findById(formationId).orElseThrow(ClassroomService::formationNotFound);
        if (!isTeacherOf(user, f)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette formation ne vous est pas assignée.");
        }
        return f;
    }

    /** Même règle que le contenu des leçons : accès (gratuite ou payée) et formation publiée ou déjà commencée. */
    private void requireLearnerAccess(User user, Formation f) {
        if (!f.isPublished() && enrollmentRepository.findByUserIdAndFormationId(user.getId(), f.getId()).isEmpty()) {
            throw formationNotFound();
        }
        paymentService.requireAccess(user.getId(), CatalogFormation.of(f));
    }

    /** Formations suivies (commencées ou payées) auxquelles l'utilisateur a toujours accès. */
    private Map<Long, Formation> myFormations(User user) {
        Set<Long> enrolled = enrollmentRepository.findByUserIdOrderByLastActivityAtDesc(user.getId()).stream()
                .map(Enrollment::getFormationId).collect(Collectors.toSet());
        Set<Long> ids = new LinkedHashSet<>(enrolled);
        ids.addAll(paymentRepository.findPaidFormationIds(user.getId()));
        Map<Long, Formation> out = new LinkedHashMap<>();
        for (Formation f : formationRepository.findAllById(ids)) {
            if ((f.isPublished() || enrolled.contains(f.getId()))
                    && paymentService.hasAccess(user.getId(), CatalogFormation.of(f))) {
                out.put(f.getId(), f);
            }
        }
        return out;
    }

    /**
     * Apprenants à prévenir (rappels de séance) : inscrits (formation commencée ou paiement validé) ayant toujours
     * accès à la formation. Les professeurs n'en font pas partie (ils reçoivent leur propre rappel).
     */
    @Transactional(readOnly = true)
    public List<User> learnersToNotify(Formation f) {
        Map<Long, User> users = new LinkedHashMap<>();
        Set<Long> enrolled = new java.util.HashSet<>();
        for (Enrollment e : enrollmentRepository.findByFormationId(f.getId())) {
            users.put(e.getUser().getId(), e.getUser());
            enrolled.add(e.getUser().getId());
        }
        for (Payment p : paymentRepository.findByFormationIdAndStatus(f.getId(), PaymentStatus.PAID)) {
            users.putIfAbsent(p.getUser().getId(), p.getUser());
        }
        CatalogFormation cf = CatalogFormation.of(f);
        return users.values().stream()
                .filter(u -> f.isPublished() || enrolled.contains(u.getId()))
                .filter(u -> paymentService.hasAccess(u.getId(), cf))
                .filter(u -> !isTeacherOf(u, f))
                .toList();
    }

    /** Inscrits : ceux qui ont commencé la formation, et ceux dont le paiement est validé. */
    private List<ParticipantDto> participants(Formation f) {
        Map<Long, ParticipantDto> byUser = new LinkedHashMap<>();
        Set<String> codes = f.allLessons().stream().map(Lesson::getCode).collect(Collectors.toSet());
        for (Enrollment e : enrollmentRepository.findByFormationId(f.getId())) {
            User u = e.getUser();
            int done = (int) e.getCompletedLessons().stream().filter(codes::contains).count();
            int progress = e.isCompleted() ? 100 : codes.isEmpty() ? 0 : (int) Math.floor(done * 100.0 / codes.size());
            byUser.put(u.getId(), new ParticipantDto(u.getId(), u.getPrenom() + " " + u.getNom(), u.getEmail(),
                    u.getTelephone(), progress));
        }
        for (Payment p : paymentRepository.findByFormationIdAndStatus(f.getId(), PaymentStatus.PAID)) {
            User u = p.getUser();
            byUser.putIfAbsent(u.getId(), new ParticipantDto(u.getId(), u.getPrenom() + " " + u.getNom(), u.getEmail(),
                    u.getTelephone(), null));
        }
        List<ParticipantDto> list = new ArrayList<>(byUser.values());
        list.sort(Comparator.comparing(ParticipantDto::nomComplet, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    private ModuleLiveDto moduleLive(Formation f, String moduleCode) {
        return modulesLive(f).stream().filter(m -> moduleCode.equals(m.code())).findFirst().orElseThrow();
    }

    private static int moduleIndex(Formation f, String moduleCode) {
        List<FormationModule> modules = f.getModules();
        for (int i = 0; i < modules.size(); i++) {
            if (moduleCode.equals(modules.get(i).getCode())) {
                return i;
            }
        }
        return -1;
    }

    private static void requireModule(Formation f, String moduleCode) {
        if (moduleIndex(f, moduleCode) < 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Module introuvable.");
        }
    }

    private ModuleSession requireSession(Long formationId, String moduleCode) {
        return sessionRepository.findByFormationIdAndModuleCode(formationId, moduleCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Aucune séance en visio n'est encore planifiée pour ce module."));
    }

    /**
     * Lien Jitsi nominatif : le nom est pré-rempli et l'écran d'attente sauté, l'utilisateur entre directement.
     * Les paramètres après # sont lus par Jitsi (valeurs JSON) et ne sont pas envoyés au serveur.
     */
    private JoinDto join(ModuleSession s, String displayName) {
        String name = URLEncoder.encode("\"" + displayName.replace("\"", "") + "\"", StandardCharsets.UTF_8).replace("+", "%20");
        String url = visioBaseUrl + "/" + s.getRoomName()
                + "#config.prejoinConfig.enabled=false&config.prejoinPageEnabled=false&userInfo.displayName=" + name;
        return new JoinDto(url, s.getStartsAt(), s.endsAt());
    }

    private String newRoomName() {
        String name;
        do {
            StringBuilder sb = new StringBuilder("GalleWork-");
            for (int i = 0; i < 20; i++) {
                sb.append(ROOM_CHARS.charAt(RANDOM.nextInt(ROOM_CHARS.length())));
            }
            name = sb.toString();
        } while (sessionRepository.existsByRoomName(name));
        return name;
    }

    static SessionDto sessionDto(ModuleSession s, Instant now) {
        Instant opens = s.getStartsAt().minus(LEARNER_EARLY);
        SessionStatus status = now.isBefore(opens) ? SessionStatus.UPCOMING
                : now.isAfter(s.endsAt()) ? SessionStatus.ENDED : SessionStatus.OPEN;
        return new SessionDto(s.getStartsAt(), s.getDurationMinutes(), s.endsAt(), opens, status);
    }

    static DocumentDto documentDto(ModuleDocument d) {
        return new DocumentDto(d.getId(), d.getTitle(), d.getSizeBytes(), d.getUploadedAt(), d.getUploadedByName());
    }

    private static String documentTitle(String title, String originalName) {
        String t = StringUtils.hasText(title) ? title
                : Optional.ofNullable(originalName).map(n -> n.replaceAll("(?i)\\.pdf$", "")).orElse("Document");
        t = t.replaceAll("[\\p{Cntrl}/\\\\]", " ").trim();
        if (t.isEmpty()) {
            t = "Document";
        }
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    private static ResponseStatusException formationNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Formation introuvable.");
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
