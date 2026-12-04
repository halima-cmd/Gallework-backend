package gallework_backend.classroom;

import java.time.Duration;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Séance en visioconférence d'un module (une séance par module), planifiée par un professeur.
 * Rattachée par (formation, code du module) pour survivre aux modifications de la formation.
 */
@Entity
@Table(name = "module_sessions",
        uniqueConstraints = @UniqueConstraint(columnNames = {"formation_id", "module_code"}))
@Getter
@Setter
@NoArgsConstructor
public class ModuleSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "formation_id", nullable = false)
    private Long formationId;

    @Column(name = "module_code", nullable = false, length = 50)
    private String moduleCode;

    @Column(nullable = false)
    private Instant startsAt;

    @Column(nullable = false)
    private int durationMinutes;

    /** Nom de la salle Jitsi, aléatoire et non devinable ; jamais exposé publiquement. */
    @Column(nullable = false, unique = true, length = 60)
    private String roomName;

    /** Email du professeur (ou de l'admin) qui a planifié la séance. */
    @Column(length = 255)
    private String scheduledBy;

    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * Rappels par email déjà envoyés : on enregistre l'heure de début pour laquelle ils l'ont été.
     * Si la séance est déplacée (startsAt change), les rappels repartent pour le nouvel horaire.
     */
    private Instant dayReminderSentFor;

    private Instant hourReminderSentFor;

    public Instant endsAt() {
        return startsAt.plus(Duration.ofMinutes(durationMinutes));
    }
}
