package gallework_backend.payment.dto;

import java.time.Instant;

import gallework_backend.payment.Payment;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** DTO du module paiement. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(@NotNull(message = "Formation requise") @Positive Long formationId) {
    }

    /** Paiement hors plateforme : l'apprenant déclare avoir payé ; l'admin validera. */
    public record DeclarePaymentRequest(
            @NotNull(message = "Formation requise") @Positive Long formationId,
            @NotBlank(message = "Moyen de paiement requis") String method,
            @Size(max = 100, message = "Référence trop longue") String externalReference,
            @AssertTrue(message = "Vous devez confirmer avoir payé") boolean confirmed) {
    }

    public record CheckoutResponse(String reference, long amount, String currency, String checkoutUrl) {
    }

    public record PaymentDto(String reference, Long formationId, String formationTitle, long amount, String currency,
                             String status, String provider, String method, String externalReference,
                             String adminNote, Instant createdAt, Instant paidAt) {

        public static PaymentDto from(Payment p, String formationTitle) {
            return new PaymentDto(p.getReference(), p.getFormationId(), formationTitle, p.getAmount(), p.getCurrency(),
                    p.getStatus().name(), p.getProvider(), p.getMethod(), p.getExternalReference(),
                    p.getAdminNote(), p.getCreatedAt(), p.getPaidAt());
        }
    }

    /**
     * Accès d'un utilisateur à une formation.
     * request : dernière demande de paiement (en attente ou refusée), null sinon.
     */
    public record AccessDto(Long formationId, long price, String currency, boolean free, boolean paid,
                            boolean canAccess, String onlinePayment, PaymentDto request) {
    }

    /** Simulation uniquement : issue choisie sur la page de paiement simulée. */
    public record SimulationConfirmRequest(@NotBlank String method, boolean success) {
    }

    /** Admin : refus d'une demande. */
    public record RejectRequest(@Size(max = 500, message = "Motif trop long") String note) {
    }
}
