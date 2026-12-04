package gallework_backend.payment;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.payment.dto.PaymentDtos.AccessDto;
import gallework_backend.payment.dto.PaymentDtos.CheckoutResponse;
import gallework_backend.payment.dto.PaymentDtos.CreatePaymentRequest;
import gallework_backend.payment.dto.PaymentDtos.DeclarePaymentRequest;
import gallework_backend.payment.dto.PaymentDtos.PaymentDto;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Paiements et droits d'accès de l'utilisateur connecté (JWT requis). */
@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping("/api/me/formations/{formationId}/access")
    public AccessDto access(@AuthenticationPrincipal User user, @PathVariable Long formationId) {
        return paymentService.access(user, formationId);
    }

    /** Paiement hors plateforme : "j'ai déjà payé", en attente de validation par l'admin. */
    @PostMapping("/api/me/payments/declare")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentDto declare(@AuthenticationPrincipal User user, @Valid @RequestBody DeclarePaymentRequest request) {
        return paymentService.declare(user, request);
    }

    /** Paiement en ligne (501 tant qu'aucun prestataire n'est configuré). */
    @PostMapping("/api/me/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckoutResponse create(@AuthenticationPrincipal User user, @Valid @RequestBody CreatePaymentRequest request) {
        return paymentService.createPayment(user, request.formationId());
    }

    @GetMapping("/api/me/payments")
    public List<PaymentDto> list(@AuthenticationPrincipal User user) {
        return paymentService.myPayments(user);
    }

    @GetMapping("/api/me/payments/{reference}")
    public PaymentDto get(@AuthenticationPrincipal User user, @PathVariable String reference) {
        return paymentService.myPayment(user, reference);
    }
}
