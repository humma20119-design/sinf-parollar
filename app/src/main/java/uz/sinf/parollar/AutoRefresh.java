package uz.sinf.parollar;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SubMenu;

/** Kirgandan keyin avtomatik yangilash sozlamasi (umumiy). */
final class AutoRefresh {
    static final int OFF = 0, ONCE = 1, EVERY = 2;

    private static final int BASE_ID = 900, GROUP = 9;
    private static final int[][] OPTIONS = {
            {OFF, 0}, {ONCE, 5}, {ONCE, 10}, {EVERY, 5}, {EVERY, 30}, {EVERY, 60}};
    private static final String[] LABELS = {
            "O'chiq", "Kirgach 1 marta (5 soniyadan keyin)", "Kirgach 1 marta (10 soniyadan keyin)",
            "Har 5 soniyada", "Har 30 soniyada", "Har 1 daqiqada"};

    private AutoRefresh() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE);
    }

    static int mode(Context c) {
        return prefs(c).getInt("auto_mode", ONCE);
    }

    static int seconds(Context c) {
        return prefs(c).getInt("auto_sec", 5);
    }

    static void addSubMenu(Context c, Menu menu, int order) {
        SubMenu sm = menu.addSubMenu(0, BASE_ID - 1, order, "Avto-yangilash…");
        int m = mode(c), s = seconds(c);
        for (int i = 0; i < OPTIONS.length; i++) {
            MenuItem it = sm.add(GROUP, BASE_ID + i, i, LABELS[i]);
            it.setChecked(OPTIONS[i][0] == m && (m == OFF || OPTIONS[i][1] == s));
        }
        sm.setGroupCheckable(GROUP, true, true);
    }

    /** Menyu bandi avto-yangilashga tegishli bo'lsa, saqlaydi va true qaytaradi. */
    static boolean handle(Context c, int itemId) {
        int i = itemId - BASE_ID;
        if (itemId == BASE_ID - 1) return true;
        if (i < 0 || i >= OPTIONS.length) return false;
        prefs(c).edit().putInt("auto_mode", OPTIONS[i][0]).putInt("auto_sec", OPTIONS[i][1]).apply();
        return true;
    }

    static String label(Context c) {
        int m = mode(c), s = seconds(c);
        if (m == OFF) return "Avto-yangilash o'chirildi";
        return m == ONCE ? "Kirgach " + s + " soniyadan keyin 1 marta yangilanadi"
                : "Har " + s + " soniyada yangilanadi";
    }
}
