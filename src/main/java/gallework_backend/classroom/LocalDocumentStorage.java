package gallework_backend.classroom;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Stockage des PDF sur le disque du serveur (dossier app.uploads.dir, par défaut ./uploads). Mode par défaut. */
@Component
@ConditionalOnProperty(name = "app.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalDocumentStorage implements DocumentStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalDocumentStorage.class);

    private final Path root;

    public LocalDocumentStorage(@Value("${app.uploads.dir:uploads}") String dir) throws IOException {
        this.root = Path.of(dir, "documents").toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    /** Nom de stockage généré : UUID.pdf. */
    @Override
    public String store(InputStream in) throws IOException {
        String name = UUID.randomUUID() + ".pdf";
        Files.copy(in, resolve(name), StandardCopyOption.REPLACE_EXISTING);
        return name;
    }

    @Override
    public Resource load(String storedName) {
        return new PathResource(resolve(storedName));
    }

    @Override
    public void delete(String storedName) {
        try {
            Files.deleteIfExists(resolve(storedName));
        } catch (IOException e) {
            log.warn("Impossible de supprimer le fichier {} : {}", storedName, e.getMessage());
        }
    }

    private Path resolve(String storedName) {
        Path p = root.resolve(storedName).normalize();
        if (!p.getParent().equals(root)) {
            throw new IllegalArgumentException("Nom de fichier invalide");
        }
        return p;
    }
}
