package gallework_backend.payment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.catalog.FormationCatalog;
import gallework_backend.payment.dto.PaymentDtos.AccessDto;
import gallework_backend.payment.dto.PaymentDtos.CheckoutResponse;
import gallework_backend.payment.dto.PaymentDtos.DeclarePaymentRequest;
import gallework_backend.payment.dto.PaymentDtos.PaymentDto;
import gallework_backend.payment.provider.PaymentProvider;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

@Service
public class PaymentService {

    static final Set<String> SIMULATION_METHODS = Set.of("WAVE", "ORANGE_MONEY", "FREE_MONEY", "CARTE");
    /** Moyens acceptés pour un paiement hors plateforme. */
    static final Set<String> MANUAL_METHODS = Set.of("WAVE", "ORANGE_MONEY", "FREE_MONEY", "VIREMENT", "ESPECES", "AUTRE");
    static final String MANUAL = "MANUAL";

    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final FormationCatalog catalog;
    /** Absent quand le paiement en ligne est désactivé (app.payment.provider=manual). */
    private final Optional<PaymentProvider> provider;
    private final ApplicationEventPublisher events;

    public PaymentService(PaymentRepository paymentRepository, UserRepository userRepository, FormationCatalog catalog,
                          Optional<PaymentProvider> provider, ApplicationEventPublisher events) {
        this.paymentRepository = paymentRepository;
        this.userRepository = userRepository;
        this.catalog = catalog;
        this.provider = provider;
        this.events = events;
    }

    /** Gratuite, ou payée (paiement confirmé / validé). */
    @Transactional(readOnly = true)
    public boolean hasAccess(Long userId, CatalogFormation formation) {
        return formation.isFree()
                || paymentRepository.existsByUserIdAndFormationIdAndStatus(userId, formation.id(), PaymentStatus.PAID);
    }

