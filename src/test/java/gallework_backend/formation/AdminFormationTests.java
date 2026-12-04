package gallework_backend.formation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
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

/** Formations administrables : éditeur du back-office, publication, catalogue public, contenu protégé. */
@SpringBootTest
@AutoConfigureMockMvc
class AdminFormationTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private FormationRepository formationRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private String user;
    private String admin;

    private String createUser(String email, Role role) {
        User u = new User();
        u.setPrenom("P");
        u.setNom("N");
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("secret123"));
        u.setRole(role);
        return jwtService.generateToken(userRepository.save(u));
    }

    @BeforeEach
    void setUp() {
        paymentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        userRepository.deleteAll();
        // On ne garde que les formations importées (1-4, 101-104), partagées avec les autres tests.
        formationRepository.findAll().stream().filter(f -> f.getId() > 104).forEach(formationRepository::delete);
        user = createUser("apprenant@example.com", Role.ROLE_USER);
        admin = createUser("admin@example.com", Role.ROLE_ADMIN);
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder req, Object body) throws Exception {
        return mockMvc.perform(as(token, req).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private static Map<String, Object> lesson(String code, String title) {
        Map<String, Object> l = new java.util.HashMap<>();
        l.put("code", code);
        l.put("title", title);
        l.put("type", "TEXTE");
        l.put("content", "Contenu de " + title);
        return l;
    }

    private static Map<String, Object> formation(long price, boolean published, List<Map<String, Object>> lessons) {
        Map<String, Object> f = new java.util.HashMap<>();
        f.put("type", price == 0 ? "DECOUVERTE" : "METIER");
        f.put("title", "Formation de test");
        f.put("category", "Sport");
        f.put("level", "Débutant");
        f.put("price", price);
        f.put("duration", "1 heure");
        f.put("imageUrl", "https://images.example.com/test.jpg");
        f.put("description", "Description");
        f.put("objectives", List.of("Objectif 1"));
        f.put("trainerName", "Formateur");
        f.put("testimonials", List.of(Map.of("name", "Fatou", "stars", 5, "text", "Super")));
        f.put("modules", List.of(Map.of("title", "Module 1", "lessons", lessons)));
        f.put("published", published);
        return f;
    }

    private JsonNode create(Map<String, Object> body) throws Exception {
        String json = send(admin, post("/api/admin/formations"), body)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json);
    }

    @Test
    void onlyAdminsCanManageFormations() throws Exception {
        mockMvc.perform(get("/api/admin/formations")).andExpect(status().isUnauthorized());
        mockMvc.perform(as(user, get("/api/admin/formations"))).andExpect(status().isForbidden());
        send(user, post("/api/admin/formations"), formation(0, true, List.of(lesson(null, "L1"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(admin, get("/api/admin/formations")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8)); // formations importées
    }

    @Test
    void importedCatalogKeepsLegacyIdsAndLessonCodes() throws Exception {
        mockMvc.perform(get("/api/formations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].price").value(250000))
                .andExpect(jsonPath("$[0].free").value(false));
        mockMvc.perform(get("/api/formations/101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.free").value(true))
                .andExpect(jsonPath("$.lessonsCount").value(6))
                .andExpect(jsonPath("$.modules[0].lessons[0].id").value("d101-1-1"))
                // la fiche publique ne contient pas le contenu des leçons
                .andExpect(jsonPath("$.modules[0].lessons[0].content").doesNotExist());
    }

    @Test
    void draftIsHiddenUntilPublished() throws Exception {
        JsonNode f = create(formation(0, false, List.of(lesson(null, "L1"))));
        long id = f.get("id").asLong();

        mockMvc.perform(get("/api/formations/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/formations")).andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        send(user, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isNotFound());

        send(admin, patch("/api/admin/formations/" + id + "/published"), Map.of("published", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true));
        mockMvc.perform(get("/api/formations/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Formation de test"))
                .andExpect(jsonPath("$.trainer.name").value("Formateur"))
                .andExpect(jsonPath("$.testimonials[0].stars").value(5));
    }

    @Test
    void cannotPublishWithoutLessons() throws Exception {
        send(admin, post("/api/admin/formations"), formation(0, true, List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("au moins une leçon")));
        long id = create(formation(0, false, List.of())).get("id").asLong();
        send(admin, patch("/api/admin/formations/" + id + "/published"), Map.of("published", true))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        Map<String, Object> noTitle = formation(0, false, List.of(lesson(null, "L1")));
        noTitle.put("title", " ");
        send(admin, post("/api/admin/formations"), noTitle)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Titre requis"));

        Map<String, Object> negative = formation(-5, false, List.of(lesson(null, "L1")));
        send(admin, post("/api/admin/formations"), negative)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.price").exists());

        Map<String, Object> badImage = formation(0, false, List.of(lesson(null, "L1")));
        badImage.put("imageUrl", "javascript:alert(1)");
        send(admin, post("/api/admin/formations"), badImage).andExpect(status().isBadRequest());

        Map<String, Object> video = lesson(null, "Vidéo");
        video.put("type", "VIDEO");
        send(admin, post("/api/admin/formations"), formation(0, false, List.of(video)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("n'a pas de lien vidéo")));
    }

    @Test
    void contentRequiresAccess() throws Exception {
        Map<String, Object> video = lesson(null, "Vidéo");
        video.put("type", "VIDEO");
        video.put("videoUrl", "https://www.youtube.com/watch?v=abc123");
        long free = create(formation(0, true, List.of(lesson(null, "Texte"), video))).get("id").asLong();
        long paid = create(formation(50000, true, List.of(lesson(null, "L1")))).get("id").asLong();

        mockMvc.perform(get("/api/me/formations/" + free + "/content")).andExpect(status().isUnauthorized());
        mockMvc.perform(as(user, get("/api/me/formations/" + free + "/content")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].content").value("Contenu de Texte"))
                .andExpect(jsonPath("$.modules[0].lessons[1].videoUrl").value("https://www.youtube.com/watch?v=abc123"));
        mockMvc.perform(as(user, get("/api/me/formations/" + paid + "/content")))
                .andExpect(status().isPaymentRequired());
        // le prix saisi par l'admin fait foi pour les paiements
        mockMvc.perform(as(user, get("/api/me/formations/" + paid + "/access")))
                .andExpect(jsonPath("$.price").value(50000));
    }

    @Test
    void editingKeepsLessonCodesAndLearnerProgress() throws Exception {
        JsonNode f = create(formation(0, true, List.of(lesson(null, "A"), lesson(null, "B"))));
        long id = f.get("id").asLong();
        String codeA = f.at("/modules/0/lessons/0/code").asText();
        String codeB = f.at("/modules/0/lessons/1/code").asText();

        send(user, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isOk());
        mockMvc.perform(as(user, put("/api/me/enrollments/" + id + "/lessons/" + codeA)))
                .andExpect(jsonPath("$.completedCount").value(1))
                .andExpect(jsonPath("$.progress").value(50));

        // L'admin renomme A, ajoute C, et une leçon tente de voler un code inconnu
        List<Map<String, Object>> lessons = new ArrayList<>();
        lessons.add(lesson(codeA, "A renommée"));
        lessons.add(lesson(codeB, "B"));
        lessons.add(lesson(null, "C"));
        lessons.add(lesson("p1-1-1", "Code d'une autre formation"));
        JsonNode updated = objectMapper.readTree(send(admin, put("/api/admin/formations/" + id), formation(0, true, lessons))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].code").value(codeA))
                .andExpect(jsonPath("$.modules[0].lessons[0].title").value("A renommée"))
                .andExpect(jsonPath("$.modules[0].lessons[3].code").value(Matchers.not("p1-1-1")))
                .andExpect(jsonPath("$.enrollments").value(1))
                .andReturn().getResponse().getContentAsString());
        String codeC = updated.at("/modules/0/lessons/2/code").asText();

        mockMvc.perform(as(user, get("/api/me/enrollments")))
                .andExpect(jsonPath("$[0].totalLessons").value(4))
                .andExpect(jsonPath("$[0].completedCount").value(1))
                .andExpect(jsonPath("$[0].progress").value(25))
                .andExpect(jsonPath("$[0].formation.title").value("Formation de test"))
                .andExpect(jsonPath("$[0].nextLesson.id").value(codeB));

        // A supprimée : elle ne compte plus dans la progression
        send(admin, put("/api/admin/formations/" + id), formation(0, true, List.of(lesson(codeB, "B"), lesson(codeC, "C"))))
                .andExpect(status().isOk());
        mockMvc.perform(as(user, get("/api/me/enrollments")))
                .andExpect(jsonPath("$[0].totalLessons").value(2))
                .andExpect(jsonPath("$[0].completedCount").value(0));

        mockMvc.perform(as(user, put("/api/me/enrollments/" + id + "/lessons/" + codeB)));
        mockMvc.perform(as(user, put("/api/me/enrollments/" + id + "/lessons/" + codeC)))
                .andExpect(jsonPath("$.status").value("TERMINEE"))
                .andExpect(jsonPath("$.certificateCode").isNotEmpty());
    }

    @Test
    void unpublishedFormationStaysAvailableToLearnersWhoStartedIt() throws Exception {
        long id = create(formation(0, true, List.of(lesson(null, "L1"), lesson(null, "L2")))).get("id").asLong();
        send(user, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isOk());

        send(admin, patch("/api/admin/formations/" + id + "/published"), Map.of("published", false))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/formations/" + id)).andExpect(status().isNotFound());
        send(user, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isOk());
        mockMvc.perform(as(user, get("/api/me/formations/" + id + "/content"))).andExpect(status().isOk());

        String other = createUser("autre@example.com", Role.ROLE_USER);
        send(other, post("/api/me/enrollments"), Map.of("formationId", id)).andExpect(status().isNotFound());
        mockMvc.perform(as(other, get("/api/me/formations/" + id + "/content"))).andExpect(status().isNotFound());
    }

    @Test
    void deleteIsRefusedOnceLearnersStarted() throws Exception {
        long unused = create(formation(0, true, List.of(lesson(null, "L1")))).get("id").asLong();
        mockMvc.perform(as(admin, delete("/api/admin/formations/" + unused))).andExpect(status().isNoContent());
        mockMvc.perform(as(admin, get("/api/admin/formations/" + unused))).andExpect(status().isNotFound());

        long used = create(formation(0, true, List.of(lesson(null, "L1")))).get("id").asLong();
        send(user, post("/api/me/enrollments"), Map.of("formationId", used)).andExpect(status().isOk());
        mockMvc.perform(as(admin, delete("/api/admin/formations/" + used)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("dépubliez-la")));
    }
}
