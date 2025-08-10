package mango;

import com.google.gson.*;
import okhttp3.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class MangoMissedCallsNotifier {

    private static final String API_URL = "https://app.mango-office.ru";
    private static final String API_KEY = "hwq924a624uit3a9zuwin0e5s8rlcmqj";
    private static final String API_SALT = "96j11jyudi2xb2w1nj90aevscd3fqkoq";

    // Telegram
    private static final String TELEGRAM_BOT_TOKEN = "7688778937:AAGjPn_xqvxobAgmBBEfdtlraSlwmCSYee8";
    private static final String TELEGRAM_CHAT_ID = "-4986189716";

    private static final OkHttpClient client = new OkHttpClient();
    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    // Хранит данные пропущенных звонков по номеру (callerNumber)
    private static final Map<String, MissedCallInfo> missedCallsMap = new HashMap<>();

    // Хранит ID сообщений Telegram по номеру (callerNumber -> telegram_message_id)
    private static final Map<String, Integer> telegramMessageIds = new HashMap<>();

    private static String startDate;
    private static String endDate;
    private static JsonArray groupIds;

    public static void main(String[] args) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");
        startDate = sdf.format(new Date());

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 0);
        endDate = sdf.format(cal.getTime());

        groupIds = new JsonArray();
//        groupIds.add(16606538);
//        groupIds.add(19200768);
//        groupIds.add(19201119);
//        groupIds.add(19201124);
//        groupIds.add(19201125);
//        groupIds.add(19201127);
//        groupIds.add(19201130);
//        groupIds.add(19201133);
        groupIds.add(19308225); //444 - Техподдержка

        while (true) {
            checkCalls();
            TimeUnit.SECONDS.sleep(60);
        }
    }

    private static void checkCalls() throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("start_date", startDate);
        requestBody.addProperty("end_date", endDate);
        requestBody.add("group_ids", groupIds);
        JsonArray contextTypes = new JsonArray();
        contextTypes.add(3); // Внутренние
        requestBody.add("context_type", contextTypes);
        requestBody.addProperty("context_status", 0);  // Пропущенные
        requestBody.addProperty("limit", 100);
        requestBody.addProperty("offset", 0);

        JsonObject responseRequest = postRequest("/vpbx/stats/calls/request", requestBody);
        if (responseRequest == null || !responseRequest.has("key")) {
            System.err.println("Ошибка получения request_id");
            return;
        }
        String requestId = responseRequest.get("key").getAsString();
        Thread.sleep(5000);

        JsonObject resultRequest = new JsonObject();
        resultRequest.addProperty("key", requestId);
        JsonObject responseResult = postRequest("/vpbx/stats/calls/result", resultRequest);
        if (responseResult == null || !responseResult.has("data") || responseResult.get("data").isJsonNull()) {
            System.out.println("Пропущенных звонков нет");
            return;
        }

        JsonArray data = responseResult.getAsJsonArray("data");
        if (data.size() == 0) {
            System.out.println("Пропущенных звонков нет");
            return;
        }

        SimpleDateFormat sdf2 = new SimpleDateFormat("HH:mm");

        for (JsonElement dataElem : data) {
            JsonObject dataObj = dataElem.getAsJsonObject();
            if (!dataObj.has("list") || dataObj.get("list").isJsonNull()) continue;

            JsonArray list = dataObj.getAsJsonArray("list");
            for (JsonElement callElem : list) {
                JsonObject call = callElem.getAsJsonObject();

                String callerNumber = call.has("caller_number") ? call.get("caller_number").getAsString() : "—";
                if (callerNumber.equals("—")) continue;

                long ts = call.has("context_start_time") ? call.get("context_start_time").getAsLong() : 0;
                String contextStartTime = ts > 0 ? sdf2.format(new Date(ts * 1000)) : "—";
                int duration = call.has("duration") ? call.get("duration").getAsInt() : 0;

                if (missedCallsMap.containsKey(callerNumber)) {
                    // Повторный пропущенный звонок с этого номера
                    MissedCallInfo info = missedCallsMap.get(callerNumber);
                    info.missedCount++;
                    info.contextStartTime = contextStartTime;
                    info.duration = duration;
                    info.timestampMillis = ts * 1000;

                    Integer messageId = telegramMessageIds.get(callerNumber);
                    if (messageId != null) {
                        String newMessage = String.format(
                                "❌ Пропущенный звонок (повторно)\nНомер: %s\nВремя последнего: %s\nОжидание: %d сек\nКоличество пропущенных: %d",
                                callerNumber, contextStartTime, duration, info.missedCount);
                        editTelegramMessage(newMessage, messageId);
                    }
                    continue;
                }

                // Новый пропущенный звонок
                MissedCallInfo missedCall = new MissedCallInfo(callerNumber, contextStartTime, duration, ts * 1000);
                missedCallsMap.put(callerNumber, missedCall);

                String message = String.format(
                        "❌ Пропущенный звонок\nНомер: %s\nВремя: %s\nОжидание: %d сек\nКоличество пропущенных: %d",
                        callerNumber, contextStartTime, duration, missedCall.missedCount);

                Integer messageId = sendTelegramMessage(message, null);
                if (messageId != null) {
                    telegramMessageIds.put(callerNumber, messageId);
                }
            }
        }

        checkCallbacks(sdf);
    }

    private static void checkCallbacks(SimpleDateFormat sdf) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("start_date", startDate);
        requestBody.addProperty("end_date", endDate);
        JsonArray contextTypes = new JsonArray();
        contextTypes.add(3);
        requestBody.add("context_type", contextTypes);
        requestBody.addProperty("context_status", 1);  // Успешные звонки
        requestBody.addProperty("limit", 100);
        requestBody.addProperty("offset", 0);

        JsonObject responseRequest = postRequest("/vpbx/stats/calls/request", requestBody);
        if (responseRequest == null || !responseRequest.has("key")) {
            System.err.println("Ошибка получения request_id для перезвонов");
            return;
        }
        String requestId = responseRequest.get("key").getAsString();
        Thread.sleep(5000);

        JsonObject resultRequest = new JsonObject();
        resultRequest.addProperty("key", requestId);
        JsonObject responseResult = postRequest("/vpbx/stats/calls/result", resultRequest);
        if (responseResult == null || !responseResult.has("data") || responseResult.get("data").isJsonNull()) {
            System.out.println("Успешных звонков нет");
            return;
        }

        JsonArray data = responseResult.getAsJsonArray("data");
        if (data.size() == 0) {
            System.out.println("Успешных звонков нет");
            return;
        }

        for (JsonElement dataElem : data) {
            JsonObject dataObj = dataElem.getAsJsonObject();
            if (!dataObj.has("list") || dataObj.get("list").isJsonNull()) continue;

            JsonArray list = dataObj.getAsJsonArray("list");
            for (JsonElement callElem : list) {
                JsonObject call = callElem.getAsJsonObject();

                String callerNumber = call.has("caller_number") ? call.get("caller_number").getAsString() : null;
                if (callerNumber == null) continue;

                long ts = call.has("context_start_time") ? call.get("context_start_time").getAsLong() : 0;
                String callTime = ts > 0 ? sdf.format(new Date(ts * 1000)) : "—";

                int duration = call.has("duration") ? call.get("duration").getAsInt() : 0;

                int contextType = call.has("context_type") ? call.get("context_type").getAsInt() : -1;
                int contextStatus = call.has("context_status") ? call.get("context_status").getAsInt() : -1;

                for (MissedCallInfo missedCall : missedCallsMap.values()) {
                    if (missedCall.callerNumber.equals(callerNumber) && !missedCall.callbackNotified) {
                        if (call.get("context_start_time").getAsLong() * 1000 > missedCall.timestampMillis) {
                            missedCall.callbackNotified = true;

                            String direction = (contextType == 3 && contextStatus == 1) ? "Входящий" : "Исходящий";
                            String message = String.format(
                                    "\uD83D\uDC4D Успешный звонок\nНомер: %s\nВремя перезвона: %s\nДлительность: %d сек\nНаправление: %s",
                                    callerNumber, callTime, duration, direction);

                            Integer replyToMessageId = telegramMessageIds.get(missedCall.callerNumber);
                            sendTelegramMessage(message, replyToMessageId);

                            missedCallsMap.remove(missedCall.callerNumber);
                            telegramMessageIds.remove(missedCall.callerNumber);
                        }
                    }
                }
            }
        }
    }

    private static JsonObject postRequest(String apiPath, JsonObject jsonBody) throws Exception {
        String jsonString = gson.toJson(jsonBody);
        String sign = sha256(API_KEY + jsonString + API_SALT);

        RequestBody body = new FormBody.Builder()
                .add("vpbx_api_key", API_KEY)
                .add("sign", sign)
                .add("json", jsonString)
                .build();

        Request request = new Request.Builder()
                .url(API_URL + apiPath)
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("HTTP ошибка: " + response.code());
                return null;
            }
            String responseStr = response.body().string();
            return JsonParser.parseString(responseStr).getAsJsonObject();
        }
    }

    private static String sha256(String base) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(base.getBytes(StandardCharsets.UTF_8));
        StringBuilder hexString = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if(hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        return hexString.toString();
    }

    /**
     * Отправить новое сообщение в Telegram.
     * @param message текст сообщения
     * @param replyToMessageId ID сообщения, на которое отвечаем (может быть null)
     * @return ID отправленного сообщения или null при ошибке
     */
    private static Integer sendTelegramMessage(String message, Integer replyToMessageId) {
        OkHttpClient httpClient = new OkHttpClient();

        HttpUrl.Builder urlBuilder = new HttpUrl.Builder()
                .scheme("https")
                .host("api.telegram.org")
                .addPathSegment("bot" + TELEGRAM_BOT_TOKEN)
                .addPathSegment("sendMessage");

        urlBuilder.addQueryParameter("chat_id", TELEGRAM_CHAT_ID);
        urlBuilder.addQueryParameter("text", message);
        urlBuilder.addQueryParameter("parse_mode", "HTML");
        if (replyToMessageId != null) {
            urlBuilder.addQueryParameter("reply_to_message_id", String.valueOf(replyToMessageId));
        }

        Request request = new Request.Builder()
                .url(urlBuilder.build())
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("Ошибка отправки сообщения в Telegram: " + response.code());
                return null;
            }
            String respStr = response.body().string();
            JsonObject jsonResp = JsonParser.parseString(respStr).getAsJsonObject();
            if (jsonResp.has("result")) {
                JsonObject result = jsonResp.getAsJsonObject("result");
                if (result.has("message_id")) {
                    return result.get("message_id").getAsInt();
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    /**
     * Редактировать уже отправленное сообщение в Telegram
     * @param message новый текст сообщения
     * @param messageId ID сообщения Telegram для редактирования
     * @return true при успехе, false при ошибке
     */
    private static boolean editTelegramMessage(String message, int messageId) {
        OkHttpClient httpClient = new OkHttpClient();

        HttpUrl.Builder urlBuilder = new HttpUrl.Builder()
                .scheme("https")
                .host("api.telegram.org")
                .addPathSegment("bot" + TELEGRAM_BOT_TOKEN)
                .addPathSegment("editMessageText");

        urlBuilder.addQueryParameter("chat_id", TELEGRAM_CHAT_ID);
        urlBuilder.addQueryParameter("message_id", String.valueOf(messageId));
        urlBuilder.addQueryParameter("text", message);
        urlBuilder.addQueryParameter("parse_mode", "HTML");

        Request request = new Request.Builder()
                .url(urlBuilder.build())
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                System.err.println("Ошибка редактирования сообщения в Telegram: " + response.code());
                return false;
            }
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    private static class MissedCallInfo {
        String callerNumber;
        String contextStartTime;
        int duration;
        long timestampMillis;
        boolean callbackNotified = false;
        int missedCount = 1;

        public MissedCallInfo(String callerNumber, String contextStartTime, int duration, long timestampMillis) {
            this.callerNumber = callerNumber;
            this.contextStartTime = contextStartTime;
            this.duration = duration;
            this.timestampMillis = timestampMillis;
        }
    }
}
