package gallework_backend.classroom;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.core.io.Resource;

/**
 * Stockage des PDF déposés par les professeurs. Choisi par {@code app.storage.type} :
 * {@code local} (disque du serveur, par défaut) ou {@code supabase} (Supabase Storage, pour la production).
 */
public interface DocumentStorage {

    /** Enregistre le flux (PDF déjà vérifié) et renvoie le nom de stockage généré. */
    String store(InputStream in) throws IOException;

    /** Le fichier ; {@link Resource#exists()} vaut false s'il est introuvable. */
    Resource load(String storedName);

    /** Supprime le fichier ; n'échoue jamais (un fichier orphelin est seulement journalisé). */
    void delete(String storedName);
}
