package gallework_backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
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

import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.security.JwtService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

/** Écran « Utilisateurs » : l'admin crée des comptes et révoque / rétablit un accès. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class UserManagementTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private ApplicationEvents events;

    private User adminUser;
    private String admin;
    private User learnerUser;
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
        userRepository.deleteAll();
    }

    @BeforeEach
    void setUp() {
        clean();
        adminUser = user("Admin", "admin@example.com", Role.ROLE_ADMIN);
        admin = jwtService.generateToken(adminUser);
        learnerUser = user("Moussa", "moussa@example.com", Role.ROLE_USER);
        learner = jwtService.generateToken(learnerUser);
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder req, Object body) throws Exception {
        MockHttpServletRequestBuilder r = req.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        return mockMvc.perform(token == null ? r : r.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private JsonNode json(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private Map<String, Object> newUser(String email, String role) {
        Map<String, Object> u = new HashMap<>();
        u.put("prenom", "Fatou");
        u.put("nom", "Sow");
        u.put("email", email);
        u.put("telephone", "");
        u.put("role", role);
        return u;
    }

    private ResultActions access(String token, long userId, boolean revoked) throws Exception {
        return send(token, patch("/api/admin/users/" + userId + "/access"), Map.of("revoked", revoked));
    }

    @Test
    void adminCreatesLearnerWhoLogsInWithTemporaryPassword() throws Exception {
        JsonNode created = json(send(admin, post("/api/admin/users"), newUser("Fatou.Sow@Example.com", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value("fatou.sow@example.com"))
                .andExpect(jsonPath("$.user.role").value("ROLE_USER"))
                .andExpect(jsonPath("$.user.telephone").doesNotExist())
                .andExpect(jsonPath("$.user.mustChangePassword").value(true))
                .andExpect(jsonPath("$.user.revokedAt").doesNotExist()));
        String temporary = created.get("temporaryPassword").asText();
        assertThat(temporary).hasSize(12);
        assertThat(userRepository.findByEmail("fatou.sow@example.com").orElseThrow().getPassword()).isNotEqualTo(temporary);
        assertThat(events.stream(LearnerInvitedEvent.class)).singleElement()
                .satisfies(e -> assertThat(e.temporaryPassword()).isEqualTo(temporary));

        send(null, post("/api/auth/login"), Map.of("email", "fatou.sow@example.com", "password", temporary))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.mustChangePassword").value(true));
    }

    @Test
    void adminCanCreateTeacherFromUsersScreen() throws Exception {
        send(admin, post("/api/admin/users"), newUser("prof@example.com", "ROLE_PROFESSEUR"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.role").value("ROLE_PROFESSEUR"));
        assertThat(events.stream(TeacherInvitedEvent.class)).singleElement()
                .satisfies(e -> assertThat(e.formationTitles()).isEmpty());
        assertThat(events.stream(LearnerInvitedEvent.class)).isEmpty();
    }

    @Test
    void creationRules() throws Exception {
        send(learner, post("/api/admin/users"), newUser("x@example.com", null)).andExpect(status().isForbidden());
        send(admin, post("/api/admin/users"), newUser("MOUSSA@example.com", null)).andExpect(status().isConflict());
        send(admin, post("/api/admin/users"), newUser("pas-un-email", null)).andExpect(status().isBadRequest());
        send(admin, post("/api/admin/users"), newUser("y@example.com", "ROLE_ADMIN")).andExpect(status().isBadRequest());
        send(admin, post("/api/admin/users"), newUser("y@example.com", "PIRATE")).andExpect(status().isBadRequest());
        assertThat(userRepository.existsByEmail("y@example.com")).isFalse();
    }

    @Test
    void revokedLearnerIsLockedOutUntilRestored() throws Exception {
        // Le jeton déjà émis marche avant la révocation
        mockMvc.perform(get("/api/me/enrollments").header(HttpHeaders.AUTHORIZATION, "Bearer " + learner))
                .andExpect(status().isOk());

        access(admin, learnerUser.getId(), true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").isNotEmpty());

        // Jeton existant rejeté, nouvelle connexion refusée avec un message clair
        mockMvc.perform(get("/api/me/enrollments").header(HttpHeaders.AUTHORIZATION, "Bearer " + learner))
                .andExpect(status().isUnauthorized());
        send(null, post("/api/auth/login"), Map.of("email", "moussa@example.com", "password", "secret123"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("suspendu")));
        // Mauvais mot de passe : on ne révèle pas que le compte est révoqué
        send(null, post("/api/auth/login"), Map.of("email", "moussa@example.com", "password", "mauvais"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.email == 'moussa@example.com')].revokedAt").isNotEmpty());

        access(admin, learnerUser.getId(), false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").doesNotExist());
        send(null, post("/api/auth/login"), Map.of("email", "moussa@example.com", "password", "secret123"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/me/enrollments").header(HttpHeaders.AUTHORIZATION, "Bearer " + learner))
                .andExpect(status().isOk());
    }

    @Test
    void accessRules() throws Exception {
        User otherAdmin = user("Autre", "autre@example.com", Role.ROLE_ADMIN);
        access(learner, learnerUser.getId(), true).andExpect(status().isForbidden());
        access(admin, adminUser.getId(), true).andExpect(status().isBadRequest());
        access(admin, otherAdmin.getId(), true).andExpect(status().isBadRequest());
        access(admin, 999_999L, true).andExpect(status().isNotFound());
        send(admin, patch("/api/admin/users/" + learnerUser.getId() + "/access"), Map.of()).andExpect(status().isBadRequest());
        assertThat(userRepository.findById(learnerUser.getId()).orElseThrow().isRevoked()).isFalse();
    }
}
