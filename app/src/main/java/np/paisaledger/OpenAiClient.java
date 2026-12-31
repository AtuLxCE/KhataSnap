package np.paisaledger;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

final class OpenAiClient {
    private static final String CHAT = "/chat/completions";

    record Endpoint(URI url, boolean azureKey, boolean deploymentInPath) {
        static Endpoint parse(String input) {
            URI uri = URI.create(input.trim());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || uri.getPort() == 0 || uri.getPort() > 65535
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("Enter an HTTPS endpoint without credentials or a fragment.");
            }
            String path = uri.getRawPath().replaceFirst("/+$", "");
            String lowerHost = host.toLowerCase(Locale.ROOT);
            boolean azure = lowerHost.endsWith(".openai.azure.com")
                || lowerHost.endsWith(".services.ai.azure.com")
                || lowerHost.endsWith(".openai.azure.us")
                || lowerHost.endsWith(".openai.azure.cn");
            String query = uri.getRawQuery();
            if (query != null && !query.matches("api-version=[A-Za-z0-9.-]+")) {
                throw new IllegalArgumentException("Use the API key field. The URL only accepts an api-version query.");
            }
            if (!path.endsWith(CHAT)) {
                if (path.equals("/openai") && azure) path += "/v1";
                if (path.isEmpty()) path = azure ? "/openai/v1" : "/v1";
                path += CHAT;
            }
            boolean legacy = path.matches(".*/openai/deployments/[^/]+/chat/completions");
            if (legacy && query == null) {
                throw new IllegalArgumentException("Include api-version in the deployment URL, or use the v1 endpoint.");
            }
            URI url = URI.create("https://" + uri.getRawAuthority() + path + (query == null ? "" : "?" + query));
            return new Endpoint(url, azure || legacy, legacy);
        }

        boolean sameOrigin(Endpoint other) {
            return url.getHost().equalsIgnoreCase(other.url.getHost()) && port(url) == port(other.url);
        }

        private static int port(URI url) {
            return url.getPort() == -1 ? 443 : url.getPort();
        }
    }

    static final class EndpointException extends IOException {
        EndpointException(String message) { super(message); }
    }

    static final class Request {
        private volatile boolean cancelled;
        private volatile HttpURLConnection connection;

        void cancel() {
            cancelled = true;
            HttpURLConnection active = connection;
            if (active != null) CompletableFuture.runAsync(active::disconnect);
        }

        String complete(Endpoint endpoint, String model, String apiKey, String system, String input)
                throws IOException, JSONException {
            return complete(endpoint, model, apiKey, system, input, null);
        }

        String complete(Endpoint endpoint, String model, String apiKey, String system, String input, byte[] image)
                throws IOException, JSONException {
            HttpURLConnection http = (HttpURLConnection) endpoint.url().toURL().openConnection();
            connection = http;
            try {
                if (cancelled) throw new IOException("Request cancelled.");
                http.setInstanceFollowRedirects(false);
                http.setConnectTimeout(12_000);
                http.setReadTimeout(90_000);
                http.setRequestMethod("POST");
                http.setDoOutput(true);
                http.setRequestProperty("Content-Type", "application/json");
                http.setRequestProperty("Accept", "application/json");
                http.setRequestProperty(endpoint.azureKey() ? "api-key" : "Authorization",
                    endpoint.azureKey() ? apiKey : "Bearer " + apiKey);
                byte[] body = payload(endpoint, model, system, input, image).toString().getBytes(StandardCharsets.UTF_8);
                http.setFixedLengthStreamingMode(body.length);
                try (var output = http.getOutputStream()) {
                    output.write(body);
                }
                int status = http.getResponseCode();
                if (status < 200 || status >= 300) {
                    String message = image != null && (status == 400 || status == 415 || status == 422)
                        ? "The endpoint rejected the image (HTTP " + status + "). Check that your deployment accepts image input."
                        : statusMessage(status);
                    throw new EndpointException(message);
                }
                try (var response = http.getInputStream()) {
                    return completion(readResponse(response));
                }
            } finally {
                connection = null;
                http.disconnect();
            }
        }
    }

    static JSONObject payload(Endpoint endpoint, String model, String system, String input, byte[] image)
            throws JSONException {
        JSONArray messages = new JSONArray();
        if (system != null) messages.put(new JSONObject().put("role", "system").put("content", system));
        Object content = input;
        if (image != null) {
            String dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(image);
            content = new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", input))
                .put(new JSONObject().put("type", "image_url")
                    .put("image_url", new JSONObject().put("url", dataUrl)));
        }
        messages.put(new JSONObject().put("role", "user").put("content", content));
        JSONObject body = new JSONObject().put("messages", messages);
        if (!endpoint.deploymentInPath()) body.put("model", model);
        return body;
    }

    static String completion(String response) throws JSONException {
        JSONObject choice = new JSONObject(response).getJSONArray("choices").getJSONObject(0);
        if ("length".equals(choice.optString("finish_reason"))) throw new JSONException("Incomplete completion");
        Object content = choice.getJSONObject("message").get("content");
        if (!(content instanceof String text) || text.isBlank()) throw new JSONException("Missing completion");
        return text.trim();
    }

    private static String readResponse(InputStream input) throws IOException {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (response.size() + count > 512_000) throw new IOException("The endpoint response was too large.");
            response.write(buffer, 0, count);
        }
        return response.toString(StandardCharsets.UTF_8.name());
    }

    private static String statusMessage(int status) {
        return switch (status) {
            case 401, 403 -> "Access denied. Check your API key and deployment permissions.";
            case 404 -> "Endpoint or deployment not found. Check both settings.";
            case 429 -> "The endpoint is rate-limiting requests or has reached its quota.";
            default -> "The endpoint returned HTTP " + status + ".";
        };
    }
}
