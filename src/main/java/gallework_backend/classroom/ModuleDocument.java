package gallework_backend.classroom;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Document PDF déposé par un professeur pour un module (support de la séance). */
@Entity
@Table(name = "module_documents", indexes = @Index(columnList = "formation_id, module_code"))
@Getter
@Setter
@NoArgsConstructor
public class ModuleDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "formation_id", nullable = false)
    private Long formationId;

    @Column(name = "module_code", nullable = false, length = 50)
    private String moduleCode;

    /** Titre affiché (par défaut : nom du fichier envoyé, sans l'extension). */
    @Column(nullable = false, length = 200)
    private String title;

    /** Nom du fichier sur le disque (UUID.pdf), jamais dérivé du nom envoyé. */
    @Column(nullable = false, unique = true, length = 60)
    private String storedName;

    @Column(nullable = false)
    private long sizeBytes;

    @Column(length = 255)
    private String uploadedBy;

    @Column(length = 200)
    private String uploadedByName;

    @Column(nullable = false, updatable = false)
    private Instant uploadedAt;

    @PrePersist
    void onCreate() {
        uploadedAt = Instant.now();
    }
}
