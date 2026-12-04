package com.dualmesh.hub;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.HttpsURLConnection;

final class HubClient {
    static volatile java.util.function.Function<String,String> deviceCredential = origin -> "";
    static volatile java.util.function.Function<String,PiHttpRoute> localClient = origin -> null;
    static final String DEFAULT_ORIGIN = "https://10.109.146.5:8080";
    static final String[] NETWORKS = {"USA", "Philly"};

    static String origin(String input) {
        URI uri = URI.create(input.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                uri.getRawUserInfo() != null || uri.getRawQuery() != null ||
                uri.getRawFragment() != null || !uri.getRawPath().matches("/*") ||
                uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("Enter the Pi HTTPS address and optional port.");
        }
        return "https://" + uri.getRawAuthority().toLowerCase(java.util.Locale.ROOT);
    }

    static final class HttpError extends IOException {
        final int status;
        HttpError(int status, String message) { super(message); this.status = status; }
    }

    static JSONObject request(String origin, String path, String method, JSONObject body) throws Exception {
        return request(origin,path,method,body,deviceCredential.apply(origin));
    }

    static JSONObject request(String origin, String path, String method, JSONObject body,String token) throws Exception {
        PiHttpRoute scoped = localClient.apply(origin);
        if (scoped != null) return scopedRequest(scoped, path, method, body, token);
        HttpsURLConnection connection = (HttpsURLConnection) URI.create(origin + path).toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization","Bearer " + token);
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream stream = connection.getOutputStream()) {
                    stream.write(payload);
                }
            }
            int status = connection.getResponseCode();
            boolean success = status >= 200 && status < 300;
            InputStream stream = success ? connection.getInputStream() : connection.getErrorStream();
            return readResponse(status, success, stream);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject scopedRequest(PiHttpRoute route, String path,
                                            String method, JSONObject body, String token) throws Exception {
        okhttp3.Request.Builder request = new okhttp3.Request.Builder().url(route.getTransportOrigin() + path)
                .header("Accept", "application/json");
        if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
        if (route.getHostHeader() != null) request.header("Host", route.getHostHeader());
        request.method(method, body == null ? null : okhttp3.RequestBody.create(
                body.toString(), okhttp3.MediaType.get("application/json")));
        try (okhttp3.Response response = route.getClient().newCall(request.build()).execute()) {
            return readResponse(response.code(), response.isSuccessful(),
                    response.body() == null ? null : response.body().byteStream());
        }
    }

    private static JSONObject readResponse(int status, boolean success, InputStream stream) throws Exception {
        if (stream == null) throw new IOException("Pi HTTP " + status);
        try (InputStream input = stream; ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int count;
            while ((count = input.read(chunk)) != -1) {
                if (buffer.size() + count > 4_194_304) throw new IOException("Pi response is too large");
                buffer.write(chunk, 0, count);
            }
            JSONObject response;
            try {
                response = new JSONObject(buffer.toString("UTF-8"));
            } catch (org.json.JSONException invalid) {
                if (!success) throw new IOException("Pi HTTP " + status);
                throw invalid;
            }
            if (!success) throw new HttpError(status, response.optString("error", "Pi HTTP " + status));
            return response;
        }
    }

    static boolean shouldNotify(long cursor, long messageId, boolean inserted) {
        return cursor >= 0 && inserted && messageId > cursor;
    }

    static boolean staleFix(long timestamp, long now) {
        return timestamp < now - 29_000 || timestamp > now + 29_000;
    }
}
