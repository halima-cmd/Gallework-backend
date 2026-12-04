package gallework_backend.classroom;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import gallework_backend.classroom.ClassroomDtos.DocumentDto;
import gallework_backend.classroom.ClassroomDtos.JoinDto;
import gallework_backend.classroom.ClassroomDtos.ModuleLiveDto;
import gallework_backend.classroom.ClassroomDtos.ScheduleRequest;
import gallework_backend.classroom.ClassroomDtos.TeacherFormationDto;
import gallework_backend.classroom.ClassroomDtos.TeacherFormationItem;
import gallework_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Espace professeur (ROLE_PROFESSEUR ou ROLE_ADMIN, cf. SecurityConfig) : séances en visio et PDF. */
@RestController
@RequestMapping("/api/teacher")
@RequiredArgsConstructor
public class TeacherController {

    private final ClassroomService classroomService;

    @GetMapping("/formations")
    public List<TeacherFormationItem> formations(@AuthenticationPrincipal User user) {
        return classroomService.teacherFormations(user);
    }

    @GetMapping("/formations/{id}")
    public TeacherFormationDto formation(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return classroomService.teacherFormation(user, id);
    }

    @PutMapping("/formations/{id}/modules/{code}/session")
    public ModuleLiveDto schedule(@AuthenticationPrincipal User user, @PathVariable Long id, @PathVariable String code,
                                  @Valid @RequestBody ScheduleRequest request) {
        return classroomService.schedule(user, id, code, request);
    }

    @DeleteMapping("/formations/{id}/modules/{code}/session")
    public ModuleLiveDto unschedule(@AuthenticationPrincipal User user, @PathVariable Long id, @PathVariable String code) {
        return classroomService.unschedule(user, id, code);
    }

    @PostMapping("/formations/{id}/modules/{code}/join")
    public JoinDto join(@AuthenticationPrincipal User user, @PathVariable Long id, @PathVariable String code) {
        return classroomService.teacherJoin(user, id, code);
    }

    @PostMapping(path = "/formations/{id}/modules/{code}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDto upload(@AuthenticationPrincipal User user, @PathVariable Long id, @PathVariable String code,
                              @RequestPart("file") MultipartFile file,
                              @RequestParam(value = "title", required = false) String title) {
        return classroomService.upload(user, id, code, file, title);
    }

    @DeleteMapping("/documents/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDocument(@AuthenticationPrincipal User user, @PathVariable Long documentId) {
        classroomService.deleteDocument(user, documentId);
    }
}
