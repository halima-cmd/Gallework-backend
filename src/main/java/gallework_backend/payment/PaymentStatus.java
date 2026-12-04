package gallework_backend.payment;

public enum PaymentStatus {
    /** En attente : confirmation du prestataire, ou validation par l'admin (paiement hors plateforme). */
    PENDING,
    /** Confirmé par le prestataire : donne accès à la formation. */
    PAID,
    /** Refusé (prestataire ou admin). */
    FAILED,
    /** Abandonné (remplacé par une nouvelle tentative). */
    CANCELLED
}
