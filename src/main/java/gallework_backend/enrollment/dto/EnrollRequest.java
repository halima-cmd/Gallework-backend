package gallework_backend.enrollment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Le nombre de leçons vient du catalogue du back, plus du client. */
public record EnrollRequest(@NotNull(message = "Formation requise") @Positive Long formationId) {
}
