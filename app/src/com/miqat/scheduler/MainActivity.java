package com.miqat.scheduler;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Phase 1: link by QR, read the tagged messages in Saved Messages, schedule one message
 * to a chosen chat at a chosen time, and show what Telegram has queued.
 */
public class MainActivity extends Activity implements Td.Listener {

    private static final int INK = 0xFF251F21;
    private static final int INK2 = 0xFF585254;
    private static final int TEAL = 0xFF73A89A;
    private static final int SAND = 0xFFF4EFEC;
    private static final int RED = 0xFFED313E;

    private static final int REQ_NOTIFICATIONS = 41;

    private LinearLayout root;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Td td;
    private SharedPreferences prefs;

    private long myId;
    private String myName = "";
    private String authState = "";
    private final Map<Long, String> chatTitles = new LinkedHashMap<>();
    private final List<Msg> tagged = new ArrayList<>();

    private long targetChatId;
    private String targetTitle = "السيف مسج";
    private Msg selected;
    private long selectedEpoch;
    private String lastError = "";

    private TextView loginStatus;
    private EditText phoneInput;
    private EditText codeInput;
    private EditText passwordInput;
    private String phone = "";
    private String screen = "";
    private LinearLayout contentList;

    static class Msg {
        long id;
        String text;
        String kind;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("miqat", Context.MODE_PRIVATE);
        targetChatId = prefs.getLong("target", 0L);
        targetTitle = prefs.getString("targetTitle", "السيف مسج");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.WHITE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        td = new Td(this);
        showWelcome();
    }

    @Override
    protected void onDestroy() {
        if (td != null) td.stop();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- UI helpers

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void clear() {
        root.removeAllViews();
    }

    private TextView title(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(24);
        t.setTextColor(INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(12));
        root.addView(t);
        return t;
    }

    private TextView body(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(INK);
        t.setLineSpacing(dp(4), 1f);
        t.setPadding(0, 0, 0, dp(10));
        root.addView(t);
        return t;
    }

    private TextView note(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(color);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setBackgroundColor(SAND);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        root.addView(t, lp);
        return t;
    }

    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.bottomMargin = dp(8);
        root.addView(b, lp);
        return b;
    }

    private void space() {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
    }

    // ---------------------------------------------------------------- screens

    private void showWelcome() {
        clear();
        title("ميقات");
        body("التطبيق بيقرا الرسايل اللي بتعلّمها في السيف مسج، ويحجزها على تليجرام نفسه في وقت تختاره. تليجرام هو اللي بيبعت في الميعاد.");
        body("مش بوت، ومش إرسال جماعي، ومش بيقرا أي محادثة غير السيف مسج بتاعك.");
        note("التطبيق بيتصل بحسابك كجهاز إضافي. تليجرام بتحط الحسابات اللي بتدخل بأدوات غير رسمية تحت المراقبة، والاستخدام الآلي الكثيف ممكن يعرّض الحساب للحظر. التطبيق بيمشي بمعدل بشري، بس المخاطرة مش بتتلغي.", INK2);
        button("ابدأ", v -> showPermissions());
        button("المخاطرة والخصوصية", v -> showRisk());
    }

    private void showRisk() {
        clear();
        title("المخاطرة والخصوصية");
        body("المخاطرة: تليجرام بتحط الحسابات اللي بتدخل بأدوات غير رسمية تحت المراقبة، والاستخدام الآلي الكثيف ممكن يعرّض حسابك للحظر.");
        body("اللي التطبيق بيعمله عشان يقلل المخاطرة: بيشتغل بمعدل بشري، وبيسقّف عدد الرسايل، ومفيهوش أي إرسال جماعي.");
        body("الخصوصية: مفيش سيرفر، ومفيش تحليلات، ومفيش بيانات بتطلع من التليفون. الجلسة متخزنة على تليفونك مشفّرة، ومفتاحها في خزنة مفاتيح أندرويد.");
        body("إلغاء الجلسة: من التطبيق نفسه، أو من تليجرام: الإعدادات، الأجهزة، ميقات، إنهاء.");
        button("فهمت", v -> showWelcome());
    }

