package gallework_backend.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.payment.dto.PaymentDtos.PaymentDto;
import gallework_backend.payment.dto.PaymentDtos.SimulationConfirmRequest;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Remplace le webhook d'un vrai prestataire pendant le développement.
 * N'existe que si app.payment.provider=simulation : en production avec un vrai prestataire,
 * cette route n'est pas enregistrée du tout (404).
 */
@RestController
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "simulation")
@RequiredArgsConstructor
public class SimulationPaymentController {

    private final PaymentService paymentService;

    @PostMapping("/api/payments/simulation/{reference}/confirm")
    public PaymentDto confirm(@AuthenticationPrincipal User user, @PathVariable String reference,
                              @Valid @RequestBody SimulationConfirmRequest request) {
        return paymentService.confirmSimulation(user, reference, request.success(), request.method());
    }
}
