package com.ragkb.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.config.RerankerProperties;

/**
 * Protocol tests for the reranker clients. A tiny local HTTP server captures the request body,
 * Authorization header and path, then answers with a canned response so the request shape and
 * response parsing of each provider are verified without any external service.
 */
class RerankerClientTest {

    @Test
    void tiebreakSendsFlatRequestAndSortsHits() throws Exception {
        try (FakeRerankServer server = new FakeRerankServer(200,
                "{\"results\":[{\"index\":1,\"relevance_score\":0.42},{\"index\":0,\"relevance_score\":0.9}]}")) {
            RerankerProperties props = new RerankerProperties();
            RerankerClient client = new TiebreakRerankerClient(
                    "local", props, server.url("/v1/rerank"), props.resolvedModel(), "", false);

            assertTrue(client.isConfigured());
            assertEquals("local", client.provider());
            assertEquals("qllama/bge-reranker-v2-m3", client.model());
            assertFalse(client.isApiKeyConfigured());

            List<RerankerClient.RerankHit> hits = client.rerank("q", List.of("doc-a", "doc-b"), 5);

            // Sorted by relevance_score descending: index 0 (0.9), then index 1 (0.42).
            assertEquals(2, hits.size());
            assertEquals(0, hits.get(0).getIndex());
            assertEquals(0.9, hits.get(0).getScore(), 1e-9);
            assertEquals(1, hits.get(1).getIndex());

            assertEquals("/v1/rerank", server.lastPath());
            assertEquals(null, server.lastAuthorization());

            JsonNode body = new ObjectMapper().readTree(server.lastBody());
            assertEquals("qllama/bge-reranker-v2-m3", body.get("model").asText());
            assertEquals("q", body.get("query").asText());
            assertEquals("doc-a", body.get("documents").get(0).asText());
            assertEquals("doc-b", body.get("documents").get(1).asText());
            assertEquals(5, body.get("top_n").asInt());
            assertFalse(body.has("input"));
            assertFalse(body.has("parameters"));
        }
    }

    @Test
    void tiebreakOmitsEmptyModelAndUsesProvidedApiKey() throws Exception {
        try (FakeRerankServer server = new FakeRerankServer(200,
                "{\"results\":[{\"index\":0,\"relevance_score\":0.5}]}")) {
            RerankerProperties props = new RerankerProperties();
            RerankerClient client = new TiebreakRerankerClient(
                    "openai", props, server.url("/v1/rerank"), "custom-rerank", "sk-test", true);

            client.rerank("q", List.of("doc-a"), 3);

            assertEquals("Bearer sk-test", server.lastAuthorization());
            JsonNode body = new ObjectMapper().readTree(server.lastBody());
            assertEquals("custom-rerank", body.get("model").asText());
            assertEquals(3, body.get("top_n").asInt());
        }
    }

    @Test
    void tiebreakOpenAiProviderRequiresKeyAndModel() {
        RerankerProperties props = new RerankerProperties();
        props.setProvider("openai");

        RerankerClient noKey = new TiebreakRerankerClient("openai", props,
                "http://127.0.0.1:1/v1/rerank", "m", "", true);
        assertFalse(noKey.isConfigured());
        assertThrows(RerankerException.class, () -> noKey.rerank("q", List.of("d"), 3));

        RerankerClient noModel = new TiebreakRerankerClient("openai", props,
                "http://127.0.0.1:1/v1/rerank", props.resolvedModel(), "sk", true);
        assertFalse(noModel.isConfigured());
        assertThrows(RerankerException.class, () -> noModel.rerank("q", List.of("d"), 3));
    }

