package gallework_backend.classroom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Stockage Supabase contre un faux serveur Storage (API REST /storage/v1). */
class SupabaseDocumentStorageTests {

    private static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);

    private HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<String> apiKeys = new CopyOnWriteArrayList<>();
    private volatile boolean bucketExists;
    private String url;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1", this::handle);
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath().substring("/storage/v1".length());
        calls.add(method + " " + path);
        apiKeys.add(String.valueOf(ex.getRequestHeaders().getFirst("apikey")));
        byte[] body = ex.getRequestBody().readAllBytes();
        int status;
        byte[] out = new byte[0];
        if (path.equals("/bucket/documents") && method.equals("GET")) {
            status = bucketExists ? 200 : 404;
        } else if (path.equals("/bucket") && method.equals("POST")) {
            bucketExists = true;
            status = 200;
        } else if (path.startsWith("/object/documents/") && method.equals("POST")) {
            objects.put(path.substring("/object/documents/".length()), body);
            status = 200;
        } else if (path.startsWith("/object/authenticated/documents/") && method.equals("GET")) {
            out = objects.get(path.substring("/object/authenticated/documents/".length()));
            status = out == null ? 400 : 200;
            if (out == null) {
                out = "{\"error\":\"not_found\"}".getBytes(StandardCharsets.UTF_8);
            }
        } else if (path.startsWith("/object/documents/") && method.equals("DELETE")) {
            objects.remove(path.substring("/object/documents/".length()));
            status = 200;
        } else {
            status = 500;
        }
        ex.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
        if (out.length > 0) {
            ex.getResponseBody().write(out);
        }
        ex.close();
    }

    @Test
    void storeLoadDelete() throws Exception {
        SupabaseDocumentStorage storage = new SupabaseDocumentStorage(url, "sb_secret_test", "documents");
        String name = storage.store(new ByteArrayInputStream(PDF));
        assertThat(name).matches("[0-9a-f-]{36}\\.pdf");
        assertThat(objects.get(name)).isEqualTo(PDF);
        assertThat(apiKeys).allMatch("sb_secret_test"::equals);

        Resource r = storage.load(name);
        assertThat(r.exists()).isTrue();
        assertThat(r.getContentAsByteArray()).isEqualTo(PDF);

        storage.delete(name);
        assertThat(objects).isEmpty();
        assertThat(storage.load(name).exists()).isFalse();
    }

    @Test
    void createsPrivateBucketOnlyWhenMissing() {
        SupabaseDocumentStorage storage = new SupabaseDocumentStorage(url, "sb_secret_test", "documents");
        storage.ensureBucket();
        assertThat(calls).containsExactly("GET /bucket/documents", "POST /bucket");
        calls.clear();
        storage.ensureBucket();
        assertThat(calls).containsExactly("GET /bucket/documents");
    }

    @Test
    void rejectsForeignNamesAndMissingConfig() {
        SupabaseDocumentStorage storage = new SupabaseDocumentStorage(url, "sb_secret_test", "documents");
        assertThatThrownBy(() -> storage.load("../secret.pdf")).isInstanceOf(IllegalArgumentException.class);
        assertThat(calls).isEmpty();
        assertThatThrownBy(() -> new SupabaseDocumentStorage("", "", "documents")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void uploadFailureIsReported() {
        SupabaseDocumentStorage storage = new SupabaseDocumentStorage(url, "sb_secret_test", "autre-bucket");
        assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(PDF))).isInstanceOf(IOException.class);
    }
}
