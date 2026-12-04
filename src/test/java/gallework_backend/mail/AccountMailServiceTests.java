package gallework_backend.mail;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import gallework_backend.auth.UserRegisteredEvent;
import gallework_backend.classroom.SessionReminderEvent;
import static org.assertj.core.api.Assertions.assertThat;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

class AccountMailServiceTests {

    @SuppressWarnings("unchecked")
    private static ObjectProvider<JavaMailSender> providerOf(JavaMailSender sender) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return provider;
    }

    private static final UserRegisteredEvent EVENT = new UserRegisteredEvent("awa@example.com", "Awa", false);

    /** Cas réel du bug : MAIL_HOST non défini mais JavaMailSender créé par Spring Boot. */
    @Test
    void blankHostDoesNotTryToSend() {
        JavaMailSender sender = mock(JavaMailSender.class);
        new AccountMailService(providerOf(sender), "", "from@test.local", "http://localhost:5173")
                .onUserRegistered(EVENT);
        verify(sender, never()).send(any(MimeMessage.class));
    }

    @Test
    void configuredHostSends() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        new AccountMailService(providerOf(sender), "smtp.gmail.com", "from@test.local", "http://localhost:5173")
                .onUserRegistered(EVENT);
        verify(sender).send(any(MimeMessage.class));
    }

    @Test
    void sessionReminderContent() {
        AccountMailService service = new AccountMailService(providerOf(null), "", "from@test.local", "http://localhost:5173");
        Instant start = Instant.parse("2026-12-09T18:00:00Z"); // 18:00 à Dakar (UTC+0)
        SessionReminderEvent learner = new SessionReminderEvent(SessionReminderEvent.Kind.VEILLE, false, "m@example.com",
                "Moussa", 105L, "Coaching en direct", 0, "Lire le jeu", start, 90, "Ibrahima Diallo");

        String[] mail = service.buildReminder(learner, Instant.parse("2026-12-08T17:00:00Z"));
        assertThat(mail[0]).isEqualTo("Rappel : séance en visio demain (mercredi 9 décembre) à 18:00 – Coaching en direct");
        assertThat(mail[1]).contains("Bonjour Moussa", "« Étape 1 · Lire le jeu »", "durée : 1 h 30", "avec Ibrahima Diallo",
                "Rejoindre la séance", "http://localhost:5173/learn/105");
        assertThat(mail[2]).contains("http://localhost:5173/learn/105", "Acc&eacute;der au cours"); // accents encodés en entités HTML

        SessionReminderEvent teacher = new SessionReminderEvent(SessionReminderEvent.Kind.BIENTOT, true, "p@example.com",
                "Ibrahima", 105L, "Coaching en direct", 0, "Lire le jeu", start, 90, "Ibrahima Diallo");
        String[] t = service.buildReminder(teacher, Instant.parse("2026-12-09T17:00:00Z"));
        assertThat(t[0]).isEqualTo("Votre séance en visio commence à 18:00 – Coaching en direct");
        assertThat(t[1]).contains("Vous animez", "aujourd'hui à 18:00", "/professeur/formations/105", "supports PDF");
        // Pas d'injection HTML via les champs saisis
        SessionReminderEvent evil = new SessionReminderEvent(SessionReminderEvent.Kind.VEILLE, false, "m@example.com",
                "<b>x</b>", 105L, "<script>", 0, "t", start, 30, null);
        assertThat(service.buildReminder(evil, Instant.parse("2026-12-01T10:00:00Z"))[2]).doesNotContain("<script>", "<b>x</b>");
    }

    @Test
    void teacherInvitationContainsCredentialsAndFormations() {
        AccountMailService service = new AccountMailService(providerOf(null), "", "from@test.local", "http://localhost:5173");
        String[] mail = service.buildTeacherInvitation(new gallework_backend.admin.TeacherInvitedEvent(
                "awa@example.com", "Awa", "Abc23defGH45", java.util.List.of("Coaching", "<b>Arbitrage</b>"), false));
        assertThat(mail[0]).isEqualTo("Votre compte professeur GalleWork Sports");
        assertThat(mail[1]).contains("awa@example.com", "Abc23defGH45", "« Coaching »", "http://localhost:5173/login",
                "première connexion");
        assertThat(mail[2]).contains("Abc23defGH45").doesNotContain("<b>Arbitrage</b>");
    }
}
