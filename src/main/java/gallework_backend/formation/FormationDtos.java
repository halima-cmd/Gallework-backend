package gallework_backend.formation;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import gallework_backend.classroom.ClassroomDtos.DocumentDto;
import gallework_backend.classroom.ClassroomDtos.ModuleLiveDto;
import gallework_backend.classroom.ClassroomDtos.SessionDto;
import gallework_backend.classroom.ModuleSession;
import gallework_backend.user.User;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** DTO des formations : catalogue public, contenu des leçons, back-office. */
public final class FormationDtos {

    private FormationDtos() {
    }

    // ───────────── Public ─────────────

    /** Carte du catalogue. */
    public record FormationSummaryDto(Long id, FormationType type, String title, String category, String level,
                                      long price, String currency, boolean free, String duration, String imageUrl,
                                      String description, int modulesCount, int lessonsCount) {

        static FormationSummaryDto from(Formation f) {
            return new FormationSummaryDto(f.getId(), f.getType(), f.getTitle(), f.getCategory(), f.getLevel(),
                    f.getPrice(), f.getCurrency(), f.isFree(), f.getDuration(), f.getImageUrl(), f.getDescription(),
                    f.getModules().size(), f.allLessons().size());
        }
    }

    public record TrainerDto(String name, String role, String bio, String avatarUrl) {
    }

    public record TestimonialDto(String name, int stars, String text) {

        static TestimonialDto from(Testimonial t) {
            return new TestimonialDto(t.getName(), t.getStars(), t.getText());
        }
    }

    /** Leçon telle qu'affichée dans le programme public (sans le contenu). id = code stable de la leçon. */
    public record LessonOutlineDto(String id, String title, LessonType type, String duration) {
    }

    /** sessionStartsAt : début de la séance en visio du module, si elle est planifiée. */
    public record ModuleOutlineDto(String code, String title, String duration, List<LessonOutlineDto> lessons,
                                   Instant sessionStartsAt, Integer sessionDurationMinutes) {
    }

    /** Fiche formation publique. */
    public record FormationDetailDto(Long id, FormationType type, String title, String category, String level,
                                     long price, String currency, boolean free, String duration, String imageUrl,
                                     String description, List<String> objectives, TrainerDto trainer,
                                     List<TestimonialDto> testimonials, List<ModuleOutlineDto> modules,
                                     int lessonsCount) {

        static FormationDetailDto from(Formation f, Map<String, ModuleSession> sessions) {
            TrainerDto trainer = f.getTrainerName() == null ? null
                    : new TrainerDto(f.getTrainerName(), f.getTrainerRole(), f.getTrainerBio(), f.getTrainerAvatarUrl());
            return new FormationDetailDto(f.getId(), f.getType(), f.getTitle(), f.getCategory(), f.getLevel(),
                    f.getPrice(), f.getCurrency(), f.isFree(), f.getDuration(), f.getImageUrl(), f.getDescription(),
                    List.copyOf(f.getObjectives()), trainer,
                    f.getTestimonials().stream().map(TestimonialDto::from).toList(),
                    f.getModules().stream().map(m -> {
                        ModuleSession s = sessions.get(m.getCode());
                        return new ModuleOutlineDto(m.getCode(), m.getTitle(), m.getDuration(),
                                m.getLessons().stream().map(l -> new LessonOutlineDto(l.getCode(), l.getTitle(),
                                        l.getType(), l.getDuration())).toList(),
                                s == null ? null : s.getStartsAt(), s == null ? null : s.getDurationMinutes());
                    }).toList(),
                    f.allLessons().size());
        }
    }

    /** Leçon complète, réservée aux apprenants ayant accès à la formation. */
    public record LessonContentDto(String id, String title, LessonType type, String duration, String content,
                                   String videoUrl) {
    }

    /** Module du cours : leçons, séance en visio (null si non planifiée) et documents PDF déposés par le professeur. */
    public record ModuleContentDto(String code, String title, String duration, List<LessonContentDto> lessons,
                                   SessionDto session, List<DocumentDto> documents) {
    }

    public record FormationContentDto(Long id, String title, String imageUrl, String description,
                                      List<ModuleContentDto> modules) {

        static FormationContentDto from(Formation f, List<ModuleLiveDto> live) {
            List<FormationModule> modules = f.getModules();
            return new FormationContentDto(f.getId(), f.getTitle(), f.getImageUrl(), f.getDescription(),
                    java.util.stream.IntStream.range(0, modules.size()).mapToObj(i -> {
                        FormationModule m = modules.get(i);
                        ModuleLiveDto l = live.get(i);
                        return new ModuleContentDto(m.getCode(), m.getTitle(), m.getDuration(),
                                m.getLessons().stream().map(x -> new LessonContentDto(x.getCode(), x.getTitle(),
                                        x.getType(), x.getDuration(), x.getContent(), x.getVideoUrl())).toList(),
                                l.session(), l.documents());
                    }).toList());
        }
    }

    // ───────────── Back-office ─────────────

    public record AdminFormationListItem(Long id, FormationType type, String title, String category, long price,
                                         String currency, boolean published, int modulesCount, int lessonsCount,
                                         long enrollments, List<String> teachers, Instant updatedAt) {
    }

    public record AdminLessonDto(String code, String title, LessonType type, String duration, String content,
                                 String videoUrl) {
    }

