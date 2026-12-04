package gallework_backend.formation;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.formation.FormationDtos.FormationContentDto;
import gallework_backend.formation.FormationDtos.FormationDetailDto;
import gallework_backend.formation.FormationDtos.FormationSummaryDto;
import gallework_backend.user.User;
import lombok.RequiredArgsConstructor;

/** Catalogue public (GET /api/formations/**, sans connexion) et contenu des leçons (JWT + accès). */
@RestController
@RequiredArgsConstructor
public class FormationController {

    private final FormationService formationService;

    @GetMapping("/api/formations")
    public List<FormationSummaryDto> list() {
        return formationService.publishedFormations();
    }

    @GetMapping("/api/formations/{id}")
    public FormationDetailDto get(@PathVariable Long id) {
        return formationService.publishedFormation(id);
    }

    @GetMapping("/api/me/formations/{id}/content")
    public FormationContentDto content(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return formationService.content(user, id);
    }
}
