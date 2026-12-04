package gallework_backend.payment;

/** Publié quand un admin valide ou refuse une demande de paiement (email à l'apprenant). */
public record PaymentReviewedEvent(String email, String prenom, String formationTitle, boolean validated, String note) {
}
