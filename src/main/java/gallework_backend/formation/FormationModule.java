package gallework_backend.formation;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Module (partie) d'une formation, contenant des leçons ordonnées. */
@Entity
@Table(name = "formation_modules")
@Getter
@Setter
@NoArgsConstructor
public class FormationModule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Identifiant stable du module (conservé quand la formation est modifiée) : la séance en visio
     * et les documents PDF du module y sont rattachés. Unique au sein d'une formation.
     */
    @Column(length = 50)
    private String code;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(length = 50)
    private String duration;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "module_id", nullable = false)
    @OrderColumn(name = "position")
    private List<Lesson> lessons = new ArrayList<>();
}
