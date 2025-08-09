package mango;

import com.google.gson.Gson;
import okhttp3.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MangoStatsExample {
    private static final String API_URL = "https://app.mango-office.ru/vpbx/";
    private static final String API_KEY = "hwq924a624uit3a9zuwin0e5s8rlcmqj";
    private static final String API_SALT = "96j11jyudi2xb2w1nj90aevscd3fqkoq";

    private static final OkHttpClient client = new OkHttpClient();
    private static final Gson gson = new Gson();

    public static void main(String[] args) throws Exception {
        // Даты — пример: последние сутки
        long dateFrom = Instant.now().minusSeconds(24 * 3600).getEpochSecond();
        long dateTo = Instant.now().getEpochSecond();

        // Формируем параметры запроса
        Map<String, Object> params = new HashMap<>();
        params.put("start_date", "09.08.2025 00:00:00");
        params.put("end_date", "09.08.2025 23:59:00");
        List<Integer> groupIds = Arrays.asList(19201124, 19201125);
        params.put("group_ids", groupIds);
        params.put("limit", "100");
        params.put("offset", "0");


        // JSON без лишних пробелов
        String jsonBody = gson.toJson(params);

        // Считаем sign
        String sign = sha256(API_KEY + jsonBody + API_SALT);

        // Отправляем запрос на формирование статистики
        String key = requestStats(jsonBody, sign);
        if (key == null) {
            System.err.println("Не удалось получить key");
            return;
        }

        System.out.println("Получен ключ: " + key);

        // Опрашиваем результат каждые 5 сек.
        while (true) {
            String result = getStatsResult(key, sign);
            if (result == null) {
                System.out.println("Статистика ещё не готова. Ждём...");
                Thread.sleep(5000);
            } else {
                System.out.println("Статистика:\n" + result);
                break;
            }
        }
    }

    private static String requestStats(String jsonBody, String sign) throws IOException {
        RequestBody body = new FormBody.Builder()
                .add("vpbx_api_key", API_KEY)
                .add("sign", sign)
                .add("json", jsonBody)
                .build();

        Request request = new Request.Builder()
                .url(API_URL + "stats/calls/request/")
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("Ошибка запроса: " + response.code());
                return null;
            }
            Map<?, ?> resp = gson.fromJson(response.body().string(), Map.class);
            return (String) resp.get("key");
        }
    }

    private static String getStatsResult(String key, String sign) throws IOException {
        // JSON для получения результатов
        Map<String, Object> params = new HashMap<>();
        params.put("key", key);

        String jsonBody = gson.toJson(params);
        String signResult = sha256(API_KEY + jsonBody + API_SALT);

        RequestBody body = new FormBody.Builder()
                .add("vpbx_api_key", API_KEY)
                .add("sign", signResult)
                .add("json", jsonBody)
                .build();

        Request request = new Request.Builder()
                .url(API_URL + "stats/calls/result/")
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (response.code() == 204) return null; // ещё не готово
            if (!response.isSuccessful()) {
                System.err.println("Ошибка получения результата: " + response.code());
                return null;
            }
            return response.body().string(); // CSV-строка
        }
    }

    private static String sha256(String data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                String h = Integer.toHexString(0xff & b);
                if (h.length() == 1) hex.append('0');
                hex.append(h);
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
