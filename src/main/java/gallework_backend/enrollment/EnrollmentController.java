package gallework_backend.enrollment;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import gallework_backend.enrollment.dto.EnrollRequest;
import gallework_backend.enrollment.dto.EnrollmentDto;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Formations suivies par l'utilisateur connecté (JWT requis). */
@RestController
@RequestMapping("/api/me/enrollments")
@RequiredArgsConstructor
public class EnrollmentController {

    private final EnrollmentService enrollmentService;

    @GetMapping
    public List<EnrollmentDto> list(@AuthenticationPrincipal User user) {
        return enrollmentService.myEnrollments(user);
    }

    @PostMapping
    public EnrollmentDto enroll(@AuthenticationPrincipal User user, @Valid @RequestBody EnrollRequest request) {
        return enrollmentService.enroll(user, request);
    }

    @PutMapping("/{formationId}/lessons/{lessonId}")
    public EnrollmentDto completeLesson(@AuthenticationPrincipal User user,
                                        @PathVariable Long formationId, @PathVariable String lessonId) {
        return enrollmentService.completeLesson(user, formationId, lessonId);
    }
}