    @Test
    void dashScopeSendsNestedRequestAndParsesOutputResults() throws Exception {
        try (FakeRerankServer server = new FakeRerankServer(200,
                "{\"output\":{\"results\":[{\"index\":1,\"relevance_score\":0.7,\"document\":{\"text\":\"b\"}},"
                        + "{\"index\":0,\"relevance_score\":0.3,\"document\":{\"text\":\"a\"}}]}}")) {
            RerankerProperties props = new RerankerProperties();
            props.setProvider("dashscope");
            assertEquals("dashscope", props.getProvider());
            assertEquals("qwen3-rerank", props.resolvedModel());

            RerankerClient client = new DashScopeRerankerClient(
                    props, server.url("/compatible-api/v1/reranks"), props.resolvedModel(), "sk-dash");

            assertTrue(client.isConfigured());
            assertTrue(client.isApiKeyConfigured());
            assertEquals("dashscope", client.provider());
            assertEquals("qwen3-rerank", client.model());

            List<RerankerClient.RerankHit> hits = client.rerank("问题", List.of("文本一", "文本二"), 4);

            assertEquals(2, hits.size());
            assertEquals(1, hits.get(0).getIndex());
            assertEquals(0.7, hits.get(0).getScore(), 1e-9);
            assertEquals(0, hits.get(1).getIndex());

            assertEquals("/compatible-api/v1/reranks", server.lastPath());
            assertEquals("Bearer sk-dash", server.lastAuthorization());

            JsonNode body = new ObjectMapper().readTree(server.lastBody());
            assertEquals("qwen3-rerank", body.get("model").asText());
            assertEquals("问题", body.get("input").get("query").asText());
            assertEquals("文本一", body.get("input").get("documents").get(0).asText());
            assertEquals("文本二", body.get("input").get("documents").get(1).asText());
            assertEquals(4, body.get("parameters").get("top_n").asInt());
            assertFalse(body.get("parameters").get("return_documents").asBoolean());
            assertFalse(body.has("query"));
            assertFalse(body.has("top_n"));
        }
    }

    @Test
    void dashScopeRequiresModelAndApiKey() {
        RerankerProperties props = new RerankerProperties();
        props.setProvider("dashscope");
        props.setModel("");

        RerankerClient noKey = new DashScopeRerankerClient(props, "http://127.0.0.1:1/v1/reranks",
                props.resolvedModel(), "");
        assertFalse(noKey.isConfigured());
        assertThrows(RerankerException.class, () -> noKey.rerank("q", List.of("d"), 3));

        props.setModel("qwen3-rerank-v2");
        RerankerClient withModel = new DashScopeRerankerClient(props, "http://127.0.0.1:1/v1/reranks",
                props.resolvedModel(), "sk");
        assertEquals("qwen3-rerank-v2", withModel.model());
        assertTrue(withModel.isConfigured());
    }

    @Test
    void dashScopeRejectsFlatResponseAndNon2xxStatus() throws Exception {
        try (FakeRerankServer server = new FakeRerankServer(200,
                "{\"results\":[{\"index\":0,\"relevance_score\":0.5}]}")) {
            RerankerProperties props = new RerankerProperties();
            props.setProvider("dashscope");
            RerankerClient client = new DashScopeRerankerClient(props, server.url("/reranks"),
                    props.resolvedModel(), "sk");

            // DashScope nests results under output.results; a flat body must not be accepted.
            assertThrows(RerankerException.class, () -> client.rerank("q", List.of("d"), 3));
        }
        try (FakeRerankServer server = new FakeRerankServer(401, "{\"message\":\"Invalid API-key\"}")) {
            RerankerProperties props = new RerankerProperties();
            props.setProvider("dashscope");
            RerankerClient client = new DashScopeRerankerClient(props, server.url("/reranks"),
                    props.resolvedModel(), "sk");
            RerankerException ex = assertThrows(RerankerException.class,
                    () -> client.rerank("q", List.of("d"), 3));
            assertTrue(ex.getMessage().contains("status=401"));
        }
    }

