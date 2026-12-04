package gallework_backend.payment.provider;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.payment.Payment;

/**
 * Prestataire de paiement (simulation aujourd'hui ; PayDunya, CinetPay, Wave… demain).
 * Un vrai prestataire crée une session de paiement chez lui et renvoie l'URL de sa page de paiement ;
 * il confirme ensuite le paiement au back par une notification serveur (webhook).
 */
public interface PaymentProvider {

    /** Code enregistré sur le paiement (ex. "SIMULATION"). */
    String code();

    /** Crée la session de paiement et renvoie l'URL vers laquelle rediriger l'utilisateur. */
    String createCheckout(Payment payment, CatalogFormation formation);
}
