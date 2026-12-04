package gallework_backend.classroom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.formation.FormationRepository;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.security.JwtService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

/** Professeurs, séances en visio (Jitsi) et documents PDF des modules. */
@SpringBootTest
@AutoConfigureMockMvc
class ClassroomTests {

    private static final byte[] PDF = "%PDF-1.4\n1 0 obj << >> endobj\ntrailer << >>\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private FormationRepository formationRepository;
    @Autowired private ModuleSessionRepository sessionRepository;
    @Autowired private ModuleDocumentRepository documentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private String admin;
    private String teacher;
    private Long teacherId;
    private String otherTeacher;
    private Long otherTeacherId;
    private String learner;

    private User user(String prenom, String email, Role role) {
        User u = new User();
        u.setPrenom(prenom);
        u.setNom("Test");
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("secret123"));
        u.setRole(role);
        return userRepository.save(u);
    }

    private void clean() {
        paymentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        sessionRepository.deleteAll();
        documentRepository.deleteAll();
        formationRepository.findAll().stream().filter(f -> f.getId() > 104).forEach(formationRepository::delete);
        userRepository.deleteAll();
    }

    @BeforeEach
    void setUp() {
        clean();
        admin = jwtService.generateToken(user("Admin", "admin@example.com", Role.ROLE_ADMIN));
        User t = user("Ibrahima", "prof@example.com", Role.ROLE_PROFESSEUR);
        teacher = jwtService.generateToken(t);
        teacherId = t.getId();
        User o = user("Awa", "prof2@example.com", Role.ROLE_PROFESSEUR);
        otherTeacher = jwtService.generateToken(o);
        otherTeacherId = o.getId();
        learner = jwtService.generateToken(user("Moussa", "moussa@example.com", Role.ROLE_USER));
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder req, Object body) throws Exception {
        return mockMvc.perform(as(token, req).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode json(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private Map<String, Object> formation(long price, List<Long> teacherIds, List<Map<String, Object>> modules) {
        Map<String, Object> f = new HashMap<>();
        f.put("type", "METIER");
        f.put("title", "Coaching en direct");
        f.put("price", price);
        f.put("modules", modules);
        f.put("teacherIds", teacherIds);
        f.put("published", true);
        return f;
    }

    private static Map<String, Object> module(String code, String title) {
        Map<String, Object> m = new HashMap<>();
        m.put("code", code);
        m.put("title", title);
        m.put("lessons", List.of(Map.of("title", "Leçon de " + title, "type", "TEXTE")));
        return m;
    }

    /** Formation créée par l'admin, assignée au professeur ; renvoie la réponse (id, codes des modules). */
    private JsonNode createFormation(long price) throws Exception {
        return json(send(admin, post("/api/admin/formations"),
                formation(price, List.of(teacherId), List.of(module(null, "Module A"), module(null, "Module B"))))
                .andExpect(status().isCreated()));
    }

    private ResultActions schedule(String token, long id, String code, Instant startsAt, int minutes) throws Exception {
        return send(token, put("/api/teacher/formations/" + id + "/modules/" + code + "/session"),
                Map.of("startsAt", startsAt.toString(), "durationMinutes", minutes));
    }

    @Test
    void adminManagesTeacherAccounts() throws Exception {
        long moussaId = userRepository.findByEmail("moussa@example.com").orElseThrow().getId();
        send(admin, patch("/api/admin/users/" + moussaId + "/role"), Map.of("role", "ROLE_PROFESSEUR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ROLE_PROFESSEUR"));
        mockMvc.perform(as(admin, get("/api/admin/teachers")))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].email", Matchers.hasItem("moussa@example.com")));
        send(admin, patch("/api/admin/users/" + moussaId + "/role"), Map.of("role", "ROLE_ADMIN"))
                .andExpect(status().isBadRequest());
        send(learner, patch("/api/admin/users/" + moussaId + "/role"), Map.of("role", "ROLE_USER"))
                .andExpect(status().isForbidden());

        // Un apprenant ne peut pas être assigné comme professeur
        long learnerId = userRepository.findByEmail("admin@example.com").orElseThrow().getId();
        send(admin, post("/api/admin/formations"), formation(0, List.of(learnerId), List.of(module(null, "A"))))
                .andExpect(status().isBadRequest());

        // Professeur repassé apprenant : retiré de ses formations
        long id = createFormation(0).get("id").asLong();
        send(admin, patch("/api/admin/users/" + teacherId + "/role"), Map.of("role", "ROLE_USER")).andExpect(status().isOk());
        mockMvc.perform(as(admin, get("/api/admin/formations/" + id))).andExpect(jsonPath("$.teachers.length()").value(0));
    }

    @Test
    void teacherOnlySeesAssignedFormations() throws Exception {
        long id = createFormation(0).get("id").asLong();
        mockMvc.perform(as(teacher, get("/api/teacher/formations")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id));
        mockMvc.perform(as(otherTeacher, get("/api/teacher/formations"))).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(as(otherTeacher, get("/api/teacher/formations/" + id))).andExpect(status().isForbidden());
        mockMvc.perform(as(learner, get("/api/teacher/formations"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teacher/formations")).andExpect(status().isUnauthorized());
    }

    @Test
    void scheduledSessionIsJoinableOnlyDuringItsWindow() throws Exception {
        JsonNode f = createFormation(0);
        long id = f.get("id").asLong();
        String a = f.at("/modules/0/code").asText();
        String b = f.at("/modules/1/code").asText();

        schedule(otherTeacher, id, a, Instant.now(), 60).andExpect(status().isForbidden());
        schedule(teacher, id, "inconnu", Instant.now(), 60).andExpect(status().isNotFound());
        schedule(teacher, id, a, Instant.now(), 5).andExpect(status().isBadRequest());

        // Module A : en cours ; module B : dans 2 jours
        schedule(teacher, id, a, Instant.now().minus(Duration.ofMinutes(10)), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("OPEN"));
        schedule(teacher, id, b, Instant.now().plus(Duration.ofDays(2)), 90)
                .andExpect(jsonPath("$.session.status").value("UPCOMING"));

        // L'apprenant inscrit voit les séances dans le cours et sur son tableau de bord
        send(learner, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isOk());
        mockMvc.perform(as(learner, get("/api/me/formations/" + id + "/content")))
                .andExpect(jsonPath("$.modules[0].code").value(a))
                .andExpect(jsonPath("$.modules[0].session.status").value("OPEN"))
                .andExpect(jsonPath("$.modules[1].session.durationMinutes").value(90));
        mockMvc.perform(as(learner, get("/api/me/sessions")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].moduleTitle").value("Module A"))
                .andExpect(jsonPath("$[0].session.status").value("OPEN"));
        // La fiche publique annonce les séances, sans le lien de la salle
        String pub = mockMvc.perform(get("/api/formations/" + id))
                .andExpect(jsonPath("$.modules[1].sessionStartsAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(pub).doesNotContain("GalleWork-").doesNotContain("meet.jit.si");

        // Rejoindre : lien Jitsi nominatif, accès direct
        mockMvc.perform(as(learner, post("/api/me/formations/" + id + "/modules/" + a + "/join")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(Matchers.startsWith("https://meet.jit.si/GalleWork-")))
                .andExpect(jsonPath("$.url").value(Matchers.containsString("prejoinConfig.enabled=false")))
                .andExpect(jsonPath("$.url").value(Matchers.containsString("displayName=%22Moussa%20Test%22")));
        mockMvc.perform(as(learner, post("/api/me/formations/" + id + "/modules/" + b + "/join")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("15 minutes avant")));
        // Le professeur entre dans la même salle, sous son nom de professeur
        String learnerUrl = json(mockMvc.perform(as(learner, post("/api/me/formations/" + id + "/modules/" + a + "/join")))).get("url").asText();
        String teacherUrl = json(mockMvc.perform(as(teacher, post("/api/teacher/formations/" + id + "/modules/" + a + "/join")))
                .andExpect(status().isOk())).get("url").asText();
        assertThat(teacherUrl.split("#")[0]).isEqualTo(learnerUrl.split("#")[0]);
        assertThat(teacherUrl).contains("Professeur");

        // Impossible de planifier une séance déjà terminée
        schedule(teacher, id, a, Instant.now().minus(Duration.ofHours(5)), 60)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("déjà passée")));

        // Séance passée : plus de lien
        ModuleSession past = sessionRepository.findByFormationIdAndModuleCode(id, a).orElseThrow();
        past.setStartsAt(Instant.now().minus(Duration.ofHours(5)));
        sessionRepository.save(past);
        mockMvc.perform(as(learner, post("/api/me/formations/" + id + "/modules/" + a + "/join")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cette séance est terminée."));
        mockMvc.perform(as(learner, get("/api/me/sessions"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void paidFormationSessionsRequirePayment() throws Exception {
        JsonNode f = createFormation(50000);
        long id = f.get("id").asLong();
        String a = f.at("/modules/0/code").asText();
        schedule(teacher, id, a, Instant.now(), 60).andExpect(status().isOk());

        mockMvc.perform(as(learner, post("/api/me/formations/" + id + "/modules/" + a + "/join")))
                .andExpect(status().isPaymentRequired());
        mockMvc.perform(as(learner, get("/api/me/sessions"))).andExpect(jsonPath("$.length()").value(0));
        // Le professeur, lui, accède au contenu de sa formation sans payer
        mockMvc.perform(as(teacher, get("/api/me/formations/" + id + "/content"))).andExpect(status().isOk());
    }

    @Test
    void teacherUploadsPdfAndLearnersFindIt() throws Exception {
        JsonNode f = createFormation(0);
        long id = f.get("id").asLong();
        String a = f.at("/modules/0/code").asText();
        String url = "/api/teacher/formations/" + id + "/modules/" + a + "/documents";

        mockMvc.perform(as(teacher, multipart(url).file(new MockMultipartFile("file", "virus.pdf", "application/pdf",
                        "MZ pas un pdf".getBytes(StandardCharsets.US_ASCII)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ce fichier n'est pas un PDF valide."));
        mockMvc.perform(as(otherTeacher, multipart(url).file(new MockMultipartFile("file", "x.pdf", "application/pdf", PDF))))
                .andExpect(status().isForbidden());

        JsonNode doc = json(mockMvc.perform(as(teacher, multipart(url)
                        .file(new MockMultipartFile("file", "Support séance 1.pdf", "application/pdf", PDF))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Support séance 1"))
                .andExpect(jsonPath("$.uploadedByName").value("Ibrahima Test")));
        long docId = doc.get("id").asLong();

        // Visible dans le cours et dans « Mes documents » une fois inscrit
        mockMvc.perform(as(learner, get("/api/me/documents"))).andExpect(jsonPath("$.length()").value(0));
        send(learner, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isOk());
        mockMvc.perform(as(learner, get("/api/me/documents")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].moduleTitle").value("Module A"))
                .andExpect(jsonPath("$[0].formationTitle").value("Coaching en direct"));
        mockMvc.perform(as(learner, get("/api/me/formations/" + id + "/content")))
                .andExpect(jsonPath("$.modules[0].documents[0].title").value("Support séance 1"));
        mockMvc.perform(as(learner, get("/api/me/documents/" + docId + "/file")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, Matchers.startsWith("inline")))
                .andExpect(content().bytes(PDF));
        mockMvc.perform(get("/api/me/documents/" + docId + "/file")).andExpect(status().isUnauthorized());

        // Modifier la formation (module A renommé et déplacé) garde sa séance et ses documents
        schedule(teacher, id, a, Instant.now().plus(Duration.ofDays(1)), 60).andExpect(status().isOk());
        String b = f.at("/modules/1/code").asText();
        send(admin, put("/api/admin/formations/" + id),
                formation(0, List.of(teacherId, otherTeacherId), List.of(module(b, "Module B"), module(a, "Module A (v2)"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[1].code").value(a))
                .andExpect(jsonPath("$.teachers.length()").value(2));
        mockMvc.perform(as(otherTeacher, get("/api/teacher/formations/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[1].title").value("Module A (v2)"))
                .andExpect(jsonPath("$.modules[1].session").isNotEmpty())
                .andExpect(jsonPath("$.modules[1].documents[0].id").value(docId))
                .andExpect(jsonPath("$.participants[0].email").value("moussa@example.com"));

        // Suppression par le professeur
        mockMvc.perform(as(teacher, delete("/api/teacher/documents/" + docId))).andExpect(status().isNoContent());
        mockMvc.perform(as(learner, get("/api/me/documents"))).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(as(learner, get("/api/me/documents/" + docId + "/file"))).andExpect(status().isNotFound());
    }

    @Test
    void importedFormationsHaveStableModuleCodes() throws Exception {
        mockMvc.perform(get("/api/formations/1"))
                .andExpect(jsonPath("$.modules[0].code").value(Matchers.startsWith("m-")));
    }
}
