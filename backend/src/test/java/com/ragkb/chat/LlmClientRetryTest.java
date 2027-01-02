package com.ragkb.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.config.LlmProperties;

/**
 * Verifies LlmClient retries a connection reset before any content was emitted.
 * A tiny local socket server resets the first connection(s), then answers normally.
 */
class LlmClientRetryTest {

    @Test
    void streamRetriesConnectionResetBeforeFirstDelta() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(1, "hello", "world")) {
            LlmClient client = clientFor(server, 2, 10);
            StringBuilder answer = new StringBuilder();

            client.streamCompletion("system", "question", answer::append);

            assertEquals("hello", answer.toString());
            assertEquals(2, server.acceptedConnections());
        }
    }

    @Test
    void completeRetriesConnectionReset() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(1, "hello", "world")) {
            LlmClient client = clientFor(server, 2, 10);

            String result = client.complete("system", "question");

            assertEquals("world", result);
            assertEquals(2, server.acceptedConnections());
        }
    }

    @Test
    void retriesExhaustedSurfaceIoFailure() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(5, "hello", "world")) {
            LlmClient client = clientFor(server, 1, 10);

            LlmException ex = assertThrows(LlmException.class,
                    () -> client.complete("system", "question"));

            assertEquals(502, ex.getCode());
            assertEquals(2, server.acceptedConnections());
        }
    }

    @Test
    void streamSendsEnableThinkingFalseByDefault() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(0, "hello", "world")) {
            LlmClient client = clientFor(server, 0, 10);

            client.streamCompletion("system", "question", text -> { });

            JsonNode body = new ObjectMapper().readTree(server.lastRequestBody());
            assertFalse(body.get("enable_thinking").asBoolean());
            assertTrue(body.get("stream").asBoolean());
        }
    }

    @Test
    void streamSendsEnableThinkingTrueWhenConfigured() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(0, "hello", "world")) {
            LlmClient client = clientFor(server, 0, 10, true);

            client.streamCompletion("system", "question", text -> { });

            JsonNode body = new ObjectMapper().readTree(server.lastRequestBody());
            assertTrue(body.get("enable_thinking").asBoolean());
            assertTrue(body.get("stream").asBoolean());
        }
    }

    @Test
    void completeSendsEnableThinkingFromConfiguration() throws Exception {
        try (FakeLlmServer server = new FakeLlmServer(0, "hello", "world")) {
            clientFor(server, 0, 10).complete("system", "question");
            JsonNode defaultBody = new ObjectMapper().readTree(server.lastRequestBody());
            assertFalse(defaultBody.get("enable_thinking").asBoolean());
            assertFalse(defaultBody.get("stream").asBoolean());

            clientFor(server, 0, 10, true).complete("system", "question");
            JsonNode configuredBody = new ObjectMapper().readTree(server.lastRequestBody());
            assertTrue(configuredBody.get("enable_thinking").asBoolean());
            assertFalse(configuredBody.get("stream").asBoolean());
        }
    }

    private static LlmClient clientFor(FakeLlmServer server, int maxRetries, int backoffMs) {
        return clientFor(server, maxRetries, backoffMs, false);
    }

    private static LlmClient clientFor(FakeLlmServer server, int maxRetries, int backoffMs,
                                       boolean enableThinking) {
        LlmProperties properties = new LlmProperties();
        properties.setMaxRetries(maxRetries);
        properties.setRetryBackoffMs(backoffMs);
        properties.setEnableThinking(enableThinking);
        return new LlmClient(properties, "http://127.0.0.1:" + server.port() + "/v1", "test-key", "test-model");
    }

    /** Minimal HTTP server: resets the first N connections, then answers chat completions. */
    private static final class FakeLlmServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final AtomicInteger accepted = new AtomicInteger();
        private final int resetCount;
        private final String streamContent;
        private final String jsonContent;
        private volatile boolean closed;
        private volatile String lastRequestBody;

        private FakeLlmServer(int resetCount, String streamContent, String jsonContent) throws IOException {
            this.resetCount = resetCount;
            this.streamContent = streamContent;
            this.jsonContent = jsonContent;
            this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            this.thread = new Thread(this::serve, "fake-llm-server");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        int acceptedConnections() {
            return accepted.get();
        }

        String lastRequestBody() {
            return lastRequestBody;
        }

        private void serve() {
            while (!closed) {
                try (Socket socket = serverSocket.accept()) {
                    int n = accepted.incrementAndGet();
                    if (n <= resetCount) {
                        socket.setSoLinger(true, 0);
                        socket.close();
                        continue;
                    }
                    handle(socket);
                } catch (SocketException ex) {
                    if (!closed) {
                        throw new IllegalStateException("fake server accept failed", ex);
                    }
                } catch (IOException ex) {
                    if (!closed) {
                        throw new IllegalStateException("fake server IO failed", ex);
                    }
                }
            }
        }

        private void handle(Socket socket) throws IOException {
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
            int state = 0;
            while (state < 4) {
                int b = in.read();
                if (b < 0) {
                    return;
                }
                headerBytes.write(b);
                state = (b == '\r' && (state == 0 || state == 2)) || (b == '\n' && (state == 1 || state == 3))
                        ? state + 1 : (b == '\r' ? 1 : 0);
            }
            String headers = headerBytes.toString(StandardCharsets.ISO_8859_1);
            int contentLength = 0;
            for (String line : headers.split("\r\n")) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    contentLength = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                }
            }
            byte[] requestBody = in.readNBytes(contentLength);
            String requestText = new String(requestBody, StandardCharsets.UTF_8);
            lastRequestBody = requestText;
            boolean stream = requestText.contains("\"stream\":true");
            byte[] responseBody;
            String contentType;
            if (stream) {
                String sse = "data: {\"choices\":[{\"delta\":{\"content\":" + jsonString(streamContent) + "}}]}\n\n"
                        + "data: [DONE]\n\n";
                responseBody = sse.getBytes(StandardCharsets.UTF_8);
                contentType = "text/event-stream";
            } else {
                String json = "{\"choices\":[{\"message\":{\"content\":" + jsonString(jsonContent) + "}}]}";
                responseBody = json.getBytes(StandardCharsets.UTF_8);
                contentType = "application/json";
            }
            String responseHeaders = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: " + contentType + "\r\n"
                    + "Content-Length: " + responseBody.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(responseHeaders.getBytes(StandardCharsets.ISO_8859_1));
            out.write(responseBody);
            out.flush();
        }

        private static String jsonString(String value) {
            return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }

        @Override
        public void close() throws IOException {
            closed = true;
            serverSocket.close();
            try {
                thread.join(2000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
