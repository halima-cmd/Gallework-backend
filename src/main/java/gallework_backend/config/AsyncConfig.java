package gallework_backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Active @Async (envoi des emails hors du thread de la requête HTTP) et @Scheduled (rappels de séance). */
@Configuration
@EnableAsync
@EnableScheduling
public class AsyncConfig {
}
