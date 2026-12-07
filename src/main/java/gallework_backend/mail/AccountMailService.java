package gallework_backend.mail;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import gallework_backend.admin.LearnerInvitedEvent;
import gallework_backend.admin.TeacherInvitedEvent;
import gallework_backend.auth.UserRegisteredEvent;
import gallework_backend.classroom.SessionReminderEvent;
import gallework_backend.payment.PaymentReviewedEvent;
import jakarta.mail.internet.MimeMessage;

/**
 * Envoie l'email "compte créé avec succès".
 * - Déclenché seulement APRÈS le commit (le compte existe vraiment en base).
 * - Asynchrone : un SMTP lent ou en panne ne bloque ni ne fait échouer l'inscription.
 * - Sans SMTP configuré (MAIL_HOST vide), l'email est écrit dans les logs.
 */
@Service
public class AccountMailService {

    private static final Logger log = LoggerFactory.getLogger(AccountMailService.class);
    static final String SUBJECT = "Votre compte GalleWork Sports a été créé";

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String mailHost;
    private final String from;
    private final String frontUrl;
    /** Fuseau des heures écrites dans les emails (Sénégal par défaut). */
    private final ZoneId zone;

    @Autowired
    public AccountMailService(ObjectProvider<JavaMailSender> mailSender,
                              @Value("${spring.mail.host:}") String mailHost,
                              @Value("${app.mail.from}") String from,
                              @Value("${app.front-url}") String frontUrl,
                              @Value("${app.timezone:Africa/Dakar}") String zone) {
        this.mailSender = mailSender;
        this.mailHost = mailHost;
        this.from = from;
        this.frontUrl = frontUrl.replaceAll("/+$", "");
        this.zone = ZoneId.of(zone);
    }

    AccountMailService(ObjectProvider<JavaMailSender> mailSender, String mailHost, String from, String frontUrl) {
        this(mailSender, mailHost, from, frontUrl, "Africa/Dakar");
    }

