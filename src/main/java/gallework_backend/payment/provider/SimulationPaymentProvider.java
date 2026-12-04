package gallework_backend.payment.provider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import gallework_backend.catalog.CatalogFormation;
import gallework_backend.payment.Payment;

/**
 * Prestataire simulé (développement) : la "page de paiement" est une page du front
 * qui confirme ou refuse le paiement via /api/payments/simulation/{reference}/confirm.
 * Aucun argent n'est débité. Actif quand app.payment.provider=simulation.
 */
@Component
@ConditionalOnProperty(name = "app.payment.provider", havingValue = "simulation")
public class SimulationPaymentProvider implements PaymentProvider {

    private final String frontUrl;

    public SimulationPaymentProvider(@Value("${app.front-url}") String frontUrl) {
        this.frontUrl = frontUrl.replaceAll("/+$", "");
    }

    @Override
    public String code() {
        return "SIMULATION";
    }

    @Override
    public String createCheckout(Payment payment, CatalogFormation formation) {
        return frontUrl + "/paiement/simulation/" + payment.getReference();
    }
}
