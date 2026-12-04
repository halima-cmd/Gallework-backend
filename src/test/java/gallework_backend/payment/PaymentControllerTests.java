package gallework_backend.payment;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.security.JwtService;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;

/** Paiement en ligne (prestataire simulé). Le mode par défaut est "manual" : voir ManualPaymentAdminTests. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.payment.provider=simulation")
class PaymentControllerTests {

    private static final long PAID = 1;   // "Manager Sportif Professionnel", 250 000 XOF
    private static final long FREE = 101; // gratuite

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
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
        paymentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        userRepository.deleteAll();
        tokenA = createUser("a@example.com");
        tokenB = createUser("b@example.com");
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private String startPayment(String token, long formationId) throws Exception {
        String json = mockMvc.perform(as(token, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":" + formationId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("reference").asText();
    }

    private org.springframework.test.web.servlet.ResultActions confirm(String token, String ref, boolean success, String method) throws Exception {
        return mockMvc.perform(as(token, post("/api/payments/simulation/" + ref + "/confirm"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"" + method + "\",\"success\":" + success + "}"));
    }

    private org.springframework.test.web.servlet.ResultActions enroll(String token, long formationId) throws Exception {
        return mockMvc.perform(as(token, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"formationId\":" + formationId + "}"));
    }

    @Test
    void accessReflectsPriceAndPayment() throws Exception {
        mockMvc.perform(as(tokenA, get("/api/me/formations/" + FREE + "/access")))
                .andExpect(jsonPath("$.free").value(true))
                .andExpect(jsonPath("$.canAccess").value(true));
        mockMvc.perform(as(tokenA, get("/api/me/formations/" + PAID + "/access")))
                .andExpect(jsonPath("$.free").value(false))
                .andExpect(jsonPath("$.price").value(250000))
                .andExpect(jsonPath("$.currency").value("XOF"))
                .andExpect(jsonPath("$.canAccess").value(false));
        mockMvc.perform(get("/api/me/formations/" + PAID + "/access")).andExpect(status().isUnauthorized());
    }

    @Test
    void fullPaymentFlowUnlocksTheFormation() throws Exception {
        enroll(tokenA, PAID).andExpect(status().isPaymentRequired());

        String json = mockMvc.perform(as(tokenA, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(250000))   // montant du catalogue du back
                .andExpect(jsonPath("$.currency").value("XOF"))
                .andExpect(jsonPath("$.checkoutUrl").value(Matchers.startsWith("http://localhost:5173/paiement/simulation/PAY-")))
                .andReturn().getResponse().getContentAsString();
        String ref = objectMapper.readTree(json).get("reference").asText();

        mockMvc.perform(as(tokenA, get("/api/me/payments/" + ref)))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.formationTitle").value("Manager Sportif Professionnel"));
        enroll(tokenA, PAID).andExpect(status().isPaymentRequired()); // en attente ≠ payé

        confirm(tokenA, ref, true, "WAVE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.method").value("WAVE"))
                .andExpect(jsonPath("$.paidAt").isNotEmpty());

        mockMvc.perform(as(tokenA, get("/api/me/formations/" + PAID + "/access")))
                .andExpect(jsonPath("$.paid").value(true))
                .andExpect(jsonPath("$.canAccess").value(true));
        enroll(tokenA, PAID).andExpect(status().isOk()).andExpect(jsonPath("$.totalLessons").value(35));
        mockMvc.perform(as(tokenA, put("/api/me/enrollments/1/lessons/p1-1-1"))).andExpect(status().isOk());

        // B n'a rien payé : toujours bloqué
        enroll(tokenB, PAID).andExpect(status().isPaymentRequired());
    }

    @Test
    void failedPaymentGivesNoAccessAndCanBeRetried() throws Exception {
        String ref = startPayment(tokenA, PAID);
        confirm(tokenA, ref, false, "ORANGE_MONEY").andExpect(jsonPath("$.status").value("FAILED"));
        enroll(tokenA, PAID).andExpect(status().isPaymentRequired());

        String retry = startPayment(tokenA, PAID);
        confirm(tokenA, retry, true, "CARTE").andExpect(jsonPath("$.status").value("PAID"));
        enroll(tokenA, PAID).andExpect(status().isOk());
    }

    @Test
    void paymentCannotBeConfirmedTwiceOrByAnotherUser() throws Exception {
        String ref = startPayment(tokenA, PAID);
        confirm(tokenB, ref, true, "WAVE").andExpect(status().isNotFound());       // pas son paiement
        mockMvc.perform(as(tokenB, get("/api/me/payments/" + ref))).andExpect(status().isNotFound());
        confirm(tokenA, ref, true, "BITCOIN").andExpect(status().isBadRequest());  // moyen inconnu
        confirm(tokenA, ref, true, "WAVE").andExpect(status().isOk());
        confirm(tokenA, ref, false, "WAVE").andExpect(status().isConflict());      // déjà traité
        mockMvc.perform(as(tokenA, get("/api/me/payments/" + ref))).andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void cannotPayTwiceOrPayAFreeFormation() throws Exception {
        confirm(tokenA, startPayment(tokenA, PAID), true, "WAVE");
        mockMvc.perform(as(tokenA, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":1}"))
                .andExpect(status().isConflict());
        mockMvc.perform(as(tokenA, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":101}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as(tokenA, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"formationId\":999}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void newAttemptCancelsPreviousPendingOne() throws Exception {
        String first = startPayment(tokenA, PAID);
        startPayment(tokenA, PAID);
        mockMvc.perform(as(tokenA, get("/api/me/payments/" + first))).andExpect(jsonPath("$.status").value("CANCELLED"));
        confirm(tokenA, first, true, "WAVE").andExpect(status().isConflict());
    }

    @Test
    void paymentHistoryIsPrivate() throws Exception {
        startPayment(tokenA, PAID);
        mockMvc.perform(as(tokenA, get("/api/me/payments"))).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(as(tokenB, get("/api/me/payments"))).andExpect(jsonPath("$.length()").value(0));
    }
}
