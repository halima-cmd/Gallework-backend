package gallework_backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.enrollment.EnrollmentRepository;
import gallework_backend.payment.PaymentRepository;
import gallework_backend.security.JwtService;
import gallework_backend.user.Role;
import gallework_backend.user.User;
import gallework_backend.user.UserRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

/** Mode par défaut "manual" : l'apprenant déclare son paiement, l'admin le valide ou le refuse. */
@SpringBootTest
@AutoConfigureMockMvc
class ManualPaymentAdminTests {

    private static final long PAID = 1; // 250 000 XOF

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @MockitoBean private JavaMailSender mailSender;

    private String user;
    private String admin;

    private String createUser(String email, Role role) {
        User u = new User();
        u.setPrenom(role == Role.ROLE_ADMIN ? "Admin" : "Awa");
        u.setNom("Test");
        u.setEmail(email);
        u.setTelephone("+221770000000");
        u.setPassword(passwordEncoder.encode("secret123"));
        u.setRole(role);
        return jwtService.generateToken(userRepository.save(u));
    }

    @BeforeEach
    void setUp() {
        paymentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        userRepository.deleteAll();
        user = createUser("awa@example.com", Role.ROLE_USER);
        admin = createUser("admin@example.com", Role.ROLE_ADMIN);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions declare(String token, String body) throws Exception {
        return mockMvc.perform(as(token, post("/api/me/payments/declare")).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String declareOk() throws Exception {
        String json = declare(user, "{\"formationId\":1,\"method\":\"WAVE\",\"externalReference\":\" TX-123 \",\"confirmed\":true}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("reference").asText();
    }

    private ResultActions enroll(String token) throws Exception {
        return mockMvc.perform(as(token, post("/api/me/enrollments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"formationId\":" + PAID + "}"));
    }

    @Test
    void onlinePaymentIsDisabledInManualMode() throws Exception {
        mockMvc.perform(as(user, get("/api/me/formations/1/access")))
                .andExpect(jsonPath("$.canAccess").value(false))
                .andExpect(jsonPath("$.onlinePayment").doesNotExist())
                .andExpect(jsonPath("$.request").doesNotExist());
        mockMvc.perform(as(user, post("/api/me/payments")).contentType(MediaType.APPLICATION_JSON).content("{\"formationId\":1}"))
                .andExpect(status().isNotImplemented());
        // la route de simulation n'existe pas
        mockMvc.perform(as(user, post("/api/payments/simulation/PAY-X/confirm")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"WAVE\",\"success\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void declarationIsValidated() throws Exception {
        declare(user, "{\"formationId\":1,\"method\":\"WAVE\",\"confirmed\":false}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.confirmed").exists());
        declare(user, "{\"formationId\":1,\"method\":\"BITCOIN\",\"confirmed\":true}").andExpect(status().isBadRequest());
        declare(user, "{\"formationId\":101,\"method\":\"WAVE\",\"confirmed\":true}").andExpect(status().isBadRequest());
        declare(user, "{\"formationId\":999,\"method\":\"WAVE\",\"confirmed\":true}").andExpect(status().isNotFound());
    }

    @Test
    void declaredPaymentStaysPendingUntilAdminValidates() throws Exception {
        String ref = declareOk();
        mockMvc.perform(as(user, get("/api/me/formations/1/access")))
                .andExpect(jsonPath("$.canAccess").value(false))
                .andExpect(jsonPath("$.request.status").value("PENDING"))
                .andExpect(jsonPath("$.request.provider").value("MANUAL"))
                .andExpect(jsonPath("$.request.externalReference").value("TX-123"))
                .andExpect(jsonPath("$.request.amount").value(250000));
        declare(user, "{\"formationId\":1,\"method\":\"WAVE\",\"confirmed\":true}").andExpect(status().isConflict());
        enroll(user).andExpect(status().isPaymentRequired());

        // L'admin voit la demande avec l'apprenant
        mockMvc.perform(as(admin, get("/api/admin/payments")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reference").value(ref))
                .andExpect(jsonPath("$[0].userEmail").value("awa@example.com"))
                .andExpect(jsonPath("$[0].userTelephone").value("+221770000000"))
                .andExpect(jsonPath("$[0].formationTitle").value("Manager Sportif Professionnel"));

        mockMvc.perform(as(admin, post("/api/admin/payments/" + ref + "/validate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.reviewedBy").value("admin@example.com"));
        mockMvc.perform(as(admin, post("/api/admin/payments/" + ref + "/validate"))).andExpect(status().isConflict());

        // Accès débloqué + email à l'apprenant
        mockMvc.perform(as(user, get("/api/me/formations/1/access"))).andExpect(jsonPath("$.canAccess").value(true));
        enroll(user).andExpect(status().isOk());
        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(3000)).send(mail.capture());
        assertThat(mail.getValue().getSubject()).contains("est validé");
        assertThat(mail.getValue().getAllRecipients()[0].toString()).isEqualTo("awa@example.com");
    }

    @Test
    void rejectedDeclarationCanBeResubmitted() throws Exception {
        String ref = declareOk();
        mockMvc.perform(as(admin, post("/api/admin/payments/" + ref + "/reject")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Transaction introuvable\"}"))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.adminNote").value("Transaction introuvable"));
        mockMvc.perform(as(user, get("/api/me/formations/1/access")))
                .andExpect(jsonPath("$.canAccess").value(false))
                .andExpect(jsonPath("$.request.status").value("FAILED"))
                .andExpect(jsonPath("$.request.adminNote").value("Transaction introuvable"));
        enroll(user).andExpect(status().isPaymentRequired());
        verify(mailSender, timeout(3000)).send(any(MimeMessage.class));

        declareOk(); // nouvelle demande possible
        mockMvc.perform(as(admin, get("/api/admin/payments?status=FAILED"))).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(as(admin, get("/api/admin/payments?status=PENDING"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void adminRoutesAreForAdminsOnly() throws Exception {
        mockMvc.perform(get("/api/admin/payments")).andExpect(status().isUnauthorized());
        mockMvc.perform(as(user, get("/api/admin/payments"))).andExpect(status().isForbidden());
        mockMvc.perform(as(user, get("/api/admin/users"))).andExpect(status().isForbidden());
        String ref = declareOk();
        mockMvc.perform(as(user, post("/api/admin/payments/" + ref + "/validate"))).andExpect(status().isForbidden());
        enroll(user).andExpect(status().isPaymentRequired());
    }

    @Test
    void statsAndUsers() throws Exception {
        mockMvc.perform(as(admin, post("/api/admin/payments/" + declareOk() + "/validate")));
        mockMvc.perform(as(admin, get("/api/admin/stats")))
                .andExpect(jsonPath("$.utilisateurs").value(2))
                .andExpect(jsonPath("$.demandesEnAttente").value(0))
                .andExpect(jsonPath("$.paiementsValides").value(1))
                .andExpect(jsonPath("$.chiffreAffaires").value(250000));
        mockMvc.perform(as(admin, get("/api/admin/users")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.email=='awa@example.com')].paiementsValides").value(1))
                .andExpect(jsonPath("$[?(@.email=='awa@example.com')].password").doesNotExist());
        mockMvc.perform(as(admin, get("/api/admin/payments?status=NIMPORTE"))).andExpect(status().isBadRequest());
    }
}
