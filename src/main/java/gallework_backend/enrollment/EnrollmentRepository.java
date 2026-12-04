package gallework_backend.enrollment;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EnrollmentRepository extends JpaRepository<Enrollment, Long> {

    List<Enrollment> findByUserIdOrderByLastActivityAtDesc(Long userId);

    Optional<Enrollment> findByUserIdAndFormationId(Long userId, Long formationId);

    boolean existsByCertificateCode(String certificateCode);

    long countByUserId(Long userId);

    long countByCompletedAtIsNotNull();

    long countByFormationId(Long formationId);

    List<Enrollment> findByFormationId(Long formationId);

    boolean existsByFormationId(Long formationId);

    /** [formationId, nombre de suivis] */
    @Query("select e.formationId, count(e) from Enrollment e group by e.formationId")
    List<Object[]> countGroupedByFormation();
}
