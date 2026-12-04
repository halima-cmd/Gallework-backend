package gallework_backend.payment;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    boolean existsByUserIdAndFormationIdAndStatus(Long userId, Long formationId, PaymentStatus status);

    List<Payment> findByUserIdAndFormationIdAndStatus(Long userId, Long formationId, PaymentStatus status);

    List<Payment> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Payment> findByReferenceAndUserId(String reference, Long userId);

    Optional<Payment> findByReference(String reference);

    Optional<Payment> findTopByUserIdAndFormationIdOrderByCreatedAtDesc(Long userId, Long formationId);

    List<Payment> findByStatusOrderByCreatedAtAsc(PaymentStatus status);

    List<Payment> findByStatusOrderByReviewedAtDesc(PaymentStatus status);

    long countByStatus(PaymentStatus status);

    boolean existsByFormationId(Long formationId);

    List<Payment> findByFormationIdAndStatus(Long formationId, PaymentStatus status);

    @Query("select distinct p.formationId from Payment p where p.user.id = :userId and p.status = gallework_backend.payment.PaymentStatus.PAID")
    List<Long> findPaidFormationIds(@org.springframework.data.repository.query.Param("userId") Long userId);

    long countByUserIdAndStatus(Long userId, PaymentStatus status);

    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.status = gallework_backend.payment.PaymentStatus.PAID")
    long sumPaidAmount();
}
