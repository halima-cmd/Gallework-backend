package gallework_backend.classroom;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ModuleDocumentRepository extends JpaRepository<ModuleDocument, Long> {

    List<ModuleDocument> findByFormationIdOrderByUploadedAtAsc(Long formationId);

    List<ModuleDocument> findByFormationIdInOrderByUploadedAtAsc(Collection<Long> formationIds);
}
