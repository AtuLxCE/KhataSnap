package np.paisaledger;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public final class OpenAiClientTest {
    @Test public void acceptsFoundryV1ResourceAndDeployment() throws Exception {
        var endpoint = OpenAiClient.Endpoint.parse("https://demo.services.ai.azure.com/openai/v1/");
        assertEquals("https://demo.services.ai.azure.com/openai/v1/chat/completions", endpoint.url().toString());
        assertTrue(endpoint.azureKey());
        assertFalse(endpoint.deploymentInPath());
        var body = OpenAiClient.payload(endpoint, "my-deployment", "Extract a payment", "Paid NPR 100", null);
        assertEquals("my-deployment", body.getString("model"));
        var messages = body.getJSONArray("messages");
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        assertEquals("Paid NPR 100", messages.getJSONObject(1).getString("content"));
    }

    @Test public void preservesLegacyAzureEndpointAndCustomChatPath() throws Exception {
        String url = "https://demo.openai.azure.com/openai/deployments/my-deployment/chat/completions?api-version=2024-10-21";
        var azure = OpenAiClient.Endpoint.parse(url);
        assertEquals(url, azure.url().toString());
        assertTrue(azure.azureKey());
        assertFalse(OpenAiClient.payload(azure, "", null, "Reply with OK.", null).has("model"));

        var custom = OpenAiClient.Endpoint.parse("https://example.com/gateway/openai/v1/chat/completions");
        assertEquals("https://example.com/gateway/openai/v1/chat/completions", custom.url().toString());
        assertFalse(custom.azureKey());
        assertFalse(custom.sameOrigin(OpenAiClient.Endpoint.parse("https://example.com:8443/v1")));
        assertTrue(custom.sameOrigin(OpenAiClient.Endpoint.parse("https://example.com:443/another/v1")));
    }

    @Test public void sendsReceiptAsImageContentWithTextInTheSameMessage() throws Exception {
        var endpoint = OpenAiClient.Endpoint.parse("https://demo.openai.azure.com/openai/v1");
        var body = OpenAiClient.payload(endpoint, "luna-deployment", "Extract a payment", "Read this receipt.",
            new byte[]{1, 2, 3});
        var parts = body.getJSONArray("messages").getJSONObject(1).getJSONArray("content");
        assertEquals("text", parts.getJSONObject(0).getString("type"));
        assertEquals("Read this receipt.", parts.getJSONObject(0).getString("text"));
        assertEquals("image_url", parts.getJSONObject(1).getString("type"));
        assertEquals("data:image/jpeg;base64,AQID", parts.getJSONObject(1).getJSONObject("image_url").getString("url"));
    }

    @Test public void refusesInsecureOrCredentialBearingUrls() {
        for (String url : new String[]{"http://example.com/v1", "https://key@example.com/v1",
            "https://example.com/v1?key=secret", "https://example.com/v1#fragment"}) {
            assertThrows(IllegalArgumentException.class, () -> OpenAiClient.Endpoint.parse(url));
        }
    }

    @Test public void readsChatResultsAndRejectsIncompleteOrEmptyReplies() throws Exception {
        assertEquals("OK", OpenAiClient.completion(reply(" OK ", "stop")));
        assertThrows(JSONException.class, () -> OpenAiClient.completion(reply("", "stop")));
        assertThrows(JSONException.class, () -> OpenAiClient.completion(reply("partial", "length")));
    }

    private static String reply(String text, String reason) throws JSONException {
        return "{\"choices\":[{\"finish_reason\":" + JSONObject.quote(reason)
            + ",\"message\":{\"content\":" + JSONObject.quote(text) + "}}]}";
    }
}
