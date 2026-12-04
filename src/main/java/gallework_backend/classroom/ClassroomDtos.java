package gallework_backend.classroom;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** DTO des séances en visio et des documents PDF. */
public final class ClassroomDtos {

    private ClassroomDtos() {
    }

    /** UPCOMING : pas encore ouverte ; OPEN : on peut rejoindre (dès 15 min avant le début) ; ENDED : terminée. */
    public enum SessionStatus { UPCOMING, OPEN, ENDED }

    public record SessionDto(Instant startsAt, int durationMinutes, Instant endsAt, Instant joinOpensAt,
                             SessionStatus status) {
    }

    public record DocumentDto(Long id, String title, long sizeBytes, Instant uploadedAt, String uploadedByName) {
    }

    /** Module avec sa séance (null si pas encore planifiée) et ses PDF. */
    public record ModuleLiveDto(String code, int index, String title, String duration, SessionDto session,
                                List<DocumentDto> documents) {
    }

    /** Apprenant inscrit à une formation (vu par le professeur). progress : null s'il n'a pas encore commencé. */
    public record ParticipantDto(Long id, String nomComplet, String email, String telephone, Integer progress) {
    }

    public record NextSessionDto(String moduleCode, String moduleTitle, Instant startsAt, SessionStatus status) {
    }

    public record TeacherFormationItem(Long id, String title, String imageUrl, String category, boolean published,
                                       int modulesCount, int scheduledCount, int documentsCount, int participants,
                                       NextSessionDto nextSession) {
    }

    public record TeacherFormationDto(Long id, String title, String imageUrl, boolean published,
                                      List<ModuleLiveDto> modules, List<ParticipantDto> participants) {
    }

    public record ScheduleRequest(
            @NotNull(message = "Date et heure de début requises") Instant startsAt,
            @Min(value = 15, message = "Durée minimale : 15 minutes")
            @Max(value = 480, message = "Durée maximale : 8 heures") int durationMinutes) {
    }

    /** Lien de la salle de visio, nominatif (le nom de l'utilisateur est pré-rempli). */
    public record JoinDto(String url, Instant startsAt, Instant endsAt) {
    }

    /** Séance à venir ou en cours d'une formation suivie par l'apprenant. */
    public record MySessionDto(Long formationId, String formationTitle, String imageUrl, String moduleCode,
                               int moduleIndex, String moduleTitle, SessionDto session) {
    }

    /** PDF d'une formation suivie, avec sa formation et son module (page « Mes documents »). */
    public record MyDocumentDto(Long id, String title, long sizeBytes, Instant uploadedAt, String uploadedByName,
                                Long formationId, String formationTitle, String moduleCode, int moduleIndex,
                                String moduleTitle) {
    }
}