    @Test
    void providerAndModelDefaultsAndApiKeyFallback() {
        RerankerProperties defaults = new RerankerProperties();
        assertEquals("local", defaults.getProvider());
        assertEquals("qllama/bge-reranker-v2-m3", defaults.resolvedModel());

        RerankerProperties dash = new RerankerProperties();
        dash.setProvider(" DashScope ");
        assertEquals("dashscope", dash.getProvider());
        assertEquals("qwen3-rerank", dash.resolvedModel());
        dash.setModel("qwen3-rerank-custom");
        assertEquals("qwen3-rerank-custom", dash.resolvedModel());

        RerankerProperties openai = new RerankerProperties();
        openai.setProvider("openai");
        assertEquals("", openai.resolvedModel());
        openai.setModel("bge-reranker-v2-m3");
        assertEquals("bge-reranker-v2-m3", openai.resolvedModel());

        assertEquals("sk-rerank", RerankerProperties.resolveApiKey(" sk-rerank ", "sk-embed"));
        assertEquals("sk-embed", RerankerProperties.resolveApiKey("", "sk-embed"));
        assertEquals("sk-embed", RerankerProperties.resolveApiKey("  ", "sk-embed"));
        assertEquals("", RerankerProperties.resolveApiKey(null, null));
    }

    /** Minimal HTTP server capturing one request and returning a canned status/body. */
    private static final class FakeRerankServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final int status;
        private final String responseBody;
        private volatile boolean closed;
        private volatile String lastBody;
        private volatile String lastPath;
        private volatile String lastAuthorization;

        private FakeRerankServer(int status, String responseBody) throws IOException {
            this.status = status;
            this.responseBody = responseBody;
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(this::serve, "fake-rerank-server");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        String url(String path) {
            return "http://127.0.0.1:" + serverSocket.getLocalPort() + path;
        }

        String lastBody() {
            return lastBody;
        }

        String lastPath() {
            return lastPath;
        }

        String lastAuthorization() {
            return lastAuthorization;
        }

        private void serve() {
            while (!closed) {
                try (Socket socket = serverSocket.accept()) {
                    handle(socket);
                } catch (IOException ex) {
                    if (!closed) {
                        throw new IllegalStateException("fake rerank server IO failed", ex);
                    }
                }
            }
        }

        private void handle(Socket socket) throws IOException {
            socket.setSoTimeout(5000);
            java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int headerEnd = -1;
            int contentLength = 0;
            while (headerEnd < 0) {
                int read = socket.getInputStream().read(buffer);
                if (read < 0) {
                    return;
                }
                raw.write(buffer, 0, read);
                byte[] current = raw.toByteArray();
                headerEnd = indexOfHeaderEnd(current);
            }
            byte[] all = raw.toByteArray();
            String head = new String(all, 0, headerEnd, StandardCharsets.UTF_8);
            String[] lines = head.split("\r\n");
            lastPath = lines[0].split(" ")[1];
            lastAuthorization = null;
            for (String line : lines) {
                String lower = line.toLowerCase();
                if (lower.startsWith("authorization:")) {
                    lastAuthorization = line.substring("authorization:".length()).trim();
                }
                if (lower.startsWith("content-length:")) {
                    contentLength = Integer.parseInt(line.substring("content-length:".length()).trim());
                }
            }
            while (all.length - (headerEnd + 4) < contentLength) {
                int read = socket.getInputStream().read(buffer);
                if (read < 0) {
                    break;
                }
                raw.write(buffer, 0, read);
                all = raw.toByteArray();
            }
            lastBody = new String(all, headerEnd + 4, all.length - (headerEnd + 4), StandardCharsets.UTF_8);

            byte[] response = responseBody.getBytes(StandardCharsets.UTF_8);
            String statusLine = "HTTP/1.1 " + status + " " + (status == 200 ? "OK" : "Error") + "\r\n";
            String headers = "Content-Type: application/json\r\nContent-Length: " + response.length
                    + "\r\nConnection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write((statusLine + headers).getBytes(StandardCharsets.UTF_8));
            out.write(response);
            out.flush();
        }

        private static int indexOfHeaderEnd(byte[] data) {
            for (int i = 0; i + 3 < data.length; i++) {
                if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            serverSocket.close();
        }
    }
}
