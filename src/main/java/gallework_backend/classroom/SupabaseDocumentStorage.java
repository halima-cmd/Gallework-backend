package gallework_backend.classroom;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Stockage des PDF dans Supabase Storage (bucket privé), via son API REST.
 * Les fichiers survivent aux redéploiements du serveur (le disque de Render est effacé à chaque fois).
 * Activé par {@code app.storage.type=supabase} ; la clé est la clé secrète (service_role) du projet,
 * utilisée uniquement côté serveur.
 */
@Component
@ConditionalOnProperty(name = "app.storage.type", havingValue = "supabase")
public class SupabaseDocumentStorage implements DocumentStorage {

    private static final Logger log = LoggerFactory.getLogger(SupabaseDocumentStorage.class);
    /** Noms générés par {@link #store} : jamais de chemin fourni par l'utilisateur. */
    private static final Pattern STORED_NAME = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf");

    private final RestClient http;
    private final String bucket;

    public SupabaseDocumentStorage(@Value("${app.storage.supabase.url:}") String url,
                                   @Value("${app.storage.supabase.key:}") String key,
                                   @Value("${app.storage.supabase.bucket:documents}") String bucket) {
        if (!StringUtils.hasText(url) || !StringUtils.hasText(key)) {
            throw new IllegalStateException(
                    "Stockage Supabase : SUPABASE_URL et SUPABASE_SERVICE_KEY sont obligatoires (ou STORAGE_TYPE=local).");
        }
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(10_000);
        timeouts.setReadTimeout(60_000);
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(url.replaceAll("/+$", "") + "/storage/v1")
                .requestFactory(timeouts)
                .defaultHeader("apikey", key);
        // Ancienne clé service_role (JWT) : aussi en Authorization. Nouvelle clé "sb_secret_…" : apikey suffit.
        if (key.startsWith("eyJ")) {
            builder.defaultHeader("Authorization", "Bearer " + key);
        }
        this.http = builder.build();
        this.bucket = bucket;
    }

    /** Crée le bucket privé au démarrage s'il n'existe pas (sans bloquer le démarrage en cas d'échec). */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureBucket() {
        try {
            http.get().uri("/bucket/{id}", bucket).retrieve().toBodilessEntity();
            log.info("Stockage des PDF : Supabase Storage, bucket « {} ».", bucket);
        } catch (RestClientResponseException notFound) {
            try {
                http.post().uri("/bucket").contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("id", bucket, "name", bucket, "public", false,
                                "allowed_mime_types", new String[] {"application/pdf"},
                                "file_size_limit", 20 * 1024 * 1024))
                        .retrieve().toBodilessEntity();
                log.info("Bucket privé « {} » créé dans Supabase Storage.", bucket);
            } catch (RestClientResponseException e) {
                log.error("Impossible de créer le bucket « {} » dans Supabase Storage ({} : {}). "
                        + "Créez-le à la main (privé) ou vérifiez SUPABASE_SERVICE_KEY.", bucket, e.getStatusCode(),
                        e.getResponseBodyAsString());
            }
        } catch (RuntimeException e) {
            log.error("Supabase Storage injoignable : {}", e.getMessage());
        }
    }

    @Override
    public String store(InputStream in) throws IOException {
        String name = UUID.randomUUID() + ".pdf";
        byte[] bytes = in.readAllBytes(); // 20 Mo maximum (vérifié avant)
        try {
            http.post().uri("/object/{bucket}/{name}", bucket, name)
                    .contentType(MediaType.APPLICATION_PDF)
                    .header("x-upsert", "false")
                    .body(bytes)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            log.error("Envoi du PDF vers Supabase Storage refusé ({}) : {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new IOException("Supabase Storage : envoi refusé (" + e.getStatusCode() + ")", e);
        } catch (RuntimeException e) {
            throw new IOException("Supabase Storage injoignable", e);
        }
        return name;
    }

    @Override
    public Resource load(String storedName) {
        check(storedName);
        try {
            byte[] bytes = http.get().uri("/object/authenticated/{bucket}/{name}", bucket, storedName)
                    .retrieve().body(byte[].class);
            return new ByteArrayResource(bytes == null ? new byte[0] : bytes);
        } catch (RestClientResponseException e) {
            // Storage répond 400 ou 404 pour un objet absent
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value() || e.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()) {
                log.warn("PDF {} introuvable dans Supabase Storage.", storedName);
                return MISSING;
            }
            throw new IllegalStateException("Supabase Storage : lecture impossible (" + e.getStatusCode() + ")", e);
        }
    }

    @Override
    public void delete(String storedName) {
        try {
            check(storedName);
            http.delete().uri("/object/{bucket}/{name}", bucket, storedName).retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("Impossible de supprimer le PDF {} de Supabase Storage : {}", storedName, e.getMessage());
        }
    }

    private static void check(String storedName) {
        if (storedName == null || !STORED_NAME.matcher(storedName).matches()) {
            throw new IllegalArgumentException("Nom de fichier invalide");
        }
    }

    private static final Resource MISSING = new AbstractResource() {
        @Override
        public boolean exists() {
            return false;
        }

        @Override
        public String getDescription() {
            return "PDF absent de Supabase Storage";
        }

        @Override
        public InputStream getInputStream() throws IOException {
            throw new IOException(getDescription());
        }
    };
}