    private void showPermissions() {
        clear();
        title("الأذونات");
        body("التطبيق محتاج إذن الإشعارات عشان يقولك لو حاجة وقفت. استثناء البطارية اختياري، بس من غيره التعبئة ممكن تتأخر على أجهزة زي شاومي وسامسونج.");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            button("اسمح بالإشعارات", v -> requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS));
        } else {
            note("الإشعارات مفعّلة.", TEAL);
        }
        button("استثناء من توفير البطارية", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "مش قادر أفتح الإعدادات", Toast.LENGTH_SHORT).show();
            }
        });
        button("التالي", v -> showLogin());
    }

    private void showLogin() {
        clear();
        screen = "login";
        title("الدخول");
        body("اكتب رقم تليفونك بالصيغة الدولية، وهيوصلك كود جوه تطبيق تليجرام على نفس التليفون.");
        phoneInput = field("رقم التليفون", phone, InputType.TYPE_CLASS_PHONE);
        button("أرسل الكود", v -> sendPhone());
        loginStatus = body(authState.equals("authorizationStateWaitPhoneNumber")
                ? "بنجهّز الاتصال بتليجرام..." : "");
        button("المخاطرة والخصوصية", v -> showRisk());
    }

    private void showLoginCode() {
        clear();
        screen = "login";
        title("الكود");
        body("الكود بيوصل من «تليجرام» جوه تطبيق تليجرام نفسه. بدّل للتطبيق، انسخ الكود، وارجع هنا.");
        codeInput = field("الكود", "", InputType.TYPE_CLASS_NUMBER);
        button("الصق", v -> {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    String pasted = String.valueOf(cm.getPrimaryClip().getItemAt(0).coerceToText(this));
                    codeInput.setText(pasted.replaceAll("[^0-9]", ""));
                }
            } catch (Exception ignored) {
            }
        });
        button("تأكيد", v -> sendCode());
        loginStatus = body("");
        button("طلب كود جديد", v -> showLogin());
    }

    private void showLoginPassword() {
        clear();
        screen = "login";
        title("باسورد التحقق بخطوتين");
        body("الحساب عليه باسورد إضافي. اكتبه هنا عشان نكمّل.");
        passwordInput = field("الباسورد", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        button("تأكيد", v -> sendPassword());
        loginStatus = body("");
    }

    private EditText field(String hint, String value, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(inputType);
        e.setTextSize(16);
        root.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private void sendPhone() {
        String raw = phoneInput == null ? "" : phoneInput.getText().toString();
        String digits = raw.replaceAll("[^0-9+]", "");
        if (digits.startsWith("00")) digits = "+" + digits.substring(2);
        if (!digits.startsWith("+") || digits.length() < 8) {
            if (loginStatus != null) loginStatus.setText("اكتب الرقم بالصيغة الدولية، مثلاً +201234567890");
            return;
        }
        phone = digits;
        prefs.edit().putString("phone", phone).apply();
        if (loginStatus != null) loginStatus.setText("بنطلب الكود...");
        JSONObject req = new JSONObject();
        try {
            req.put("@type", "setAuthenticationPhoneNumber");
            req.put("phone_number", phone);
            JSONObject st = new JSONObject();
            st.put("@type", "phoneNumberAuthenticationSettings");
            st.put("allow_flash_call", false);
            st.put("allow_missed_call", false);
            st.put("is_current_phone_number", true);
            st.put("has_unknown_phone_number", false);
            st.put("allow_sms_retriever_api", false);
            st.put("firebase_authentication_settings",
                    new JSONObject().put("@type", "firebaseAuthenticationSettingsAndroid"));
            st.put("authentication_tokens", new JSONArray());
            req.put("settings", st);
            td.send(req);
        } catch (Exception e) {
            if (loginStatus != null) loginStatus.setText("مش قادر أبعت الطلب.");
        }
    }

    private void sendCode() {
        String code = codeInput == null ? "" : codeInput.getText().toString().replaceAll("[^0-9]", "");
        if (code.length() < 3) {
            if (loginStatus != null) loginStatus.setText("الكود ناقص.");
            return;
        }
        if (loginStatus != null) loginStatus.setText("بنتحقق...");
        JSONObject req = new JSONObject();
        try {
            req.put("@type", "checkAuthenticationCode");
            req.put("code", code);
            td.send(req);
        } catch (Exception ignored) {
        }
    }

    private void sendPassword() {
        String pw = passwordInput == null ? "" : passwordInput.getText().toString();
        if (pw.isEmpty()) {
            if (loginStatus != null) loginStatus.setText("اكتب الباسورد.");
            return;
        }
        if (loginStatus != null) loginStatus.setText("بنتحقق...");
        JSONObject req = new JSONObject();
        try {
            req.put("@type", "checkAuthenticationPassword");
            req.put("password", pw);
            td.send(req);
        } catch (Exception ignored) {
        }
    }

    private void showContent() {
        clear();
        screen = "content";
        title("المحتوى");
        body("اكتب رسالتك في السيف مسج وحط العلامة في آخرها. التطبيق بيقرا الرسايل اللي فيها العلامة بس.");
        final EditText tag = new EditText(this);
        tag.setInputType(InputType.TYPE_CLASS_TEXT);
        tag.setText(prefs.getString("tag", "جدول"));
        tag.setHint("العلامة");
        root.addView(tag, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        button("تحديث", v -> {
            prefs.edit().putString("tag", tag.getText().toString().trim()).apply();
            loadTagged();
        });
        button("افتح السيف مسج", v -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("tg://"));
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "مش قادر أفتح تليجرام", Toast.LENGTH_SHORT).show();
            }
        });
        space();
        contentList = new LinearLayout(this);
        contentList.setOrientation(LinearLayout.VERTICAL);
        root.addView(contentList);
        renderContentList();
        space();
        button("الرئيسية", v -> showHome());
        loadTagged();
    }

    private void renderContentList() {
        if (contentList == null) return;
        contentList.removeAllViews();
        if (tagged.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("مفيش رسايل معلّمة لسه. اكتب رسالتك في السيف مسج وحط العلامة في آخرها، وبعدين اضغط تحديث.");
            t.setTextColor(INK2);
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            t.setBackgroundColor(SAND);
            contentList.addView(t);
            return;
        }
        TextView head = new TextView(this);
        head.setText("لقينا " + tagged.size() + " رسالة معلّمة. اضغط على أي واحدة عشان تجدولها.");
        head.setTextColor(TEAL);
        head.setPadding(dp(12), dp(10), dp(12), dp(10));
        head.setBackgroundColor(SAND);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(8);
        contentList.addView(head, hlp);
        for (Msg m : tagged) {
            Button b = new Button(this);
            String line = m.text.replace('\n', ' ');
            if (line.length() > 70) line = line.substring(0, 70) + "…";
            b.setText(line + "  ·  " + m.kind);
            b.setAllCaps(false);
            b.setTextSize(14);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> showSchedule(m));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            contentList.addView(b, lp);
        }
    }

    private void showSchedule(Msg m) {
        selected = m;
        clear();
        screen = "schedule";
        title("جدولة رسالة");
        String line = m.text.replace('\n', ' ');
        if (line.length() > 160) line = line.substring(0, 160) + "…";
        note(line, INK);
        body("الهدف: " + targetTitle);
        final TextView when = body(selectedEpoch == 0 ? "اختار الوقت." : "هتتبعت في " + format(selectedEpoch));
        button("اختار الوقت", v -> pickDateTime(when));
        button("تغيير الهدف", v -> pickTarget(when));
        button("جدولة", v -> {
            if (selectedEpoch == 0) {
                Toast.makeText(this, "اختار الوقت الأول", Toast.LENGTH_SHORT).show();
                return;
            }
            schedule(selected, selectedEpoch);
        });
        button("رجوع", v -> showContent());
    }

    private void showHome() {
        clear();
        screen = "home";
        title("ميقات");
        String state = myId == 0 ? "محتاج ربط." : "متصل" + (myName.isEmpty() ? "" : " باسم " + myName);
        note(state, myId == 0 ? RED : TEAL);
        if (!lastError.isEmpty()) note(lastError, RED);
        body("الهدف: " + targetTitle);
        body("الرسايل المجدولة (من تليجرام):");
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        scheduledView = list;
        button("تحديث", v -> {
            loadScheduled();
            Toast.makeText(this, "بحدث...", Toast.LENGTH_SHORT).show();
        });
        button("جدولة رسالة", v -> {
            if (myId == 0) {
                showLogin();
            } else {
                showContent();
            }
        });
        if (myId == 0) {
            button("الدخول", v -> showLogin());
        }
        if (myId != 0) loadScheduled();
    }

    private LinearLayout scheduledView;

    // ---------------------------------------------------------------- actions

    private void sendTdlibParameters() {
        try {
            File db = new File(getFilesDir(), "tdlib/db");
            File files = new File(getFilesDir(), "tdlib/files");
            db.mkdirs();
            files.mkdirs();
            byte[] key = SecretStore.databaseKey(this);
            JSONObject p = new JSONObject();
            p.put("@type", "setTdlibParameters");
            p.put("use_test_dc", false);
            p.put("database_directory", db.getAbsolutePath());
            p.put("files_directory", files.getAbsolutePath());
            p.put("database_encryption_key", Base64.encodeToString(key, Base64.NO_WRAP));
            p.put("use_file_database", true);
            p.put("use_chat_info_database", true);
            p.put("use_message_database", true);
            p.put("use_secret_chats", false);
            p.put("api_id", BuildSecrets.API_ID);
            p.put("api_hash", BuildSecrets.API_HASH);
            p.put("system_language_code", "en");
            p.put("device_model", "Miqat");
            p.put("system_version", "Android " + Build.VERSION.RELEASE);
            p.put("application_version", "0.1");
            p.put("enable_storage_optimizer", true);
            p.put("ignore_file_names", false);
            td.send(p);
        } catch (Exception e) {
            ui.post(() -> {
                lastError = "مش قادر أجهّز التخزين: " + e.getClass().getSimpleName();
                showHome();
            });
        }
    }

    private void loadChats() {
        td.send("{\"@type\":\"getChats\",\"@extra\":\"chats\",\"chat_list\":{\"@type\":\"chatListMain\"},\"limit\":100}");
    }

    private void loadTagged() {
        if (myId == 0) return;
        td.send("{\"@type\":\"getChatHistory\",\"@extra\":\"hist\",\"chat_id\":" + myId
                + ",\"from_message_id\":0,\"offset\":0,\"limit\":100,\"only_local\":false}");
    }

    private void loadScheduled() {
        if (targetChatId == 0) return;
        td.send("{\"@type\":\"getChatScheduledMessages\",\"@extra\":\"sched\",\"chat_id\":" + targetChatId + "}");
    }

    private void schedule(Msg m, long epochSeconds) {
        JSONObject req = new JSONObject();
        try {
            req.put("@type", "forwardMessages");
            req.put("@extra", "fwd");
            req.put("chat_id", targetChatId);
            req.put("from_chat_id", myId);
            req.put("message_ids", new JSONArray().put(m.id));
            JSONObject opts = new JSONObject();
            opts.put("@type", "messageSendOptions");
            JSONObject when = new JSONObject();
            when.put("@type", "messageSchedulingStateSendAtDate");
            when.put("send_date", epochSeconds);
            opts.put("scheduling_state", when);
            req.put("options", opts);
            td.send(req);
        } catch (Exception e) {
            Toast.makeText(this, "مش قادر أبعت الطلب", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- pickers

    private void pickDateTime(TextView when) {
        final Calendar c = Calendar.getInstance();
        new DatePickerDialog(this, (view, y, m, d) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(y, m, d);
            new TimePickerDialog(MainActivity.this, (tv, h, min) -> {
                picked.set(Calendar.HOUR_OF_DAY, h);
                picked.set(Calendar.MINUTE, min);
                picked.set(Calendar.SECOND, 0);
                long epoch = picked.getTimeInMillis() / 1000L;
                if (epoch <= System.currentTimeMillis() / 1000L) {
                    Toast.makeText(this, "الوقت ده فات. اختار وقت جاي.", Toast.LENGTH_LONG).show();
                    return;
                }
                selectedEpoch = epoch;
                when.setText("هتتبعت في " + format(epoch));
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void pickTarget(TextView when) {
        final List<Long> ids = new ArrayList<>(chatTitles.keySet());
        final List<String> labels = new ArrayList<>();
        for (Long id : ids) labels.add(chatTitles.get(id));
        labels.add(0, "السيف مسج");
        ids.add(0, myId);
        new AlertDialog.Builder(this)
                .setTitle("الشات الهدف")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    targetChatId = ids.get(which);
                    targetTitle = labels.get(which);
                    prefs.edit().putLong("target", targetChatId)
                            .putString("targetTitle", targetTitle).apply();
                    showSchedule(selected);
                })
                .show();
    }

    private String format(long epochSeconds) {
        SimpleDateFormat f = new SimpleDateFormat("d MMM yyyy، h:mm a", new Locale("ar"));
        return f.format(new Date(epochSeconds * 1000L));
    }

    // ---------------------------------------------------------------- TDLib updates

    @Override
    public void onUpdate(JSONObject u) {
        String type = u.optString("@type");
        final String extra = u.optString("@extra");

        if ("updateAuthorizationState".equals(type)) {
            JSONObject st = u.optJSONObject("authorization_state");
            final String s = st == null ? "" : st.optString("@type");
            final String link = st == null ? "" : st.optString("link");
            ui.post(() -> onAuthState(s, link));
            return;
        }

        if ("updateConnectionState".equals(type)) {
            JSONObject cs = u.optJSONObject("connection_state");
            final String s = cs == null ? "" : cs.optString("@type");
            ui.post(() -> {
                if (loginStatus != null && "connectionStateConnecting".equals(s)) {
                    loginStatus.setText("بنتصل بتليجرام...");
                }
            });
            return;
        }

        if ("updateNewChat".equals(type) || "updateChatTitle".equals(type)) {
            JSONObject chat = u.optJSONObject("chat");
            if (chat != null) {
                final long id = chat.optLong("id");
                final String t = chat.optString("title");
                if (id != 0 && !t.isEmpty()) {
                    ui.post(() -> chatTitles.put(id, t));
                }
            }
            return;
        }

        if (!extra.isEmpty()) {
            ui.post(() -> onResponse(extra, u));
        }
    }

    private void onAuthState(String state, String link) {
        authState = state;
        switch (state) {
            case "authorizationStateWaitTdlibParameters":
                sendTdlibParameters();
                break;
            case "authorizationStateWaitEncryptionKey":
                try {
                    byte[] key = SecretStore.databaseKey(this);
                    td.send("{\"@type\":\"checkDatabaseEncryptionKey\",\"encryption_key\":\""
                            + Base64.encodeToString(key, Base64.NO_WRAP) + "\"}");
                } catch (Exception e) {
                    lastError = "مش قادر أفتح التخزين المشفّر.";
                }
                break;
            case "authorizationStateWaitPhoneNumber":
                if ("login".equals(screen) && loginStatus != null) {
                    loginStatus.setText("جاهز. اكتب رقمك واضغط أرسل الكود.");
                }
                break;
            case "authorizationStateWaitCode":
                showLoginCode();
                break;
            case "authorizationStateWaitPassword":
                showLoginPassword();
                break;
            case "authorizationStateReady":
                td.send("{\"@type\":\"getMe\",\"@extra\":\"me\"}");
                loadChats();
                break;
            case "authorizationStateClosed":
                if (td != null) td.stop();
                break;
            default:
                break;
        }
    }

    private void onResponse(String extra, JSONObject u) {
        if ("error".equals(u.optString("@type"))) {
            lastError = translateError(u.optInt("code"), u.optString("message"));
            if ("login".equals(screen) && loginStatus != null) {
                loginStatus.setText(lastError);
            }
            return;
        }
        switch (extra) {
            case "me": {
                myId = u.optLong("id");
                String first = u.optString("first_name");
                String last = u.optString("last_name");
                myName = (first + " " + last).trim();
                if (targetChatId == 0) {
                    targetChatId = myId;
                    prefs.edit().putLong("target", targetChatId).putString("targetTitle", "السيف مسج").apply();
                }
                showHome();
                loadTagged();
                break;
            }
            case "hist": {
                tagged.clear();
                JSONArray arr = u.optJSONArray("messages");
                String tag = prefs.getString("tag", "جدول");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        if (m == null) continue;
                        JSONObject content = m.optJSONObject("content");
                        if (content == null) continue;
                        String ctype = content.optString("@type");
                        String text = "";
                        String kind = "رسالة";
                        if ("messageText".equals(ctype)) {
                            JSONObject t = content.optJSONObject("text");
                            text = t == null ? "" : t.optString("text");
                        } else if ("messagePhoto".equals(ctype)) {
                            JSONObject cap = content.optJSONObject("caption");
                            text = cap == null ? "" : cap.optString("text");
                            kind = "صورة";
                        } else if ("messageVideo".equals(ctype)) {
                            JSONObject cap = content.optJSONObject("caption");
                            text = cap == null ? "" : cap.optString("text");
                            kind = "فيديو";
                        } else if ("messageDocument".equals(ctype)) {
                            JSONObject cap = content.optJSONObject("caption");
                            text = cap == null ? "" : cap.optString("text");
                            kind = "ملف";
                        } else if ("messageVoiceNote".equals(ctype)) {
                            JSONObject cap = content.optJSONObject("caption");
                            text = cap == null ? "" : cap.optString("text");
                            kind = "فويس";
                        } else {
                            continue;
                        }
                        if (!text.contains(tag)) continue;
                        Msg msg = new Msg();
                        msg.id = m.optLong("id");
                        msg.text = text.replace(tag, "").trim();
                        msg.kind = kind;
                        tagged.add(msg);
                    }
                }
                if ("content".equals(screen)) renderContentList();
                break;
            }
            case "sched": {
                if (scheduledView == null) break;
                scheduledView.removeAllViews();
                JSONArray arr = u.optJSONArray("messages");
                if (arr == null || arr.length() == 0) {
                    TextView t = new TextView(this);
                    t.setText("مفيش رسايل مجدولة.");
                    t.setTextColor(INK2);
                    scheduledView.addView(t);
                } else {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        if (m == null) continue;
                        long when = 0;
                        JSONObject st = m.optJSONObject("scheduling_state");
                        if (st != null) when = st.optLong("send_date");
                        String text = "";
                        JSONObject content = m.optJSONObject("content");
                        if (content != null) {
                            JSONObject t2 = content.optJSONObject("text");
                            if (t2 != null) text = t2.optString("text");
                        }
                        TextView t = new TextView(this);
                        t.setText((when > 0 ? format(when) : "?") + "  ·  "
                                + (text.length() > 60 ? text.substring(0, 60) + "…" : text));
                        t.setTextColor(INK);
                        t.setTextSize(14);
                        t.setPadding(0, dp(6), 0, dp(6));
                        scheduledView.addView(t);
                    }
                }
                break;
            }
            case "fwd": {
                lastError = "";
                long when = selectedEpoch;
                ui.post(() -> {
                    Toast.makeText(this, "اتجدولت في " + format(when), Toast.LENGTH_LONG).show();
                    showHome();
                });
                break;
            }
            default:
                break;
        }
    }

    private String translateError(int code, String message) {
        String m = message == null ? "" : message;
        if (m.contains("SCHEDULE_TOO_MUCH") || m.contains("too much")) {
            return "تليجرام رفض الجدولة: الرصيف وصل الحد الأقصى.";
        }
        if (m.contains("ScheduleDateTooLate") || m.contains("too late") || m.contains("DATE")) {
            return "تليجرام رفض التاريخ: أقصى مدة للجدولة سنة تقريبًا.";
        }
        if (m.contains("CHAT_WRITE_FORBIDDEN") || m.contains("not enough rights")) {
            return "مش قادر أكتب في الشات ده. ممكن تكون اتعمل بلوك أو اتشلت من الجروب.";
        }
        if (m.contains("PEER_ID_INVALID")) {
            return "الشات الهدف اتشال أو اتقفل.";
        }
        if (m.contains("PHONE_NUMBER_INVALID")) {
            return "الرقم مش صحيح. اكتبه بالصيغة الدولية، مثلاً +201234567890.";
        }
        if (m.contains("PHONE_CODE_INVALID")) {
            return "الكود غلط. راجع الأرقام وجرب تاني.";
        }
        if (m.contains("PHONE_CODE_EXPIRED")) {
            return "الكود انتهت صلاحيته. اطلب كود جديد.";
        }
        if (m.contains("PASSWORD_HASH_INVALID")) {
            return "الباسورد غلط. جرب تاني.";
        }
        if (m.contains("PHONE_NUMBER_BANNED")) {
            return "الرقم ده محظور عند تليجرام.";
        }
        if (m.contains("FLOOD_WAIT") || code == 429) {
            return "تليجرام طلب استنى شوية قبل ما نطلب كود تاني. استنى وجرب بعدها.";
        }
        if (m.contains("AUTH_KEY_UNREGISTERED") || m.contains("Unauthorized") || code == 401) {
            return "الجلسة اتلغت. اربط تاني.";
        }
        return "تليجرام رفض الطلب: " + m;
    }
}
