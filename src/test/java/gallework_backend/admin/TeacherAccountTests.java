package gallework_backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.classroom.ModuleSessionRepository;
import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.formation.FormationRepository;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.security.JwtService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

/** L'admin crée un professeur, l'affecte à des formations ; le professeur change son mot de passe puis planifie. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class TeacherAccountTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private FormationRepository formationRepository;
    @Autowired private ModuleSessionRepository sessionRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private ApplicationEvents events;

    private String admin;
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
        // Les professeurs ne sont affectés qu'aux formations créées par le test (id > 104)
        formationRepository.findAll().stream().filter(f -> f.getId() > 104).forEach(formationRepository::delete);
        userRepository.deleteAll();
    }

    @BeforeEach
    void setUp() {
        clean();
        admin = jwtService.generateToken(user("Admin", "admin@example.com", Role.ROLE_ADMIN));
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
        MockHttpServletRequestBuilder r = req.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        return mockMvc.perform(token == null ? r : as(token, r));
    }

    private JsonNode json(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private long createFormation(String title) throws Exception {
        Map<String, Object> f = new HashMap<>();
        f.put("type", "METIER");
        f.put("title", title);
        f.put("price", 0);
        f.put("published", true);
        f.put("modules", List.of(Map.of("title", "Module A", "lessons", List.of(Map.of("title", "Intro", "type", "TEXTE")))));
        return json(send(admin, post("/api/admin/formations"), f).andExpect(status().isCreated())).get("id").asLong();
    }

    private Map<String, Object> newTeacher(String email, List<Long> formationIds) {
        Map<String, Object> t = new HashMap<>();
        t.put("prenom", "Awa");
        t.put("nom", "Diop");
        t.put("email", email);
        t.put("telephone", "+221770000000");
        t.put("formationIds", formationIds);
        return t;
    }

    @Test
    void adminCreatesTeacherWhoChangesPasswordThenSchedules() throws Exception {
        long f1 = createFormation("Coaching");
        long f2 = createFormation("Arbitrage");

        JsonNode created = json(send(admin, post("/api/admin/teachers"), newTeacher("Awa.Diop@Example.com", List.of(f1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.teacher.email").value("awa.diop@example.com"))
                .andExpect(jsonPath("$.teacher.mustChangePassword").value(true))
                .andExpect(jsonPath("$.teacher.formations[0].title").value("Coaching")));
        String temporary = created.get("temporaryPassword").asText();
        long teacherId = created.at("/teacher/id").asLong();
        assertThat(temporary).hasSize(12);

        // Le mot de passe provisoire n'est pas stocké en clair, l'email d'accès est envoyé
        User saved = userRepository.findById(teacherId).orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.ROLE_PROFESSEUR);
        assertThat(saved.getPassword()).isNotEqualTo(temporary);
        assertThat(events.stream(TeacherInvitedEvent.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.temporaryPassword()).isEqualTo(temporary);
                    assertThat(e.formationTitles()).containsExactly("Coaching");
                });

        // Connexion avec le mot de passe provisoire : changement demandé
        JsonNode login = json(send(null, post("/api/auth/login"), Map.of("email", "awa.diop@example.com", "password", temporary))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.mustChangePassword").value(true)));
        String token = login.get("token").asText();

        send(token, post("/api/auth/password"), Map.of("currentPassword", "mauvais", "newPassword", "MonCode2026"))
                .andExpect(status().isBadRequest());
        send(token, post("/api/auth/password"), Map.of("currentPassword", temporary, "newPassword", "court"))
                .andExpect(status().isBadRequest());
        send(token, post("/api/auth/password"), Map.of("currentPassword", temporary, "newPassword", temporary))
                .andExpect(status().isBadRequest());
        send(token, post("/api/auth/password"), Map.of("currentPassword", temporary, "newPassword", "MonCode2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.mustChangePassword").value(false));
        send(null, post("/api/auth/login"), Map.of("email", "awa.diop@example.com", "password", temporary))
                .andExpect(status().isUnauthorized());
        token = json(send(null, post("/api/auth/login"), Map.of("email", "awa.diop@example.com", "password", "MonCode2026"))
                .andExpect(status().isOk())).get("token").asText();

        // Il voit sa formation et planifie la séance
        mockMvc.perform(as(token, get("/api/teacher/formations")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(f1));
        String code = json(mockMvc.perform(as(token, get("/api/teacher/formations/" + f1)))).at("/modules/0/code").asText();
        send(token, put("/api/teacher/formations/" + f1 + "/modules/" + code + "/session"),
                Map.of("startsAt", Instant.now().plus(Duration.ofDays(1)).toString(), "durationMinutes", 60))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("UPCOMING"));

        // L'admin change ses formations : f2 seulement
        send(admin, put("/api/admin/teachers/" + teacherId + "/formations"), Map.of("formationIds", List.of(f2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formations.length()").value(1))
                .andExpect(jsonPath("$.formations[0].id").value(f2));
        mockMvc.perform(as(token, get("/api/teacher/formations/" + f1))).andExpect(status().isForbidden());
        mockMvc.perform(as(admin, get("/api/admin/teachers")))
                .andExpect(jsonPath("$[0].nomComplet").value("Awa Diop"))
                .andExpect(jsonPath("$[0].formations[0].title").value("Arbitrage"));
    }

    @Test
    void creationRules() throws Exception {
        long f1 = createFormation("Coaching");
        send(learner, post("/api/admin/teachers"), newTeacher("x@example.com", List.of())).andExpect(status().isForbidden());
        send(admin, post("/api/admin/teachers"), newTeacher("moussa@example.com", List.of()))
                .andExpect(status().isConflict());
        send(admin, post("/api/admin/teachers"), newTeacher("pas-un-email", List.of())).andExpect(status().isBadRequest());
        send(admin, post("/api/admin/teachers"), newTeacher("y@example.com", List.of(f1, 999_999L)))
                .andExpect(status().isBadRequest());
        assertThat(userRepository.existsByEmail("y@example.com")).isFalse();

        // Professeur sans formation : autorisé
        send(admin, post("/api/admin/teachers"), newTeacher("z@example.com", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.teacher.formations.length()").value(0));

        // Un apprenant n'est pas un professeur
        long learnerId = userRepository.findByEmail("moussa@example.com").orElseThrow().getId();
        send(admin, put("/api/admin/teachers/" + learnerId + "/formations"), Map.of("formationIds", List.of(f1)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void resetPasswordGivesNewTemporaryPassword() throws Exception {
        JsonNode created = json(send(admin, post("/api/admin/teachers"), newTeacher("awa@example.com", List.of()))
                .andExpect(status().isCreated()));
        long id = created.at("/teacher/id").asLong();
        String first = created.get("temporaryPassword").asText();
        String second = json(mockMvc.perform(as(admin, post("/api/admin/teachers/" + id + "/reset-password")))
                .andExpect(status().isOk())).get("temporaryPassword").asText();
        assertThat(second).isNotEqualTo(first);
        send(null, post("/api/auth/login"), Map.of("email", "awa@example.com", "password", first)).andExpect(status().isUnauthorized());
        send(null, post("/api/auth/login"), Map.of("email", "awa@example.com", "password", second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.mustChangePassword").value(true));
        assertThat(events.stream(TeacherInvitedEvent.class).filter(TeacherInvitedEvent::reset)).hasSize(1);
    }
}