    public record AdminModuleDto(String code, String title, String duration, List<AdminLessonDto> lessons) {
    }

    /** Compte professeur (sélection dans l'éditeur, liste des professeurs assignés). */
    public record TeacherRef(Long id, String nomComplet, String email) {

        public static TeacherRef from(User u) {
            return new TeacherRef(u.getId(), u.getPrenom() + " " + u.getNom(), u.getEmail());
        }
    }

    /** Formation complète pour l'éditeur (même forme que {@link FormationRequest}, plus les métadonnées). */
    public record AdminFormationDto(Long id, FormationType type, String title, String category, String level,
                                    long price, String currency, String duration, String imageUrl, String description,
                                    List<String> objectives, String trainerName, String trainerRole, String trainerBio,
                                    String trainerAvatarUrl, List<TestimonialDto> testimonials,
                                    List<AdminModuleDto> modules, List<TeacherRef> teachers, boolean published,
                                    long enrollments, Instant createdAt, Instant updatedAt) {

        static AdminFormationDto from(Formation f, long enrollments) {
            return new AdminFormationDto(f.getId(), f.getType(), f.getTitle(), f.getCategory(), f.getLevel(),
                    f.getPrice(), f.getCurrency(), f.getDuration(), f.getImageUrl(), f.getDescription(),
                    List.copyOf(f.getObjectives()), f.getTrainerName(), f.getTrainerRole(), f.getTrainerBio(),
                    f.getTrainerAvatarUrl(), f.getTestimonials().stream().map(TestimonialDto::from).toList(),
                    f.getModules().stream().map(m -> new AdminModuleDto(m.getCode(), m.getTitle(), m.getDuration(),
                            m.getLessons().stream().map(l -> new AdminLessonDto(l.getCode(), l.getTitle(), l.getType(),
                                    l.getDuration(), l.getContent(), l.getVideoUrl())).toList())).toList(),
                    f.getTeachers().stream().map(TeacherRef::from).toList(),
                    f.isPublished(), enrollments, f.getCreatedAt(), f.getUpdatedAt());
        }
    }

    public record TestimonialRequest(
            @NotBlank(message = "Nom de l'auteur requis") @Size(max = 150, message = "Nom trop long") String name,
            @Min(value = 1, message = "Note entre 1 et 5") @Max(value = 5, message = "Note entre 1 et 5") int stars,
            @NotBlank(message = "Texte du témoignage requis") @Size(max = 2000, message = "Témoignage trop long") String text) {
    }

    /** code : identifiant d'une leçon existante à conserver (progression des apprenants) ; vide pour une nouvelle leçon. */
    public record LessonRequest(
            @Size(max = 50) String code,
            @NotBlank(message = "Titre de la leçon requis") @Size(max = 300, message = "Titre trop long") String title,
            @NotNull(message = "Type de leçon requis") LessonType type,
            @Size(max = 50, message = "Durée trop longue") String duration,
            @Size(max = 100_000, message = "Contenu trop long (100 000 caractères max)") String content,
            @Size(max = 1000, message = "Lien vidéo trop long") String videoUrl) {
    }

    /** code : identifiant d'un module existant à conserver (sa séance et ses PDF y sont rattachés) ; vide si nouveau. */
    public record ModuleRequest(
            @Size(max = 50) String code,
            @NotBlank(message = "Titre du module requis") @Size(max = 300, message = "Titre trop long") String title,
            @Size(max = 50, message = "Durée trop longue") String duration,
            @NotNull @Size(max = 100, message = "100 leçons maximum par module") List<@Valid @NotNull LessonRequest> lessons) {
    }

    /** Création / modification complète d'une formation depuis l'éditeur du back-office. */
    public record FormationRequest(
            @NotNull(message = "Type requis") FormationType type,
            @NotBlank(message = "Titre requis") @Size(max = 200, message = "Titre trop long (200 caractères max)") String title,
            @Size(max = 50, message = "Catégorie trop longue") String category,
            @Size(max = 50, message = "Niveau trop long") String level,
            @PositiveOrZero(message = "Le prix ne peut pas être négatif")
            @Max(value = 100_000_000, message = "Prix trop élevé") long price,
            @Size(max = 50, message = "Durée trop longue") String duration,
            @Size(max = 1000, message = "Lien de l'image trop long") String imageUrl,
            @Size(max = 20_000, message = "Description trop longue") String description,
            @Size(max = 30, message = "30 objectifs maximum")
            List<@NotBlank(message = "Objectif vide") @Size(max = 500, message = "Objectif trop long") String> objectives,
            @Size(max = 150, message = "Nom du formateur trop long") String trainerName,
            @Size(max = 500, message = "Rôle du formateur trop long") String trainerRole,
            @Size(max = 5000, message = "Biographie trop longue") String trainerBio,
            @Size(max = 1000, message = "Lien de la photo trop long") String trainerAvatarUrl,
            @Size(max = 50, message = "50 témoignages maximum") List<@Valid @NotNull TestimonialRequest> testimonials,
            @Size(max = 50, message = "50 modules maximum") List<@Valid @NotNull ModuleRequest> modules,
            @Size(max = 20, message = "20 professeurs maximum") List<@NotNull Long> teacherIds,
            boolean published) {
    }

    public record PublishRequest(boolean published) {
    }
}
