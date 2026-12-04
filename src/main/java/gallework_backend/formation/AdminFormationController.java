package gallework_backend.formation;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.formation.FormationDtos.AdminFormationDto;
import gallework_backend.formation.FormationDtos.AdminFormationListItem;
import gallework_backend.formation.FormationDtos.FormationRequest;
import gallework_backend.formation.FormationDtos.PublishRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Gestion des formations dans le back-office (ROLE_ADMIN, cf. SecurityConfig). */
@RestController
@RequestMapping("/api/admin/formations")
@RequiredArgsConstructor
public class AdminFormationController {

    private final FormationService formationService;

    @GetMapping
    public List<AdminFormationListItem> list() {
        return formationService.adminList();
    }

    @GetMapping("/{id}")
    public AdminFormationDto get(@PathVariable Long id) {
        return formationService.adminGet(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminFormationDto create(@Valid @RequestBody FormationRequest request) {
        return formationService.create(request);
    }

    @PutMapping("/{id}")
    public AdminFormationDto update(@PathVariable Long id, @Valid @RequestBody FormationRequest request) {
        return formationService.update(id, request);
    }

    @PatchMapping("/{id}/published")
    public AdminFormationDto publish(@PathVariable Long id, @RequestBody PublishRequest request) {
        return formationService.setPublished(id, request.published());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        formationService.delete(id);
    }
}
