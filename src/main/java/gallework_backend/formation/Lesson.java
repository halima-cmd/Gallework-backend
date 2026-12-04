package gallework_backend.formation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Leçon d'un module.
 * {@code code} est l'identifiant stable exposé à l'API et enregistré dans la progression des apprenants
 * (enrollment_completed_lessons) : il est conservé quand la formation est modifiée.
 * Unique au sein d'une formation (contrôlé par {@link FormationService}).
 */
@Entity
@Table(name = "lessons")
@Getter
@Setter
@NoArgsConstructor
public class Lesson {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false, length = 300)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private LessonType type = LessonType.TEXTE;

    /** Texte de la leçon (texte brut, les retours à la ligne sont conservés à l'affichage). */
    @Column(columnDefinition = "TEXT")
    private String content;

    /** Vidéo : lien YouTube, Vimeo ou fichier .mp4 / .webm (https). */
    @Column(length = 1000)
    private String videoUrl;

    @Column(length = 50)
    private String duration;
}
