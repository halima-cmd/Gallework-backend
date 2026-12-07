package gallework_backend.classroom;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import gallework_backend.classroom.SessionReminderEvent.Kind;
import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationModule;
import gallework_backend.formation.FormationRepository;
import gallework_backend.user.User;

/**
 * Rappels par email avant chaque séance en visio : la veille (24 h avant) et peu avant (1 h avant),
 * aux inscrits ayant accès à la formation et à ses professeurs. Vérifié chaque minute.
 * - Un rappel n'est envoyé qu'une fois par horaire (une séance déplacée reçoit de nouveaux rappels).
 * - Séance planifiée tardivement : pas de rappel « veille » s'il reste moins de 2 h, seul le rappel « 1 h » part.
 * - Serveur arrêté au mauvais moment : le rappel part dès le redémarrage, tant que la séance n'a pas commencé.
 */
@Component
public class SessionReminderJob {

    private static final Logger log = LoggerFactory.getLogger(SessionReminderJob.class);

    private final ModuleSessionRepository sessionRepository;
    private final FormationRepository formationRepository;
    private final ClassroomService classroomService;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final Duration dayBefore;
    private final Duration hourBefore;

    public SessionReminderJob(ModuleSessionRepository sessionRepository, FormationRepository formationRepository,
                              ClassroomService classroomService, ApplicationEventPublisher events,
                              PlatformTransactionManager transactionManager,
                              @Value("${app.reminders.enabled:true}") boolean enabled,
                              @Value("${app.reminders.day-before:PT24H}") Duration dayBefore,
                              @Value("${app.reminders.hour-before:PT1H}") Duration hourBefore) {
        this.sessionRepository = sessionRepository;
        this.formationRepository = formationRepository;
        this.classroomService = classroomService;
        this.events = events;
        this.tx = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
        this.dayBefore = dayBefore;
        this.hourBefore = hourBefore;
    }

    @Scheduled(fixedDelayString = "${app.reminders.check-interval:PT1M}", initialDelayString = "PT30S")
    public void run() {
        if (enabled) {
            try {
                sendDueReminders(Instant.now());
            } catch (RuntimeException e) {
                log.error("Échec de l'envoi des rappels de séance : {}", e.getMessage(), e);
            }
        }
    }

    /**
     * Envoie les rappels dus à l'instant {@code now} ; renvoie le nombre d'emails programmés.
     * Transaction explicite (et non @Transactional) : run() appelle cette méthode depuis la même classe,
     * ce qui contournerait le proxy Spring.
     */
    public int sendDueReminders(Instant now) {
        Integer sent = tx.execute(status -> sendDueRemindersInTransaction(now));
        return sent == null ? 0 : sent;
    }

    private int sendDueRemindersInTransaction(Instant now) {
        List<ModuleSession> sessions = sessionRepository.findByStartsAtAfterAndStartsAtLessThanEqual(now, now.plus(dayBefore));
        if (sessions.isEmpty()) {
            return 0;
        }
        Map<Long, Formation> formations = formationRepository
                .findAllById(sessions.stream().map(ModuleSession::getFormationId).distinct().toList())
                .stream().collect(Collectors.toMap(Formation::getId, Function.identity()));
        int sent = 0;
        for (ModuleSession s : sessions) {
            Formation f = formations.get(s.getFormationId());
            Kind kind = dueKind(s, now);
            if (f == null || kind == null) {
                continue;
            }
            // Marqué avant l'envoi : en cas de nouvel essai, pas de doublon.
            if (kind == Kind.BIENTOT) {
                s.setHourReminderSentFor(s.getStartsAt());
            }
            s.setDayReminderSentFor(s.getStartsAt());
            if (kind == Kind.VEILLE && Duration.between(now, s.getStartsAt()).compareTo(hourBefore.multipliedBy(2)) < 0) {
                continue; // planifiée trop tard pour un rappel « veille » : seul le rappel « 1 h » partira
            }
            sent += notify(f, s, kind);
        }
        if (sent > 0) {
            log.info("{} rappel(s) de séance programmé(s)", sent);
        }
        return sent;
    }

    private Kind dueKind(ModuleSession s, Instant now) {
        Instant start = s.getStartsAt();
        if (start.equals(s.getHourReminderSentFor())) {
            return null;
        }
        if (!now.isBefore(start.minus(hourBefore))) {
            return Kind.BIENTOT;
        }
        if (!start.equals(s.getDayReminderSentFor()) && !now.isBefore(start.minus(dayBefore))) {
            return Kind.VEILLE;
        }
        return null;
    }

    private int notify(Formation f, ModuleSession s, Kind kind) {
        int index = -1;
        List<FormationModule> modules = f.getModules();
        for (int i = 0; i < modules.size(); i++) {
            if (s.getModuleCode().equals(modules.get(i).getCode())) {
                index = i;
            }
        }
        if (index < 0) {
            return 0; // module supprimé de la formation
        }
        String moduleTitle = modules.get(index).getTitle();
        String teacherNames = f.getTeachers().stream().map(t -> t.getPrenom() + " " + t.getNom())
                .collect(Collectors.joining(", "));
        int count = 0;
        for (User u : classroomService.learnersToNotify(f).stream().filter(User::isEnabled).toList()) {
            events.publishEvent(new SessionReminderEvent(kind, false, u.getEmail(), u.getPrenom(), f.getId(), f.getTitle(),
                    index, moduleTitle, s.getStartsAt(), s.getDurationMinutes(), teacherNames));
            count++;
        }
        for (User t : f.getTeachers().stream().filter(User::isEnabled).toList()) {
            events.publishEvent(new SessionReminderEvent(kind, true, t.getEmail(), t.getPrenom(), f.getId(), f.getTitle(),
                    index, moduleTitle, s.getStartsAt(), s.getDurationMinutes(), teacherNames));
            count++;
        }
        return count;
    }
}
