package gallework_backend.classroom;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.classroom.ClassroomDtos.JoinDto;
import gallework_backend.classroom.ClassroomDtos.MyDocumentDto;
import gallework_backend.classroom.ClassroomDtos.MySessionDto;
import gallework_backend.user.User;
import lombok.RequiredArgsConstructor;

/** Côté apprenant (JWT requis) : rejoindre une séance, ses prochaines séances, ses documents PDF. */
@RestController
@RequiredArgsConstructor
public class ClassroomController {

    private final ClassroomService classroomService;

    @PostMapping("/api/me/formations/{id}/modules/{code}/join")
    public JoinDto join(@AuthenticationPrincipal User user, @PathVariable Long id, @PathVariable String code) {
        return classroomService.learnerJoin(user, id, code);
    }

    @GetMapping("/api/me/sessions")
    public List<MySessionDto> sessions(@AuthenticationPrincipal User user) {
        return classroomService.mySessions(user);
    }

    @GetMapping("/api/me/documents")
    public List<MyDocumentDto> documents(@AuthenticationPrincipal User user) {
        return classroomService.myDocuments(user);
    }

    /** Le PDF, affiché dans le navigateur (inline). */
    @GetMapping("/api/me/documents/{documentId}/file")
    public ResponseEntity<Resource> file(@AuthenticationPrincipal User user, @PathVariable Long documentId) {
        ClassroomService.DocumentFile f = classroomService.documentFile(user, documentId);
        String filename = f.document().getTitle().replaceAll("[\"\\r\\n]", "") + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(f.document().getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(filename, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(f.resource());
    }
}
