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
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Stockage des PDF sur le disque du serveur (dossier app.uploads.dir, par défaut ./uploads). */
@Component
public class DocumentStorage {

    private static final Logger log = LoggerFactory.getLogger(DocumentStorage.class);

    private final Path root;

    public DocumentStorage(@Value("${app.uploads.dir:uploads}") String dir) throws IOException {
        this.root = Path.of(dir, "documents").toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    /** Enregistre le flux et renvoie le nom de stockage généré (UUID.pdf). */
    public String store(InputStream in) throws IOException {
        String name = UUID.randomUUID() + ".pdf";
        Files.copy(in, resolve(name), StandardCopyOption.REPLACE_EXISTING);
        return name;
    }

    public Resource load(String storedName) {
        return new PathResource(resolve(storedName));
    }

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
