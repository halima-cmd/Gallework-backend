package gallework_backend.formation;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FormationRepository extends JpaRepository<Formation, Long> {

    List<Formation> findByPublishedTrueOrderByIdAsc();

    List<Formation> findAllByOrderByIdAsc();

    List<Formation> findByTeachersIdOrderByIdAsc(Long teacherId);

    @Query("select coalesce(max(f.id), 0) from Formation f")
    long maxId();

    @Query("select f.title from Formation f where f.id = :id")
    Optional<String> findTitleById(@Param("id") Long id);
}
