package mango;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;

import org.json.*;

public class MangoMissedCallsNotifier {
    private static final String API_KEY = "hwq924a624uit3a9zuwin0e5s8rlcmqj";
    private static final String API_SALT = "96j11jyudi2xb2w1nj90aevscd3fqkoq";
    private static final String MANGO_API_URL_REQ = "https://app.mango-office.ru/vpbx/stats/calls/request";
    private static final String MANGO_API_URL_RES = "https://app.mango-office.ru/vpbx/stats/calls/result";

    private static final String TELEGRAM_TOKEN = "7688778937:AAGjPn_xqvxobAgmBBEfdtlraSlwmCSYee8";
    private static final String TELEGRAM_CHAT_ID = "-4986189716";
    private static final String TELEGRAM_API_URL = "https://api.telegram.org/bot" + TELEGRAM_TOKEN + "/";

    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm:ss");

    // Для отслеживания сообщений и перезвонов
    private static final Map<String, Integer> missedCallMsgIds = new HashMap<>();
    private static final Set<String> handledCalls = new HashSet<>();

    public static void main(String[] args) throws Exception {
        while (true) {
            try {
                checkCalls();
            } catch (Exception e) {
                e.printStackTrace();
            }
            Thread.sleep(60_000); // опрос каждую минуту
        }
    }

    private static void checkCalls() throws Exception {
        String startDate = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(new Date(System.currentTimeMillis() - 60 * 60 * 1000));
        String endDate = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(new Date());

        JSONObject reqJson = new JSONObject();
        reqJson.put("start_date", startDate);
        reqJson.put("end_date", endDate);
        JsonArray groupIds = new JsonArray();
//        groupIds.add(16606538);
//        groupIds.add(19200768);
//        groupIds.add(19201119);
//        groupIds.add(19201124);
//        groupIds.add(19201125);
//        groupIds.add(19201127);
//        groupIds.add(19201130);
//        groupIds.add(19201133);
        groupIds.add(19308225);
        requestBody.add("group_ids", groupIds);
        reqJson.put("limit", 100);
        reqJson.put("offset", 0);

        String requestResp = mangoPost(MANGO_API_URL_REQ, reqJson.toString());
        String key = new JSONObject(requestResp).getString("key");

        String resultResp = mangoPost(MANGO_API_URL_RES, new JSONObject().put("key", key).toString());
        JSONArray data = new JSONObject(resultResp).getJSONArray("data");

        for (int i = 0; i < data.length(); i++) {
            JSONObject entry = data.getJSONObject(i);
            JSONArray list = entry.getJSONArray("list");

            for (int j = 0; j < list.length(); j++) {
                JSONObject call = list.getJSONObject(j);
                String entryId = call.getString("entry_id");
                int contextType = call.getInt("context_type");
                int contextStatus = call.getInt("context_status");
                String caller = call.optString("caller_number", "");
                String called = call.optString("called_number", "");
                long ts = call.getLong("context_start_time") * 1000L;
                String timeStr = TIME_FORMAT.format(new Date(ts));

                // Пропущенный входящий
                if (contextType == 1 && contextStatus == 0) {
                    if (!handledCalls.contains(entryId)) {
                        int msgId = sendTelegramMessage("❌ Пропущенный звонок: " + caller + " → " + called + " в " + timeStr);
                        missedCallMsgIds.put(caller, msgId);
                        handledCalls.add(entryId);
                    }
                }

                // Исходящий — проверка перезвона
                if (contextType == 2 && missedCallMsgIds.containsKey(called)) {
                    int origMsgId = missedCallMsgIds.get(called);
                    replyToTelegramMessage(origMsgId, "✅ Перезвон выполнен в " + timeStr);
                    missedCallMsgIds.remove(called);
                }
            }
        }
    }

    private static String mangoPost(String urlStr, String body) throws Exception {
        String signature = sha256Hex(body + MANGO_API_SALT);

        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("vpbx-api-key", MANGO_API_KEY);
        conn.setRequestProperty("vpbx-signature", signature);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }

        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }

    private static int sendTelegramMessage(String text) throws Exception {
        URL url = new URL(TELEGRAM_API_URL + "sendMessage");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);

        String payload = "chat_id=" + TELEGRAM_CHAT_ID + "&text=" + URLEncoder.encode(text, "UTF-8");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.getBytes(StandardCharsets.UTF_8));
        }

        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String resp = br.readLine();
            JSONObject json = new JSONObject(resp);
            return json.getJSONObject("result").getInt("message_id");
        }
    }

    private static void replyToTelegramMessage(int messageId, String text) throws Exception {
        URL url = new URL(TELEGRAM_API_URL + "sendMessage");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);

        String payload = "chat_id=" + TELEGRAM_CHAT_ID
                + "&text=" + URLEncoder.encode(text, "UTF-8")
                + "&reply_to_message_id=" + messageId;
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.getBytes(StandardCharsets.UTF_8));
        }
        conn.getInputStream().close();
    }

    private static String sha256Hex(String data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] hash = md.digest(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder hexString = new StringBuilder();
        for (byte b : hash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        return hexString.toString().toUpperCase();
    }
}