    /**
     * Spring Boot crée un JavaMailSender dès que la clé spring.mail.host existe, même vide
     * (MAIL_HOST non défini) : il faut donc aussi vérifier que l'hôte est renseigné.
     */
    private JavaMailSender configuredSender() {
        return StringUtils.hasText(mailHost) ? mailSender.getIfAvailable() : null;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserRegistered(UserRegisteredEvent event) {
        send(event.email(), SUBJECT, buildText(event), buildHtml(event));
    }

    /** Validation ou refus d'une demande de paiement par un admin. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentReviewed(PaymentReviewedEvent e) {
        String subject = e.validated()
                ? "Votre accès à « " + e.formationTitle() + " » est validé"
                : "Votre demande d'accès à « " + e.formationTitle() + " »";
        String body = e.validated()
                ? "Votre paiement a été validé par notre équipe. Vous pouvez dès maintenant suivre la formation « "
                  + e.formationTitle() + " »."
                : "Nous n'avons pas pu valider votre paiement pour la formation « " + e.formationTitle() + " »."
                  + (e.note() != null ? " Motif : " + e.note() : "")
                  + " Vous pouvez envoyer une nouvelle demande depuis la page de la formation ou nous contacter.";
        String link = e.validated() ? frontUrl + "/apprenant/formations" : frontUrl + "/formations";
        String text = "Bonjour " + e.prenom() + ",\n\n" + body + "\n\n" + link + "\n\nL'équipe GalleWork Sports\n";
        String html = wrapHtml("<p>Bonjour " + HtmlUtils.htmlEscape(e.prenom()) + ",</p><p>" + HtmlUtils.htmlEscape(body)
                + "</p>", e.validated() ? "Accéder à mes formations" : "Voir les formations", link);
        send(e.email(), subject, text, html);
    }

    /** Identifiants d'un professeur créé par un admin (ou nouveau mot de passe provisoire). */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTeacherInvited(TeacherInvitedEvent e) {
        String[] mail = buildTeacherInvitation(e);
        send(e.email(), mail[0], mail[1], mail[2]);
    }

    /** [sujet, texte, html] de l'email d'accès professeur. */
    String[] buildTeacherInvitation(TeacherInvitedEvent e) {
        String subject = e.reset() ? "Votre nouveau mot de passe provisoire GalleWork Sports"
                : "Votre compte professeur GalleWork Sports";
        String intro = e.reset()
                ? "Un administrateur a réinitialisé le mot de passe de votre compte professeur."
                : "Un administrateur vous a créé un compte professeur sur GalleWork Sports.";
        String formations = e.formationTitles().isEmpty()
                ? "Aucune formation ne vous est encore affectée : l'administrateur vous en affectera bientôt."
                : "Formation" + (e.formationTitles().size() > 1 ? "s" : "") + " qui vous "
                  + (e.formationTitles().size() > 1 ? "sont affectées" : "est affectée") + " : "
                  + String.join(", ", e.formationTitles().stream().map(t -> "« " + t + " »").toList()) + ".";
        String next = "À votre première connexion, vous choisirez votre propre mot de passe, "
                + "puis vous pourrez planifier les séances en visio de chaque étape et déposer vos supports PDF.";
        String link = frontUrl + "/login";
        String text = "Bonjour " + e.prenom() + ",\n\n" + intro + "\n\nEmail : " + e.email()
                + "\nMot de passe provisoire : " + e.temporaryPassword() + "\n\n" + formations + "\n\n" + next
                + "\n\nSe connecter : " + link + "\n\nL'équipe GalleWork Sports\n";
        String html = wrapHtml("<p>Bonjour " + HtmlUtils.htmlEscape(e.prenom()) + ",</p><p>" + HtmlUtils.htmlEscape(intro)
                + "</p><p style=\"background:#f3f4f6;padding:12px 16px;border-radius:8px\">Email : <strong>"
                + HtmlUtils.htmlEscape(e.email()) + "</strong><br>Mot de passe provisoire : <strong style=\"font-family:monospace\">"
                + HtmlUtils.htmlEscape(e.temporaryPassword()) + "</strong></p><p>" + HtmlUtils.htmlEscape(formations)
                + "</p><p>" + HtmlUtils.htmlEscape(next) + "</p>", "Se connecter", link);
        return new String[] {subject, text, html};
    }

    /** Identifiants d'un apprenant dont le compte a été créé par un admin. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLearnerInvited(LearnerInvitedEvent e) {
        String[] mail = buildLearnerInvitation(e);
        send(e.email(), mail[0], mail[1], mail[2]);
    }

    /** [sujet, texte, html] de l'email d'accès apprenant. */
    String[] buildLearnerInvitation(LearnerInvitedEvent e) {
        String subject = "Votre compte GalleWork Sports";
        String intro = "Un administrateur vous a créé un compte apprenant sur GalleWork Sports.";
        String next = "À votre première connexion, vous choisirez votre propre mot de passe, "
                + "puis vous pourrez vous inscrire aux formations et les suivre depuis votre espace.";
        String link = frontUrl + "/login";
        String text = "Bonjour " + e.prenom() + ",\n\n" + intro + "\n\nEmail : " + e.email()
                + "\nMot de passe provisoire : " + e.temporaryPassword() + "\n\n" + next
                + "\n\nSe connecter : " + link + "\n\nL'équipe GalleWork Sports\n";
        String html = wrapHtml("<p>Bonjour " + HtmlUtils.htmlEscape(e.prenom()) + ",</p><p>" + HtmlUtils.htmlEscape(intro)
                + "</p><p style=\"background:#f3f4f6;padding:12px 16px;border-radius:8px\">Email : <strong>"
                + HtmlUtils.htmlEscape(e.email()) + "</strong><br>Mot de passe provisoire : <strong style=\"font-family:monospace\">"
                + HtmlUtils.htmlEscape(e.temporaryPassword()) + "</strong></p><p>" + HtmlUtils.htmlEscape(next) + "</p>",
                "Se connecter", link);
        return new String[] {subject, text, html};
    }

    /** Rappel d'une séance en visio (la veille ou 1 h avant), pour un apprenant ou un professeur. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSessionReminder(SessionReminderEvent e) {
        String[] mail = buildReminder(e, Instant.now());
        send(e.email(), mail[0], mail[1], mail[2]);
    }

    /** [sujet, texte, html] du rappel ; {@code now} sert à écrire « aujourd'hui » / « demain ». */
    String[] buildReminder(SessionReminderEvent e, Instant now) {
        String when = describeWhen(e.startsAt(), now);
        String time = ZonedDateTime.ofInstant(e.startsAt(), zone).format(DateTimeFormatter.ofPattern("HH:mm"));
        String step = "Étape " + (e.moduleIndex() + 1) + " · " + e.moduleTitle();
        String duration = durationLabel(e.durationMinutes());
        String subject;
        String intro;
        String howTo;
        String buttonLabel;
        String link;
        if (e.teacher()) {
            subject = (e.kind() == SessionReminderEvent.Kind.VEILLE ? "Rappel : vous animez une séance en visio " + when
                    : "Votre séance en visio commence à " + time) + " – " + e.formationTitle();
            intro = "Vous animez la séance en visio « " + step + " » de la formation « " + e.formationTitle() + " » "
                    + when + " (durée : " + duration + ").";
            howTo = "Ouvrez la salle depuis votre espace professeur, dès 1 h avant le début. "
                    + "Entrez en premier : Jitsi peut vous demander de vous connecter (Google ou GitHub) pour lancer la réunion. "
                    + "Après la séance, pensez à déposer vos supports PDF.";
            buttonLabel = "Ouvrir mon espace professeur";
            link = frontUrl + "/professeur/formations/" + e.formationId();
        } else {
            subject = (e.kind() == SessionReminderEvent.Kind.VEILLE ? "Rappel : séance en visio " + when
                    : "Votre séance en visio commence à " + time) + " – " + e.formationTitle();
            intro = "Petit rappel : la séance en visio « " + step + " » de la formation « " + e.formationTitle()
                    + " » a lieu " + when + " (durée : " + duration + ")"
                    + (StringUtils.hasText(e.teacherNames()) ? ", avec " + e.teacherNames() : "") + ".";
            howTo = "Ouvrez votre cours sur GalleWork Sports et cliquez sur « Rejoindre la séance » : "
                    + "la salle ouvre 15 minutes avant le début. "
                    + "Les supports PDF du professeur vous attendront ensuite dans « Mes documents ».";
            buttonLabel = "Accéder au cours";
            link = frontUrl + "/learn/" + e.formationId();
        }
        String text = "Bonjour " + e.prenom() + ",\n\n" + intro + "\n\n" + howTo + "\n\n" + buttonLabel + " : " + link
                + "\n\nL'équipe GalleWork Sports\n";
        String html = wrapHtml("<p>Bonjour " + HtmlUtils.htmlEscape(e.prenom()) + ",</p><p>" + HtmlUtils.htmlEscape(intro)
                + "</p><p>" + HtmlUtils.htmlEscape(howTo) + "</p>", buttonLabel, link);
        return new String[] {subject, text, html};
    }

    /** « aujourd'hui à 18:00 », « demain (mardi 2 décembre) à 18:00 » ou « mardi 2 décembre à 18:00 ». */
    String describeWhen(Instant start, Instant now) {
        ZonedDateTime s = ZonedDateTime.ofInstant(start, zone);
        LocalDate today = ZonedDateTime.ofInstant(now, zone).toLocalDate();
        String time = s.format(DateTimeFormatter.ofPattern("HH:mm"));
        String date = s.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH));
        if (s.toLocalDate().equals(today)) {
            return "aujourd'hui à " + time;
        }
        if (s.toLocalDate().equals(today.plusDays(1))) {
            return "demain (" + date + ") à " + time;
        }
        return date + " à " + time;
    }

    private static String durationLabel(int minutes) {
        if (minutes < 60) {
            return minutes + " min";
        }
        return minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + String.format("%02d", minutes % 60));
    }

    /** Envoi commun : journalise au lieu d'envoyer si le SMTP n'est pas configuré ; n'échoue jamais. */
    private void send(String to, String subject, String text, String html) {
        JavaMailSender sender = configuredSender();
        if (sender == null) {
            log.warn("SMTP non configuré (MAIL_HOST vide) : email NON envoyé à {}.\n--- Sujet : {}\n{}", to, subject, text);
            return;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, html);
            sender.send(message);
            log.info("Email « {} » envoyé à {}", subject, to);
        } catch (Exception ex) {
            log.error("Échec de l'envoi de l'email « {} » à {} : {}", subject, to, ex.getMessage());
        }
    }

    private String wrapHtml(String content, String buttonLabel, String buttonUrl) {
        return """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:0 auto;color:#1f2937">
                  <div style="background:#0d2045;padding:24px;border-radius:8px 8px 0 0">
                    <h1 style="color:#ffffff;font-size:20px;margin:0">GalleWork Sports</h1>
                  </div>
                  <div style="border:1px solid #e5e7eb;border-top:none;padding:24px;border-radius:0 0 8px 8px">
                    %s
                    <p style="text-align:center;margin:28px 0">
                      <a href="%s" style="background:#2563eb;color:#ffffff;text-decoration:none;
                         padding:12px 24px;border-radius:8px;font-weight:bold">%s</a>
                    </p>
                    <p>L'équipe GalleWork Sports</p>
                  </div>
                </div>
                """.formatted(content, HtmlUtils.htmlEscape(buttonUrl), HtmlUtils.htmlEscape(buttonLabel));
    }

    String buildText(UserRegisteredEvent e) {
        String connexion = e.viaGoogle()
                ? "Vous pouvez vous connecter avec le bouton « Se connecter avec Google »."
                : "Vous pouvez maintenant vous connecter avec votre adresse email (" + e.email()
                  + ") et le mot de passe choisi lors de l'inscription.";
        return """
                Bonjour %s,

                Votre compte GalleWork Sports a été créé avec succès.

                %s

                Se connecter : %s/login

                Si vous n'êtes pas à l'origine de cette inscription, ignorez cet email \
                ou contactez notre support.

                L'équipe GalleWork Sports
                """.formatted(e.prenom(), connexion, frontUrl);
    }

    String buildHtml(UserRegisteredEvent e) {
        String prenom = HtmlUtils.htmlEscape(e.prenom());
        String email = HtmlUtils.htmlEscape(e.email());
        String connexion = e.viaGoogle()
                ? "Vous pouvez vous connecter avec le bouton <strong>« Se connecter avec Google »</strong>."
                : "Vous pouvez maintenant vous connecter avec votre adresse email <strong>" + email
                  + "</strong> et le mot de passe choisi lors de l'inscription.";
        return """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:0 auto;color:#1f2937">
                  <div style="background:#0d2045;padding:24px;border-radius:8px 8px 0 0">
                    <h1 style="color:#ffffff;font-size:20px;margin:0">GalleWork Sports</h1>
                  </div>
                  <div style="border:1px solid #e5e7eb;border-top:none;padding:24px;border-radius:0 0 8px 8px">
                    <p>Bonjour %s,</p>
                    <p>Votre compte <strong>GalleWork Sports</strong> a été créé avec succès.</p>
                    <p>%s</p>
                    <p style="text-align:center;margin:28px 0">
                      <a href="%s/login" style="background:#2563eb;color:#ffffff;text-decoration:none;
                         padding:12px 24px;border-radius:8px;font-weight:bold">Se connecter</a>
                    </p>
                    <p style="font-size:12px;color:#6b7280">Si vous n'êtes pas à l'origine de cette inscription,
                      ignorez cet email ou contactez notre support.</p>
                    <p>L'équipe GalleWork Sports</p>
                  </div>
                </div>
                """.formatted(prenom, connexion, HtmlUtils.htmlEscape(frontUrl));
    }
}
