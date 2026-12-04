package gallework_backend.catalog;

import java.util.List;

import gallework_backend.formation.Formation;
import gallework_backend.formation.Lesson;

/** Vue minimale d'une formation pour le paiement et le suivi : prix, codes des leçons, publication. */
public record CatalogFormation(Long id, String title, long price, String currency, List<String> lessonIds,
                               boolean published) {

    public static CatalogFormation of(Formation f) {
        return new CatalogFormation(f.getId(), f.getTitle(), f.getPrice(), f.getCurrency(),
                f.allLessons().stream().map(Lesson::getCode).toList(), f.isPublished());
    }

    public boolean isFree() {
        return price <= 0;
    }

    public int totalLessons() {
        return lessonIds.size();
    }
}