    /** Lève 402 si la formation est payante et non payée. */
    public void requireAccess(Long userId, CatalogFormation formation) {
        if (!hasAccess(userId, formation)) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Cette formation est payante : votre paiement doit être validé pour y accéder.");
        }
    }

    @Transactional(readOnly = true)
    public AccessDto access(User user, Long formationId) {
        CatalogFormation f = catalog.get(formationId);
        boolean paid = !f.isFree()
                && paymentRepository.existsByUserIdAndFormationIdAndStatus(user.getId(), f.id(), PaymentStatus.PAID);
        // Dernière demande, utile tant qu'elle est en attente ou qu'elle a été refusée
        PaymentDto request = paid || f.isFree() ? null
                : paymentRepository.findTopByUserIdAndFormationIdOrderByCreatedAtDesc(user.getId(), f.id())
                        .filter(p -> p.getStatus() == PaymentStatus.PENDING || p.getStatus() == PaymentStatus.FAILED)
                        .map(this::toDto).orElse(null);
        return new AccessDto(f.id(), f.price(), f.currency(), f.isFree(), paid, f.isFree() || paid,
                provider.map(PaymentProvider::code).orElse(null), request);
    }

    /**
     * Paiement hors plateforme : l'apprenant déclare avoir payé.
     * La demande reste en attente (PENDING) jusqu'à la validation par un admin.
     */
    @Transactional
    public PaymentDto declare(User user, DeclarePaymentRequest req) {
        CatalogFormation f = catalog.getPublished(req.formationId());
        if (f.isFree()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette formation est gratuite.");
        }
        if (!MANUAL_METHODS.contains(req.method())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Moyen de paiement inconnu.");
        }
        if (paymentRepository.existsByUserIdAndFormationIdAndStatus(user.getId(), f.id(), PaymentStatus.PAID)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Votre accès à cette formation est déjà validé.");
        }
        if (paymentRepository.existsByUserIdAndFormationIdAndStatus(user.getId(), f.id(), PaymentStatus.PENDING)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une demande est déjà en attente de validation.");
        }

        Payment p = newPayment(user, f, MANUAL);
        p.setMethod(req.method());
        p.setExternalReference(StringUtils.hasText(req.externalReference()) ? req.externalReference().trim() : null);
        paymentRepository.save(p);
        return toDto(p);
    }

    /** Paiement en ligne (prestataire). Indisponible tant qu'aucun prestataire n'est configuré. */
    @Transactional
    public CheckoutResponse createPayment(User user, Long formationId) {
        PaymentProvider online = provider.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Le paiement en ligne n'est pas disponible pour le moment."));
        CatalogFormation f = catalog.getPublished(formationId);
        if (f.isFree()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cette formation est gratuite.");
        }
        if (paymentRepository.existsByUserIdAndFormationIdAndStatus(user.getId(), f.id(), PaymentStatus.PAID)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vous avez déjà payé cette formation.");
        }
        // Une seule tentative en attente à la fois : les précédentes sont abandonnées.
        paymentRepository.findByUserIdAndFormationIdAndStatus(user.getId(), f.id(), PaymentStatus.PENDING)
                .forEach(p -> p.setStatus(PaymentStatus.CANCELLED));

        Payment p = newPayment(user, f, online.code());
        paymentRepository.save(p);
        return new CheckoutResponse(p.getReference(), p.getAmount(), p.getCurrency(), online.createCheckout(p, f));
    }

    @Transactional(readOnly = true)
    public PaymentDto myPayment(User user, String reference) {
        Payment p = paymentRepository.findByReferenceAndUserId(reference, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable."));
        return toDto(p);
    }

    @Transactional(readOnly = true)
    public List<PaymentDto> myPayments(User user) {
        return paymentRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream().map(this::toDto).toList();
    }

    /** Confirmation d'un prestataire en ligne. Idempotent : un paiement déjà traité ne change plus. */
    @Transactional
    public PaymentDto confirm(Payment p, boolean success, String method) {
        if (p.getStatus() == PaymentStatus.PENDING) {
            p.setMethod(method);
            if (success) {
                p.setStatus(PaymentStatus.PAID);
                p.setPaidAt(Instant.now());
            } else {
                p.setStatus(PaymentStatus.FAILED);
            }
        }
        return toDto(p);
    }

    /** Simulation : seul le propriétaire du paiement peut le confirmer depuis la page simulée. */
    @Transactional
    public PaymentDto confirmSimulation(User user, String reference, boolean success, String method) {
        if (!SIMULATION_METHODS.contains(method)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Moyen de paiement inconnu.");
        }
        Payment p = paymentRepository.findByReferenceAndUserId(reference, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable."));
        if (p.getStatus() != PaymentStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ce paiement a déjà été traité.");
        }
        return confirm(p, success, method);
    }

    // ───────────── Admin ─────────────

    /** Admin : valide une demande en attente -> l'apprenant accède au cours. */
    @Transactional
    public PaymentDto validate(User admin, String reference) {
        Payment p = pendingForReview(reference);
        p.setStatus(PaymentStatus.PAID);
        p.setPaidAt(Instant.now());
        p.setAdminNote(null);
        markReviewed(p, admin);
        events.publishEvent(new PaymentReviewedEvent(p.getUser().getEmail(), p.getUser().getPrenom(),
                titleOf(p), true, null));
        return toDto(p);
    }

    /** Admin : refuse une demande en attente (avec un motif facultatif). */
    @Transactional
    public PaymentDto reject(User admin, String reference, String note) {
        Payment p = pendingForReview(reference);
        p.setStatus(PaymentStatus.FAILED);
        p.setAdminNote(StringUtils.hasText(note) ? note.trim() : null);
        markReviewed(p, admin);
        events.publishEvent(new PaymentReviewedEvent(p.getUser().getEmail(), p.getUser().getPrenom(),
                titleOf(p), false, p.getAdminNote()));
        return toDto(p);
    }

    private Payment pendingForReview(String reference) {
        Payment p = paymentRepository.findByReference(reference)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paiement introuvable."));
        if (p.getStatus() != PaymentStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette demande a déjà été traitée.");
        }
        return p;
    }

    private static void markReviewed(Payment p, User admin) {
        p.setReviewedBy(admin.getEmail());
        p.setReviewedAt(Instant.now());
    }

    private Payment newPayment(User user, CatalogFormation f, String providerCode) {
        Payment p = new Payment();
        p.setReference("PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        p.setUser(userRepository.getReferenceById(user.getId()));
        p.setFormationId(f.id());
        p.setAmount(f.price()); // montant du catalogue du back, jamais du client
        p.setCurrency(f.currency());
        p.setProvider(providerCode);
        return p;
    }

    String titleOf(Payment p) {
        return catalog.title(p.getFormationId());
    }

    PaymentDto toDto(Payment p) {
        return PaymentDto.from(p, titleOf(p));
    }
}
