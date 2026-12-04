package gallework_backend.payment;

import java.time.Instant;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import gallework_backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Paiement d'une formation par un utilisateur. */
@Entity
@Table(name = "payments", indexes = @Index(columnList = "user_id, formation_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Référence publique, transmise au prestataire et utilisée dans les URL. */
    @Column(nullable = false, unique = true, length = 40)
    private String reference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(name = "formation_id", nullable = false)
    private Long formationId;

    /** Montant figé au moment de la création, en unités de la devise (XOF n'a pas de centimes). */
    @Column(nullable = false)
    private long amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status = PaymentStatus.PENDING;

    /** Prestataire utilisé (SIMULATION, PAYDUNYA, CINETPAY…). */
    @Column(nullable = false, length = 20)
    private String provider;

    /** Moyen de paiement choisi chez le prestataire (WAVE, ORANGE_MONEY, CARTE…), connu après paiement. */
    @Column(length = 30)
    private String method;

    /** Paiement hors plateforme : référence de transaction déclarée par l'apprenant (ex. ID Wave). */
    @Column(length = 100)
    private String externalReference;

    /** Motif saisi par l'admin en cas de refus. */
    @Column(length = 500)
    private String adminNote;

    /** Email de l'admin qui a validé / refusé, et quand. */
    @Column(length = 255)
    private String reviewedBy;

    private Instant reviewedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant paidAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
