package com.jmreader.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * 翻译设置页（从左侧抽屉进入）。
 * <p>
 * 原来这些项混在「设置」里，用户每次要改翻译语言都得翻好几屏；现在单独一页，
 * 抽屉里一点就到，改完返回阅读页即生效（阅读页下一次翻页读新偏好）。
 */
public class TransActivity extends Activity {

    private LinearLayout body;

    /** 译文文字颜色候选（黑/深灰/红/蓝/棕/白）。 */
    private static final int[] TEXT_COLORS = {
            0xFF111111, 0xFF424242, 0xFFC62828, 0xFF1565C0, 0xFF5D4037, 0xFFFFFFFF};
    private static final String[] TEXT_COLOR_NAMES = {
            "黑色（默认）", "深灰", "红色", "蓝色", "棕色", "白色"};

    /** 白色底板不透明度候选。 */
    private static final int[] BG_ALPHAS = {242, 255, 205, 150, 90, 0};
    private static final String[] BG_ALPHA_NAMES = {
            "不透明 95%（默认）", "完全不透明", "较实 80%", "半透明 60%", "淡 35%", "完全透明（不盖原文）"};

    private interface BoolCb {
        void set(boolean v);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("翻译设置");
        Ui.applyWindow(this);

        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(dark() ? 0xFF121212 : Ui.BG);

        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.ACCENT);
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        TextView back = Ui.text(this, "‹ 返回", 15, 0xFFFFFFFF);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = Ui.text(this, "翻译设置", 18, 0xFFFFFFFF);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(Ui.dp(this, 14), 0, 0, 0);
        bar.addView(title, tlp);
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        body = Ui.col(this);
        body.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        build();
    }

    private boolean dark() {
        return Ui.isDark(this);
    }

    private void build() {
        body.removeAllViews();

        addSection("翻译");
        addToggle("打开漫画自动翻译", ReaderPrefs.transOn(this), v -> ReaderPrefs.setTransOn(this, v));
        addChoice("译文呈现方式", Trans.modeName(ReaderPrefs.transMode(this)), () -> {
            final String[] names = {
                    Trans.modeName(Trans.MODE_OVERLAY),
                    Trans.modeName(Trans.MODE_BESIDE),
                    Trans.modeName(Trans.MODE_LIST)};
            final int[] vals = {Trans.MODE_OVERLAY, Trans.MODE_BESIDE, Trans.MODE_LIST};
            single("译文呈现方式", names, indexOf(vals, ReaderPrefs.transMode(this)), (d, which) -> {
                ReaderPrefs.setTransMode(this, vals[which]);
                build();
            });
        });
        addChoice("原文语言", Trans.ocrName(ReaderPrefs.transOcrLang(this)), () -> {
            final String[] codes = Trans.OCR_LANGS;
            final String[] names = new String[codes.length];
            int checked = 0;
            for (int i = 0; i < codes.length; i++) {
                names[i] = Trans.ocrName(codes[i]);
                if (codes[i].equals(ReaderPrefs.transOcrLang(this))) checked = i;
            }
            single("原文语言", names, checked, (d, which) -> {
                ReaderPrefs.setTransOcrLang(this, codes[which]);
                build();
            });
        });
        addChoice("译成", Trans.langName(ReaderPrefs.transTarget(this)), () -> {
            final String[][] langs = Trans.LANGS;
            final String[] names = new String[langs.length];
            int checked = 0;
            for (int i = 0; i < langs.length; i++) {
                names[i] = langs[i][1];
                if (langs[i][0].equals(ReaderPrefs.transTarget(this))) checked = i;
            }
            single("译成", names, checked, (d, which) -> {
                ReaderPrefs.setTransTarget(this, langs[which][0]);
                build();
            });
        });
        addChoice("连续翻译页数", ReaderPrefs.transPages(this) + " 页", () -> {
            final String[] names = {"1 页", "2 页", "3 页", "5 页", "10 页"};
            final int[] vals = {1, 2, 3, 5, 10};
            single("连续翻译页数", names, indexOf(vals, ReaderPrefs.transPages(this)), (d, which) -> {
                ReaderPrefs.setTransPages(this, vals[which]);
                build();
            });
        });
        addChoice("译文大小", transScaleLabel(), () -> {
            final String[] names = {"小", "标准", "大", "特大"};
            final float[] vals = {0.8f, 1f, 1.3f, 1.6f};
            int checked = 1;
            for (int i = 0; i < vals.length; i++) {
                if (Math.abs(vals[i] - ReaderPrefs.transScale(this)) < 0.01f) checked = i;
            }
            single("译文大小", names, checked, (d, which) -> {
                ReaderPrefs.setTransScale(this, vals[which]);
                build();
            });
        });
        addToggle("译文竖排（日漫风格）", ReaderPrefs.transVertical(this),
                v -> ReaderPrefs.setTransVertical(this, v));
        addChoice("译文文字颜色", colorLabel(), () -> {
            final String[] names = new String[TEXT_COLORS.length];
            int checked = 0;
            for (int i = 0; i < TEXT_COLORS.length; i++) {
                names[i] = TEXT_COLOR_NAMES[i];
                if (TEXT_COLORS[i] == ReaderPrefs.transTextColor(this)) checked = i;
            }
            single("译文文字颜色", names, checked, (d, which) -> {
                ReaderPrefs.setTransTextColor(this, TEXT_COLORS[which]);
                build();
            });
        });
        addChoice("白色背景透明度", alphaLabel(), () -> {
            final String[] names = new String[BG_ALPHAS.length];
            int checked = 0;
            for (int i = 0; i < BG_ALPHAS.length; i++) {
                names[i] = BG_ALPHA_NAMES[i];
                if (BG_ALPHAS[i] == ReaderPrefs.transBgAlpha(this)) checked = i;
            }
            single("白色背景透明度", names, checked, (d, which) -> {
                ReaderPrefs.setTransBgAlpha(this, BG_ALPHAS[which]);
                build();
            });
        });
        addChoice("OCR 接口 Key", keyLabel(), this::editTransKey);

        addSection("说明");
        addInfo("关于翻译", "识别用 ocr.space 的云端接口（每月 25000 次免费），翻译用 MyMemory。\n"
                + "内置的公共 Key 有频率限制，偶尔会提示失败；在 ocr.space/ocrapi/freekey "
                + "用邮箱申请一个自己的 Key 填进来就稳定了。\n"
                + "译文不写入磁盘，每翻到一页现识别现翻译。\n"
                + "阅读页也在菜单里留了一份快捷入口（翻译：…）。");

        body.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    // ------------------------------------------------------------- 行控件

    private void addSection(String text) {
        TextView tv = Ui.text(this, text, 13, Ui.ACCENT);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 6));
        body.addView(tv);
    }

    private LinearLayout rowBase() {
        LinearLayout row = Ui.row(this);
        row.setBackgroundColor(dark() ? 0xFF1E1E1E : 0xFFFFFFFF);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        row.setClickable(true);
        return row;
    }

    private TextView labelText(String s) {
        return Ui.text(this, s, 15, dark() ? 0xFFE0E0E0 : Ui.TEXT);
    }

    private View hline() {
        View v = new View(this);
        v.setBackgroundColor(dark() ? 0xFF2A2A2A : 0xFFEEEEEE);
        return v;
    }

    private void addChoice(String label, String value, Runnable onClick) {
        LinearLayout row = rowBase();
        row.addView(labelText(label), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = Ui.text(this, value, 13, dark() ? 0xFF9E9E9E : Ui.TEXT2);
        v.setGravity(android.view.Gravity.END);
        row.addView(v);
        row.setOnClickListener(x -> onClick.run());
        body.addView(row);
        body.addView(hline(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    private void addToggle(String label, boolean value, final BoolCb cb) {
        LinearLayout row = rowBase();
        row.addView(labelText(label), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(this);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, checked) -> cb.set(checked));
        row.addView(sw);
        row.setOnClickListener(x -> {
            sw.setChecked(!sw.isChecked());
            cb.set(!value);
        });
        body.addView(row);
        body.addView(hline(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    private void addInfo(String head, String msg) {
        LinearLayout box = Ui.col(this);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        TextView h = Ui.text(this, head, 13, dark() ? 0xFFBDBDBD : Ui.TEXT2);
        box.addView(h);
        TextView t = Ui.text(this, msg, 12, dark() ? 0xFF8A8A8A : Ui.TEXT2);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        box.addView(t);
        body.addView(box);
    }

    private void single(String title, String[] names, int checked,
                        DialogInterface.OnClickListener onPick) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(names, checked, onPick)
                .setNegativeButton("取消", null)
                .show();
    }

    private static int indexOf(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    // ------------------------------------------------------------- 文案

    private String transScaleLabel() {
        float s = ReaderPrefs.transScale(this);
        if (s < 0.9f) return "小";
        if (s > 1.5f) return "特大";
        if (s > 1.1f) return "大";
        return "标准";
    }

    private String keyLabel() {
        String k = ReaderPrefs.transKey(this);
        if (k == null || k.length() == 0) return "未填（用公共 Key）";
        if (k.length() <= 8) return "已填 " + k;
        return "已填 " + k.substring(0, 4) + "…" + k.substring(k.length() - 4);
    }

    private String colorLabel() {
        int c = ReaderPrefs.transTextColor(this);
        for (int i = 0; i < TEXT_COLORS.length; i++) if (TEXT_COLORS[i] == c) return TEXT_COLOR_NAMES[i];
        return "自定义";
    }

    private String alphaLabel() {
        int a = ReaderPrefs.transBgAlpha(this);
        for (int i = 0; i < BG_ALPHAS.length; i++) if (BG_ALPHAS[i] == a) return BG_ALPHA_NAMES[i];
        return a + " / 255";
    }

    private void editTransKey() {
        final EditText ed = new EditText(this);
        ed.setHint("粘贴 ocr.space 的 API Key");
        ed.setText(ReaderPrefs.transKey(this));
        ed.setTextSize(14);
        ed.setSingleLine(true);
        ed.setInputType(InputType.TYPE_CLASS_TEXT);
        ed.setTextColor(Ui.fg(this));
        ed.setHintTextColor(Ui.fg2(this));
        ed.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 8));
        new AlertDialog.Builder(this)
                .setTitle("OCR 接口 Key")
                .setMessage("留空则用公共 Key（有限流）。申请：ocr.space/ocrapi/freekey")
                .setView(ed)
                .setPositiveButton("保存", (d, w) -> {
                    ReaderPrefs.setTransKey(this, ed.getText().toString());
                    build();
                })
                .setNeutralButton("用公共 Key", (d, w) -> {
                    ReaderPrefs.setTransKey(this, "");
                    build();
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
