package gallework_backend.formation;

import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import gallework_backend.formation.FormationDtos.FormationRequest;
import lombok.RequiredArgsConstructor;

/**
 * Au premier démarrage (table formations vide), importe les formations de classpath:seed/formations.json
 * (l'ancien catalogue du front), avec leurs identifiants et codes de leçon d'origine.
 * Ensuite, les formations se gèrent uniquement depuis le back-office. Désactivable : app.formations.seed=false.
 */
@Component
@RequiredArgsConstructor
public class FormationSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FormationSeeder.class);

    private final FormationRepository formationRepository;
    private final FormationService formationService;
    private final ObjectMapper objectMapper;

    @Value("${app.formations.seed:true}")
    private boolean enabled;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled || formationRepository.count() > 0) {
            return;
        }
        try (InputStream in = new ClassPathResource("seed/formations.json").getInputStream()) {
            JsonNode list = objectMapper.readTree(in);
            for (JsonNode node : list) {
                formationService.createWithId(node.get("id").asLong(), objectMapper.treeToValue(node, FormationRequest.class));
            }
            log.info("{} formations importées depuis seed/formations.json", list.size());
        }
    }
}
