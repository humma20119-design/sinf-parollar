package uz.sinf.parollar;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Faollashtirish oynasi (kalit kiritish) va administrator uchun kalit yaratish oynasi. */
public class LicenseActivity extends Activity {

    private static final String GREEN = "#1F4D3A";
    private LinearLayout box;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor(GREEN));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#F4F7F5"));
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(28), dp(20), dp(28));
        sv.addView(box);
        setContentView(sv);
        if (getIntent().getBooleanExtra("admin", false)) showAdmin(); else showActivate();
    }

    // ------------------------------------------------ faollashtirish
    private void showActivate() {
        box.removeAllViews();
        title("SVU — faollashtirish");
        text("Ilovadan foydalanish uchun shu telefonni faollashtirish kerak. Quyidagi kodni ilova egasiga yuboring va u bergan kalitni kiriting.");
        final String code = License.deviceCode(this);
        TextView c = new TextView(this);
        c.setText(code);
        c.setTextSize(30);
        c.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        c.setTextColor(Color.parseColor(GREEN));
        c.setGravity(Gravity.CENTER);
        c.setTextIsSelectable(true);
        c.setPadding(0, dp(18), 0, dp(10));
        box.addView(c);
        LinearLayout row = row();
        row.addView(btn("Nusxalash", false, v -> copy(code)), weight());
        row.addView(btn("Yuborish", false, v -> share("SVU qurilma kodim: " + code)), weight());
        box.addView(row);

        final EditText key = input("Faollashtirish kaliti");
        box.addView(btn("📋 Nusxadagi kalitni qo'yish", false, v -> key.setText(clip())));
        box.addView(btn("Faollashtirish", true, v -> {
            if (License.activate(this, key.getText().toString())) {
                Toast.makeText(this, "Faollashtirildi ✓", Toast.LENGTH_SHORT).show();
                startActivity(new Intent(this, MainActivity.class));
                finish();
            } else {
                Toast.makeText(this, "Kalit noto'g'ri yoki muddati o'tgan", Toast.LENGTH_LONG).show();
            }
        }));
        TextView adm = text("Administrator");
        adm.setTextColor(Color.parseColor("#8AA197"));
        adm.setGravity(Gravity.CENTER);
        adm.setPadding(0, dp(40), 0, 0);
        adm.setOnClickListener(v -> showAdmin());
        // Oldingi xato haqida ma'lumot (bo'lsa) — tuzatish uchun skrinshot qilish mumkin
        String crash = getSharedPreferences("sinf_data", MODE_PRIVATE).getString("last_crash", "");
        if (!crash.isEmpty() && crash.contains("| v" + BuildInfo.version(this))) {   // eski versiyalardagi xatolar ko'rsatilmaydi
            TextView ct = text("Oxirgi xato:\n" + (crash.length() > 600 ? crash.substring(0, 600) : crash));
            ct.setTextSize(11);
            ct.setTextColor(Color.parseColor("#A04040"));
            ct.setTextIsSelectable(true);
            ct.setPadding(0, dp(20), 0, 0);
        }
    }

    // ------------------------------------------------ administrator
    private void showAdmin() {
        box.removeAllViews();
        title("Kalit yaratish");
        if (!License.hasAdmin(this)) {
            text("Bu bo'lim faqat ilova egasi uchun. Sizga berilgan maxfiy administrator kalitini kiriting — u faqat shu telefonda saqlanadi.");
            final EditText s = input("Maxfiy administrator kaliti");
            box.addView(btn("📋 Nusxadagini qo'yish", false, v -> s.setText(clip())));
            box.addView(btn("Saqlash", true, v -> {
                if (License.setAdmin(this, s.getText().toString())) {
                    Toast.makeText(this, "Saqlandi", Toast.LENGTH_SHORT).show();
                    showAdmin();
                } else Toast.makeText(this, "Bu kalit to'g'ri emas", Toast.LENGTH_LONG).show();
            }));
            back();
            return;
        }
        text("Foydalanuvchi yuborgan qurilma kodini kiriting va muddatni tanlang.");
        final EditText code = input("Qurilma kodi, masalan 7F3K9-Q2MXA");
        box.addView(btn("Shu telefonning kodi", false, v -> code.setText(License.deviceCode(this))));

        final RadioGroup rg = new RadioGroup(this);
        String[] opts = {"Cheksiz", "1 yil", "6 oy", "1 oy"};
        for (int i = 0; i < opts.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(100 + i);
            r.setText(opts[i]);
            r.setTextSize(16);
            rg.addView(r);
        }
        rg.check(100);
        rg.setPadding(0, dp(10), 0, dp(6));
        box.addView(rg);

        final TextView out = new TextView(this);
        out.setTextIsSelectable(true);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextSize(13);
        out.setPadding(dp(10), dp(10), dp(10), dp(10));
        out.setBackgroundColor(Color.WHITE);
        out.setVisibility(View.GONE);

        final LinearLayout actions = row();
        actions.setVisibility(View.GONE);

        box.addView(btn("Kalit yaratish", true, v -> {
            String c = License.normCode(code.getText().toString());
            if (c.length() != 11) { Toast.makeText(this, "Kod 10 ta belgidan iborat bo'lishi kerak", Toast.LENGTH_LONG).show(); return; }
            String exp = "0";
            int sel = rg.getCheckedRadioButtonId() - 100;
            if (sel > 0) {
                Calendar cal = Calendar.getInstance();
                if (sel == 1) cal.add(Calendar.YEAR, 1);
                if (sel == 2) cal.add(Calendar.MONTH, 6);
                if (sel == 3) cal.add(Calendar.MONTH, 1);
                exp = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(cal.getTime());
            }
            try {
                final String k = License.signWithAdmin(this, c, exp);
                out.setText(k);
                out.setVisibility(View.VISIBLE);
                actions.removeAllViews();
                actions.addView(btn("Nusxalash", false, x -> copy(k)), weight());
                actions.addView(btn("Yuborish", false, x -> share(k)), weight());
                actions.setVisibility(View.VISIBLE);
                if (c.equals(License.deviceCode(this)) && !License.isActive(this)) {
                    License.activate(this, k);
                    Toast.makeText(this, "Shu telefon ham faollashtirildi", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "Xato: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }));
        box.addView(out, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(actions);

        // ---- Sinf ruxsati: shu qurilma kodiga ko'proq sinf
        title("Ko'proq sinfga ruxsat");
        text("Odatda har bir telefon " + License.BASE_CLASSES + " ta sinf yarata oladi. Yuqoridagi qurilma kodi uchun nechta sinfga ruxsat berishni yozing.");
        final EditText cnt = input("Sinflar soni, masalan 5");
        cnt.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);

        final TextView cOut = new TextView(this);
        cOut.setTextIsSelectable(true);
        cOut.setTypeface(Typeface.MONOSPACE);
        cOut.setTextSize(13);
        cOut.setPadding(dp(10), dp(10), dp(10), dp(10));
        cOut.setBackgroundColor(Color.WHITE);
        cOut.setVisibility(View.GONE);
        final LinearLayout cActions = row();
        cActions.setVisibility(View.GONE);

        box.addView(btn("Sinf ruxsati kalitini yaratish", true, v -> {
            String c = License.normCode(code.getText().toString());
            if (c.length() != 11) { Toast.makeText(this, "Avval qurilma kodini kiriting", Toast.LENGTH_LONG).show(); return; }
            int n;
            try { n = Integer.parseInt(cnt.getText().toString().trim()); } catch (Exception e) { n = 0; }
            if (n < 1 || n > 999) { Toast.makeText(this, "Sinflar sonini 1 dan 999 gacha yozing", Toast.LENGTH_LONG).show(); return; }
            try {
                final String k = License.signClassKey(this, c, n);
                cOut.setText(k);
                cOut.setVisibility(View.VISIBLE);
                cActions.removeAllViews();
                cActions.addView(btn("Nusxalash", false, x -> copy(k)), weight());
                cActions.addView(btn("Yuborish", false, x -> share("SVU sinf ruxsati kaliti (" + n2(k) + " ta sinf):\n" + k)), weight());
                cActions.setVisibility(View.VISIBLE);
            } catch (Exception e) {
                Toast.makeText(this, "Xato: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }));
        box.addView(cOut, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(cActions);
        back();
    }

    private static String n2(String classKey) {
        int d = classKey.indexOf('-');
        return d > 1 ? classKey.substring(1, d) : "?";
    }

    private void back() {
        box.addView(btn(License.isActive(this) ? "Ilovaga qaytish" : "Orqaga", false, v -> {
            if (License.isActive(this)) { startActivity(new Intent(this, MainActivity.class)); finish(); }
            else showActivate();
        }));
    }

    // ------------------------------------------------ yordamchilar
    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.parseColor(GREEN));
        t.setPadding(0, 0, 0, dp(10));
        box.addView(t);
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTextColor(Color.parseColor("#33443B"));
        t.setLineSpacing(0, 1.15f);
        box.addView(t);
        return t;
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(16);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        box.addView(e, lp);
        return e;
    }

    private Button btn(String s, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(s);
        b.setTextSize(16);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(primary ? GREEN : "#E3ECE6"));
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setTextColor(primary ? Color.WHITE : Color.parseColor(GREEN));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        lp.setMargins(dp(4), dp(10), dp(4), 0);
        return lp;
    }

    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("SVU", s));
        Toast.makeText(this, "Nusxalandi", Toast.LENGTH_SHORT).show();
    }

    private String clip() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            return t == null ? "" : t.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private void share(String s) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, s);
        startActivity(Intent.createChooser(i, "Yuborish"));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
