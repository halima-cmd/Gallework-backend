package gallework_backend.classroom;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ModuleSessionRepository extends JpaRepository<ModuleSession, Long> {

    List<ModuleSession> findByFormationId(Long formationId);

    List<ModuleSession> findByFormationIdIn(Collection<Long> formationIds);

    Optional<ModuleSession> findByFormationIdAndModuleCode(Long formationId, String moduleCode);

    boolean existsByRoomName(String roomName);

    /** Séances qui commencent dans l'intervalle ]from, to]. */
    List<ModuleSession> findByStartsAtAfterAndStartsAtLessThanEqual(Instant from, Instant to);

    void deleteByFormationId(Long formationId);
}
