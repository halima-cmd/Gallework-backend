package gallework_backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.auth.google.GoogleAuthException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import gallework_backend.auth.google.GoogleProfile;
import gallework_backend.auth.google.GoogleTokenVerifier;
import gallework_backend.user.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTests {

    private static final String REGISTER_BODY = """
            {"prenom":"Awa","nom":"Diop","email":"Awa.Diop@Example.com",
             "telephone":"+221770000000","password":"secret123"}
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @MockitoBean private GoogleTokenVerifier googleTokenVerifier;
    @MockitoBean private JavaMailSender mailSender;

    private static final String GOOGLE_BODY = "{\"credential\":\"fake-google-id-token\"}";

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
    }

    /** Inscrit Awa puis se connecte (l'inscription ne renvoie plus de token). */
    private String register() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isCreated());
        String json = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"awa.diop@example.com\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("token").asText();
    }

    /** Attend l'email (envoi asynchrone) et le renvoie. */
    private MimeMessage awaitSentMail() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(3000)).send(captor.capture());
        return captor.getValue();
    }

    /** Texte brut + HTML (décodés) d'un email multipart. */
    private static String contentOf(MimeMessage message) throws Exception {
        message.saveChanges();
        return textOf(message);
    }

    private static String textOf(jakarta.mail.Part part) throws Exception {
        if (part.isMimeType("text/*")) {
            return (String) part.getContent();
        }
        StringBuilder sb = new StringBuilder();
        if (part.getContent() instanceof jakarta.mail.Multipart mp) {
            for (int i = 0; i < mp.getCount(); i++) {
                sb.append(textOf(mp.getBodyPart(i))).append('\n');
            }
        }
        return sb.toString();
    }

    @Test
    void registerCreatesUserWithoutLoggingIn() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").doesNotExist())   // pas de connexion automatique
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("créé avec succès")))
                .andExpect(jsonPath("$.email").value("awa.diop@example.com"))
                .andExpect(jsonPath("$.password").doesNotExist());

        var saved = userRepository.findByEmail("awa.diop@example.com").orElseThrow();
        assertThat(saved.getPassword()).isNotEqualTo("secret123").startsWith("$2");
    }

    @Test
    void registerSendsConfirmationEmail() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isCreated());

        MimeMessage mail = awaitSentMail();
        assertThat(mail.getAllRecipients()).extracting(Object::toString).containsExactly("awa.diop@example.com");
        assertThat(mail.getSubject()).isEqualTo("Votre compte GalleWork Sports a été créé");
        String body = contentOf(mail);
        assertThat(body).contains("Awa").contains("créé avec succès").contains("/login");
        assertThat(body).doesNotContain("secret123"); // jamais le mot de passe dans l'email
    }

    @Test
    void failedRegistrationSendsNoEmail() throws Exception {
        register();
        verify(mailSender, timeout(3000)).send(any(MimeMessage.class));
        clearInvocations(mailSender);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isConflict());
        Thread.sleep(300);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void smtpFailureDoesNotBreakRegistration() throws Exception {
        doThrow(new MailSendException("SMTP en panne")).when(mailSender).send(any(MimeMessage.class));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isCreated());
        assertThat(userRepository.existsByEmail("awa.diop@example.com")).isTrue();
    }

    @Test
    void registerRejectsDuplicateEmail() throws Exception {
        register();
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors.email").exists());
    }

    @Test
    void registerValidatesFields() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prenom\":\"\",\"nom\":\"X\",\"email\":\"pas-un-email\",\"telephone\":\"1\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.prenom").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void loginWithGoodCredentialsReturnsToken() throws Exception {
        register();
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"awa.diop@example.com\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.prenom").value("Awa"));
    }

    @Test
    void loginWithBadPasswordReturns401() throws Exception {
        register();
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"awa.diop@example.com\",\"password\":\"mauvais\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email ou mot de passe incorrect."));
    }

    @Test
    void meRequiresValidToken() throws Exception {
        String token = register();

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer token.invalide.xx"))
                .andExpect(status().isUnauthorized());

        String json = mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode me = objectMapper.readTree(json);
        assertThat(me.get("email").asText()).isEqualTo("awa.diop@example.com");
    }

    @Test
    void googleLoginCreatesAccountWithoutPassword() throws Exception {
        when(googleTokenVerifier.verify("fake-google-id-token"))
                .thenReturn(new GoogleProfile("g-1", "moussa@gmail.com", "Moussa", "Sall"));

        mockMvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(GOOGLE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("ROLE_USER"))
                .andExpect(jsonPath("$.user.nomComplet").value("Moussa Sall"));

        assertThat(contentOf(awaitSentMail())).contains("Moussa").contains("Google");

        var saved = userRepository.findByEmail("moussa@gmail.com").orElseThrow();
        assertThat(saved.getGoogleId()).isEqualTo("g-1");
        assertThat(saved.getPassword()).isNull();

        // 2e connexion Google : même compte, pas de doublon
        mockMvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(GOOGLE_BODY))
                .andExpect(status().isOk());
        assertThat(userRepository.count()).isEqualTo(1);

        // Un compte Google sans mot de passe ne peut pas se connecter par mot de passe
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"moussa@gmail.com\",\"password\":\"nimportequoi\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void googleLoginLinksExistingEmailAccount() throws Exception {
        register(); // awa.diop@example.com avec mot de passe
        when(googleTokenVerifier.verify("fake-google-id-token"))
                .thenReturn(new GoogleProfile("g-awa", "awa.diop@example.com", "Awa", "Diop"));

        mockMvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(GOOGLE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("awa.diop@example.com"));

        var user = userRepository.findByEmail("awa.diop@example.com").orElseThrow();
        assertThat(user.getGoogleId()).isEqualTo("g-awa");
        // un seul email : celui de l'inscription d'origine, pas de "compte créé" pour une simple liaison
        Thread.sleep(300);
        verify(mailSender, times(1)).send(any(MimeMessage.class));
        assertThat(userRepository.count()).isEqualTo(1);

        // Le mot de passe fonctionne toujours
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"awa.diop@example.com\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void googleLoginWithInvalidTokenReturns401() throws Exception {
        when(googleTokenVerifier.verify("fake-google-id-token")).thenThrow(GoogleAuthException.invalid());
        mockMvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(GOOGLE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").exists());
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void adminRoutesForbiddenForRegularUser() throws Exception {
        String token = register();
        mockMvc.perform(get("/api/admin/anything").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
