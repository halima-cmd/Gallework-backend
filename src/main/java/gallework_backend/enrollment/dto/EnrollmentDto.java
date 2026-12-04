package gallework_backend.enrollment.dto;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import gallework_backend.enrollment.Enrollment;
import gallework_backend.formation.Formation;
import gallework_backend.formation.Lesson;

/**
 * status : EN_COURS ou TERMINEE.
 * progress : pourcentage entier (0-100), calculé sur les leçons actuelles de la formation.
 * formation : résumé pour l'affichage ; nextLesson : première leçon non terminée (null si aucune).
 */
public record EnrollmentDto(Long formationId, String status, int totalLessons, int completedCount,
                            int progress, List<String> completedLessons, Instant enrolledAt,
                            Instant lastActivityAt, Instant completedAt, String certificateCode,
                            FormationRef formation, NextLesson nextLesson) {

    public record FormationRef(Long id, String title, String imageUrl, String category, String level,
                               String duration, boolean published) {
    }

    public record NextLesson(String id, String title, String moduleTitle) {
    }

    public static EnrollmentDto from(Enrollment e, Formation f) {
        Set<String> completed = e.getCompletedLessons();
        List<String> done = f.allLessons().stream().map(Lesson::getCode).filter(completed::contains).sorted().toList();
        int total = f.allLessons().size();
        int progress = e.isCompleted() ? 100 : total == 0 ? 0 : (int) Math.floor(done.size() * 100.0 / total);
        NextLesson next = f.getModules().stream()
                .flatMap(m -> m.getLessons().stream()
                        .filter(l -> !completed.contains(l.getCode()))
                        .map(l -> new NextLesson(l.getCode(), l.getTitle(), m.getTitle())))
                .findFirst().orElse(null);
        return new EnrollmentDto(e.getFormationId(), e.isCompleted() ? "TERMINEE" : "EN_COURS",
                total, done.size(), progress, done, e.getEnrolledAt(), e.getLastActivityAt(), e.getCompletedAt(),
                e.getCertificateCode(),
                new FormationRef(f.getId(), f.getTitle(), f.getImageUrl(), f.getCategory(), f.getLevel(),
                        f.getDuration(), f.isPublished()),
                next);
    }
}
