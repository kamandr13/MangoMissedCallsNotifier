package mango;

import com.google.gson.*;
import okhttp3.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

public class MangoGroupsFetcher {
    private static final String API_URL = "https://app.mango-office.ru/vpbx/groups";
    private static final String API_KEY = "hwq924a624uit3a9zuwin0e5s8rlcmqj";
    private static final String API_SALT = "96j11jyudi2xb2w1nj90aevscd3fqkoq";

    private static final OkHttpClient client = new OkHttpClient();
    private static final Gson gson = new Gson();

    public static void main(String[] args) throws Exception {
        // Пустой JSON
        String jsonBody = gson.toJson(Map.of());

        // Считаем подпись
        String sign = sha256(API_KEY + jsonBody + API_SALT);

        // Формируем тело запроса
        RequestBody body = new FormBody.Builder()
                .add("vpbx_api_key", API_KEY)
                .add("sign", sign)
                .add("json", jsonBody)
                .build();

        // Отправляем запрос
        Request request = new Request.Builder()
                .url(API_URL)
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("Ошибка запроса: " + response.code());
                return;
            }

            String responseString = response.body().string();
            JsonObject jsonResp = JsonParser.parseString(responseString).getAsJsonObject();

            if (jsonResp.has("groups")) {
                JsonArray groups = jsonResp.getAsJsonArray("groups");
                System.out.println("Список групп:");
                for (JsonElement el : groups) {
                    JsonObject g = el.getAsJsonObject();
                    int id = g.get("id").getAsInt();
                    String name = g.get("name").getAsString();
                    System.out.println(id + " — " + name);
                }
            } else {
                System.out.println("Ответ без поля groups: " + responseString);
            }
        }
    }

    private static String sha256(String data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : hash) {
            String h = Integer.toHexString(0xff & b);
            if (h.length() == 1) hex.append('0');
            hex.append(h);
        }
        return hex.toString();
    }
}