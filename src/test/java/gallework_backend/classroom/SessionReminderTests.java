package gallework_backend.classroom;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.ReflectionTestUtils;

import gallework_backend.classroom.SessionReminderEvent.Kind;
import gallework_backend.enrollment.Enrollment;
import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationModule;
import gallework_backend.formation.FormationRepository;
import gallework_backend.formation.FormationType;
import gallework_backend.formation.Lesson;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

/** Rappels par email avant les séances en visio (la veille et 1 h avant). */
@SpringBootTest
@RecordApplicationEvents
class SessionReminderTests {

    @Autowired private SessionReminderJob job;
    @Autowired private ApplicationEvents events;
    @Autowired private UserRepository userRepository;
    @Autowired private FormationRepository formationRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private ModuleSessionRepository sessionRepository;
    @Autowired private ModuleDocumentRepository documentRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private Formation formation;
    private final Instant start = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MINUTES);

    private User user(String prenom, String email, Role role) {
        User u = new User();
        u.setPrenom(prenom);
        u.setNom("Test");
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("secret123"));
        u.setRole(role);
        return userRepository.save(u);
    }

    private void clean() {
        paymentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        sessionRepository.deleteAll();
        documentRepository.deleteAll();
        formationRepository.findAll().stream().filter(f -> f.getId() > 104).forEach(formationRepository::delete);
        userRepository.deleteAll();
    }

    @BeforeEach
    void setUp() {
        clean();
        User teacher = user("Ibrahima", "prof@example.com", Role.ROLE_PROFESSEUR);
        User enrolled = user("Moussa", "moussa@example.com", Role.ROLE_USER);
        user("Awa", "awa@example.com", Role.ROLE_USER); // inscrite nulle part : aucun rappel

        Formation f = new Formation();
        f.setId(formationRepository.maxId() + 1);
        f.setType(FormationType.DECOUVERTE);
        f.setTitle("Coaching en direct");
        f.setPrice(0);
        f.setPublished(true);
        FormationModule m = new FormationModule();
        m.setCode("m-test");
        m.setTitle("Lire le jeu");
        Lesson l = new Lesson();
        l.setCode("l-test");
        l.setTitle("Introduction");
        m.getLessons().add(l);
        f.getModules().add(m);
        f.getTeachers().add(teacher);
        formation = formationRepository.save(f);

        Enrollment e = new Enrollment();
        e.setUser(enrolled);
        e.setFormationId(formation.getId());
        e.setTotalLessons(1);
        enrollmentRepository.save(e);

        ModuleSession s = new ModuleSession();
        s.setFormationId(formation.getId());
        s.setModuleCode("m-test");
        s.setStartsAt(start);
        s.setDurationMinutes(90);
        s.setRoomName("GalleWork-test-room");
        s.setUpdatedAt(Instant.now());
        sessionRepository.save(s);
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private List<SessionReminderEvent> reminders() {
        return events.stream(SessionReminderEvent.class).toList();
    }

    @Test
    void sendsDayBeforeThenHourBeforeToLearnersAndTeachers() {
        assertThat(job.sendDueReminders(start.minus(Duration.ofHours(30)))).isZero();
        assertThat(reminders()).isEmpty();

        // La veille : l'apprenant inscrit et le professeur, pas Awa
        assertThat(job.sendDueReminders(start.minus(Duration.ofHours(23)))).isEqualTo(2);
        assertThat(reminders()).allMatch(r -> r.kind() == Kind.VEILLE)
                .extracting(SessionReminderEvent::email).containsExactlyInAnyOrder("moussa@example.com", "prof@example.com");
        SessionReminderEvent learner = reminders().stream().filter(r -> !r.teacher()).findFirst().orElseThrow();
        assertThat(learner.moduleTitle()).isEqualTo("Lire le jeu");
        assertThat(learner.moduleIndex()).isZero();
        assertThat(learner.teacherNames()).isEqualTo("Ibrahima Test");
        assertThat(learner.durationMinutes()).isEqualTo(90);

        // Pas de doublon
        assertThat(job.sendDueReminders(start.minus(Duration.ofHours(20)))).isZero();

        // 1 h avant
        events.clear();
        assertThat(job.sendDueReminders(start.minus(Duration.ofMinutes(55)))).isEqualTo(2);
        assertThat(reminders()).allMatch(r -> r.kind() == Kind.BIENTOT);
        assertThat(job.sendDueReminders(start.minus(Duration.ofMinutes(10)))).isZero();

        // Séance commencée : plus de rappel
        assertThat(job.sendDueReminders(start.plus(Duration.ofMinutes(5)))).isZero();
    }

    @Test
    void movedSessionGetsNewReminders() {
        job.sendDueReminders(start.minus(Duration.ofHours(23)));
        events.clear();

        ModuleSession s = sessionRepository.findByFormationIdAndModuleCode(formation.getId(), "m-test").orElseThrow();
        Instant later = start.plus(Duration.ofDays(1));
        s.setStartsAt(later);
        sessionRepository.save(s);

        assertThat(job.sendDueReminders(later.minus(Duration.ofHours(23)))).isEqualTo(2);
        assertThat(reminders()).allMatch(r -> r.kind() == Kind.VEILLE && r.startsAt().equals(later));
    }

    @Test
    void lateSchedulingOnlySendsTheHourReminder() {
        // Planifiée 90 min avant : pas de rappel « veille » juste avant le rappel « 1 h »
        assertThat(job.sendDueReminders(start.minus(Duration.ofMinutes(90)))).isZero();
        assertThat(job.sendDueReminders(start.minus(Duration.ofMinutes(59)))).isEqualTo(2);
        assertThat(reminders()).allMatch(r -> r.kind() == Kind.BIENTOT);
    }

    @Test
    void learnersWithoutAccessAreNotReminded() {
        formation.setPrice(50000); // devenue payante, Moussa n'a pas payé
        formationRepository.save(formation);
        assertThat(job.sendDueReminders(start.minus(Duration.ofHours(23)))).isEqualTo(1);
        assertThat(reminders()).singleElement().matches(SessionReminderEvent::teacher);
    }

    /** Régression : la tâche planifiée (run) doit ouvrir sa propre transaction, comme un appel direct. */
    @Test
    void scheduledRunWorksOutsideAnyTransaction() {
        ModuleSession s = sessionRepository.findByFormationIdAndModuleCode(formation.getId(), "m-test").orElseThrow();
        s.setStartsAt(Instant.now().plus(Duration.ofMinutes(50)));
        sessionRepository.save(s);
        ReflectionTestUtils.setField(job, "enabled", true);
        try {
            job.run();
        } finally {
            ReflectionTestUtils.setField(job, "enabled", false);
        }
        assertThat(reminders()).hasSize(2).allMatch(r -> r.kind() == Kind.BIENTOT);
    }
}
