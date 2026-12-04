package gallework_backend.enrollment;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import gallework_backend.user.User;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Suivi d'une formation par un apprenant : leçons terminées, fin, certificat. */
@Entity
@Table(name = "enrollments",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "formation_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Enrollment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) // supprimer un utilisateur supprime son suivi
    private User user;

    /** Identifiant de la formation (table formations). */
    @Column(name = "formation_id", nullable = false)
    private Long formationId;

    /** Nombre de leçons au dernier passage ; le nombre affiché est recalculé depuis la formation. */
    @Column(nullable = false)
    private int totalLessons;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "enrollment_completed_lessons", joinColumns = @JoinColumn(name = "enrollment_id"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    @Column(name = "lesson_id", nullable = false, length = 50)
    private Set<String> completedLessons = new HashSet<>();

    @Column(nullable = false, updatable = false)
    private Instant enrolledAt;

    @Column(nullable = false)
    private Instant lastActivityAt;

    /** Renseigné quand toutes les leçons sont terminées. */
    private Instant completedAt;

    /** Numéro du certificat, délivré à la fin de la formation. */
    @Column(unique = true, length = 30)
    private String certificateCode;

    @PrePersist
    void onCreate() {
        enrolledAt = Instant.now();
        lastActivityAt = enrolledAt;
    }

    public boolean isCompleted() {
        return completedAt != null;
    }
}
