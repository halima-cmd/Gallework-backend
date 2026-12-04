package gallework_backend.catalog;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.formation.FormationRepository;
import lombok.RequiredArgsConstructor;

/** Accès aux formations (table formations) pour les modules paiement et suivi. Le back fait foi pour le prix. */
@Component
@RequiredArgsConstructor
public class FormationCatalog {

    private final FormationRepository formationRepository;

    @Transactional(readOnly = true)
    public Optional<CatalogFormation> find(Long id) {
        return formationRepository.findById(id).map(CatalogFormation::of);
    }

    /** Formation existante (publiée ou non), sinon 404. */
    @Transactional(readOnly = true)
    public CatalogFormation get(Long id) {
        return find(id).orElseThrow(FormationCatalog::notFound);
    }

    /** Formation visible au catalogue, sinon 404 (nouvelle inscription, nouvelle demande de paiement). */
    @Transactional(readOnly = true)
    public CatalogFormation getPublished(Long id) {
        return find(id).filter(CatalogFormation::published).orElseThrow(FormationCatalog::notFound);
    }

    @Transactional(readOnly = true)
    public String title(Long id) {
        return formationRepository.findTitleById(id).orElse("Formation #" + id);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Formation introuvable.");
    }
}
