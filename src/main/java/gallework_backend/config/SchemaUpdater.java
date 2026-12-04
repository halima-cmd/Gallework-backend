package gallework_backend.config;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import gallework_backend.formation.Formation;
import gallework_backend.formation.FormationModule;
import gallework_backend.formation.FormationRepository;
import gallework_backend.user.Role;
import lombok.RequiredArgsConstructor;

/**
 * Ajustements de schéma que "ddl-auto=update" ne sait pas faire (en attendant des migrations Flyway).
 * Idempotent, exécuté à chaque démarrage, avant l'import des formations.
 * - PostgreSQL : la contrainte CHECK de users.role créée par Hibernate ne connaît que les rôles de l'époque ;
 *   elle est recréée avec tous les rôles de {@link Role} (sinon impossible d'enregistrer un professeur).
 * - Modules créés avant l'ajout de leur code stable : un code leur est attribué.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class SchemaUpdater implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaUpdater.class);
    private static final String CODE_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final FormationRepository formationRepository;
    private final TransactionTemplate tx;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String product;
        try (var c = dataSource.getConnection()) {
            product = c.getMetaData().getDatabaseProductName();
        }
        if ("PostgreSQL".equalsIgnoreCase(product)) {
            updateRoleConstraint();
        }
        tx.executeWithoutResult(status -> backfillModuleCodes());
    }

    private void updateRoleConstraint() {
        String expected = Arrays.stream(Role.values()).map(r -> "'" + r.name() + "'").collect(Collectors.joining(", "));
        String current = jdbc.query("select pg_get_constraintdef(oid) from pg_constraint "
                + "where conrelid = 'users'::regclass and conname = 'users_role_check'",
                rs -> rs.next() ? rs.getString(1) : null);
        boolean upToDate = current != null && Arrays.stream(Role.values()).allMatch(r -> current.contains("'" + r.name() + "'"));
        if (!upToDate) {
            jdbc.execute("alter table users drop constraint if exists users_role_check");
            jdbc.execute("alter table users add constraint users_role_check check (role in (" + expected + "))");
            log.info("Contrainte users_role_check mise à jour : {}", expected);
        }
    }

    private void backfillModuleCodes() {
        int count = 0;
        for (Formation f : formationRepository.findAll()) {
            Set<String> used = new HashSet<>();
            f.getModules().stream().map(FormationModule::getCode).filter(c -> c != null).forEach(used::add);
            f.allLessons().forEach(l -> used.add(l.getCode()));
            for (FormationModule m : f.getModules()) {
                if (m.getCode() == null) {
                    String code;
                    do {
                        StringBuilder sb = new StringBuilder("m-");
                        for (int i = 0; i < 8; i++) {
                            sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
                        }
                        code = sb.toString();
                    } while (!used.add(code));
                    m.setCode(code);
                    count++;
                }
            }
        }
        if (count > 0) {
            log.info("{} modules ont reçu un code stable", count);
        }
    }
}
