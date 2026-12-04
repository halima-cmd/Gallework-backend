package gallework_backend.enrollment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import gallework_backend.security.JwtService;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
class EnrollmentControllerTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private String tokenA;
    private String tokenB;

    private String createUser(String email) {
        User u = new User();
        u.setPrenom("P");
        u.setNom("N");
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("secret123"));
        return jwtService.generateToken(userRepository.save(u));
    }

    @BeforeEach
    void setUp() {
        enrollmentRepository.deleteAll();
        userRepository.deleteAll();
        tokenA = createUser("a@example.com");
        tokenB = createUser("b@example.com");
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    /** Formation gratuite du catalogue : 6 leçons d101-1-1 … d101-2-3. */
    private static final long FREE = 101;
    private static final String[] FREE_LESSONS = {"d101-1-1", "d101-1-2", "d101-1-3", "d101-2-1", "d101-2-2", "d101-2-3"};

    private void enroll(String token, long formationId) throws Exception {
        mockMvc.perform(as(token, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":" + formationId + "}"))
                .andExpect(status().isOk());
    }

    private void lesson(String token, String lessonId) throws Exception {
        mockMvc.perform(as(token, put("/api/me/enrollments/" + FREE + "/lessons/" + lessonId))).andExpect(status().isOk());
    }

    @Test
    void newUserHasNoEnrollments() throws Exception {
        mockMvc.perform(as(tokenA, get("/api/me/enrollments")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/me/enrollments")).andExpect(status().isUnauthorized());
    }

    @Test
    void enrollIsIdempotentAndStartsInProgress() throws Exception {
        enroll(tokenA, FREE);
        enroll(tokenA, FREE);
        mockMvc.perform(as(tokenA, get("/api/me/enrollments")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].formationId").value(FREE))
                .andExpect(jsonPath("$[0].totalLessons").value(6))
                .andExpect(jsonPath("$[0].status").value("EN_COURS"))
                .andExpect(jsonPath("$[0].progress").value(0))
                .andExpect(jsonPath("$[0].certificateCode").doesNotExist());
    }

    @Test
    void completingAllLessonsFinishesFormationAndIssuesCertificate() throws Exception {
        enroll(tokenA, FREE);
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/d101-1-1")))
                .andExpect(jsonPath("$.progress").value(16))
                .andExpect(jsonPath("$.status").value("EN_COURS"));
        // même leçon deux fois : compte une seule fois
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/d101-1-1")))
                .andExpect(jsonPath("$.completedCount").value(1));
        for (int i = 1; i < FREE_LESSONS.length - 1; i++) {
            lesson(tokenA, FREE_LESSONS[i]);
        }
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/d101-2-3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TERMINEE"))
                .andExpect(jsonPath("$.progress").value(100))
                .andExpect(jsonPath("$.completedAt").isNotEmpty())
                .andExpect(jsonPath("$.certificateCode").value(org.hamcrest.Matchers.matchesPattern("GW-\\d{4}-[A-Z2-9]{8}")));
    }

    @Test
    void lessonsNotInCatalogAreRejected() throws Exception {
        enroll(tokenA, FREE);
        // leçons inventées : on ne peut plus "terminer" une formation avec de fausses leçons
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/fausse-1"))).andExpect(status().isBadRequest());
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/p1-1-1"))).andExpect(status().isBadRequest());
        mockMvc.perform(as(tokenA, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":999}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void clientCannotChooseTheNumberOfLessons() throws Exception {
        // l'ancien champ totalLessons est ignoré : le catalogue fait foi
        mockMvc.perform(as(tokenA, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":101,\"totalLessons\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalLessons").value(6));
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/d101-1-1")))
                .andExpect(jsonPath("$.status").value("EN_COURS"));
    }

    @Test
    void simultaneousStartsCreateASingleEnrollment() throws Exception {
        // Reproduit le double appel (React StrictMode / double clic) : 8 requêtes en même temps
        int n = 8;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        var go = new java.util.concurrent.CountDownLatch(1);
        var statuses = java.util.Collections.synchronizedList(new java.util.ArrayList<Integer>());
        for (int i = 0; i < n; i++) {
            pool.submit(() -> {
                go.await();
                statuses.add(mockMvc.perform(as(tokenA, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":101}")).andReturn().getResponse().getStatus());
                return null;
            });
        }
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(statuses).hasSize(n).containsOnly(200);
        assertThat(enrollmentRepository.count()).isEqualTo(1);
    }

    @Test
    void paidFormationRequiresPayment() throws Exception {
        mockMvc.perform(as(tokenA, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":1}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("payante")));
    }

    @Test
    void usersOnlySeeTheirOwnEnrollments() throws Exception {
        enroll(tokenA, FREE);
        mockMvc.perform(as(tokenB, get("/api/me/enrollments"))).andExpect(jsonPath("$.length()").value(0));
        // B ne peut pas faire progresser le suivi de A
        mockMvc.perform(as(tokenB, put("/api/me/enrollments/101/lessons/d101-1-1")))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(tokenA, get("/api/me/enrollments")))
                .andExpect(jsonPath("$[0].completedCount").value(0));
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        mockMvc.perform(as(tokenA, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        enroll(tokenA, FREE);
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/101/lessons/<script>")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletingUserDeletesTheirEnrollments() throws Exception {
        enroll(tokenA, FREE);
        lesson(tokenA, "d101-1-1");
        userRepository.delete(userRepository.findByEmail("a@example.com").orElseThrow());
        assertThat(enrollmentRepository.count()).isZero();
    }
}
