package gallework_backend.classroom;

import java.time.Instant;

/**
 * Rappel d'une séance en visio pour un destinataire (apprenant ou professeur).
 * Publié par {@link SessionReminderJob}, envoyé par email après le commit.
 */
public record SessionReminderEvent(Kind kind, boolean teacher, String email, String prenom, Long formationId,
                                   String formationTitle, int moduleIndex, String moduleTitle, Instant startsAt,
                                   int durationMinutes, String teacherNames) {

    /** VEILLE : ~24 h avant ; BIENTOT : ~1 h avant. */
    public enum Kind { VEILLE, BIENTOT }
}
