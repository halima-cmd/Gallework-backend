package gallework_backend.formation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import gallework_backend.user.User;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Formation administrable depuis le back-office.
 * L'identifiant est attribué par {@link FormationService} (pas d'auto-incrément) afin de conserver
 * les identifiants historiques (1-4, 101-104) déjà référencés par les paiements et les suivis.
 */
@Entity
@Table(name = "formations")
@Getter
@Setter
@NoArgsConstructor
public class Formation {

    @Id
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FormationType type;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 50)
    private String category;

    @Column(length = 50)
    private String level;

    /** Prix en unités de la devise (XOF n'a pas de centimes). 0 = gratuite. */
    @Column(nullable = false)
    private long price;

    @Column(nullable = false, length = 3)
    private String currency = "XOF";

    /** Durée affichée, texte libre (ex. "8 semaines"). */
    @Column(length = 50)
    private String duration;

    @Column(length = 1000)
    private String imageUrl;

    @Column(columnDefinition = "TEXT")
    private String description;

    @ElementCollection
    @CollectionTable(name = "formation_objectives", joinColumns = @JoinColumn(name = "formation_id"))
    @OrderColumn(name = "position")
    @Column(name = "objective", nullable = false, length = 500)
    private List<String> objectives = new ArrayList<>();

    @Column(length = 150)
    private String trainerName;

    @Column(length = 500)
    private String trainerRole;

    @Column(columnDefinition = "TEXT")
    private String trainerBio;

    @Column(length = 1000)
    private String trainerAvatarUrl;

    @ElementCollection
    @CollectionTable(name = "formation_testimonials", joinColumns = @JoinColumn(name = "formation_id"))
    @OrderColumn(name = "position")
    private List<Testimonial> testimonials = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "formation_id", nullable = false)
    @OrderColumn(name = "position")
    private List<FormationModule> modules = new ArrayList<>();

    /** Professeurs (comptes ROLE_PROFESSEUR) assignés par l'admin : ils planifient les séances et déposent les PDF. */
    @ManyToMany
    @JoinTable(name = "formation_teachers",
            joinColumns = @JoinColumn(name = "formation_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<User> teachers = new LinkedHashSet<>();

    /** Visible dans le catalogue public. Une formation non publiée est un brouillon. */
    @Column(nullable = false)
    private boolean published;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public boolean isFree() {
        return price <= 0;
    }

    public List<Lesson> allLessons() {
        return modules.stream().flatMap(m -> m.getLessons().stream()).toList();
    }
}
