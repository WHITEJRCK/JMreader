package com.jmreader.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/** 登录页。 */
public class LoginActivity extends Activity {

    private EditText user, pass;
    private TextView status;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("登录");
        Ui.applyWindow(this);

        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.bg(this));
        root.setPadding(Ui.dp(this, 24), Ui.dp(this, 28), Ui.dp(this, 24), Ui.dp(this, 24));

        TextView hint = Ui.text(this, "使用你原本的漫画站点账号登录。\n登录后可收藏、追更、看评论。",
                13, Ui.fg2(this));
        hint.setLineSpacing(0, 1.3f);
        root.addView(hint);

        root.addView(Ui.space(this, 22));

        root.addView(Ui.text(this, "账号", 13, Ui.fg(this)));
        user = new EditText(this);
        user.setHint("用户名");
        user.setTextSize(15);
        user.setTextColor(Ui.fg(this));
        user.setHintTextColor(Ui.fg2(this));
        user.setSingleLine(true);
        user.setInputType(InputType.TYPE_CLASS_TEXT);
        root.addView(user);

        root.addView(Ui.space(this, 14));

        root.addView(Ui.text(this, "密码", 13, Ui.fg(this)));
        pass = new EditText(this);
        pass.setHint("密码");
        pass.setTextSize(15);
        pass.setTextColor(Ui.fg(this));
        pass.setHintTextColor(Ui.fg2(this));
        pass.setSingleLine(true);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(pass);

        root.addView(Ui.space(this, 24));

        TextView btn = Ui.button(this, "登录");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(btn, blp);
        btn.setOnClickListener(v -> doLogin());

        status = Ui.text(this, "", 12, 0xFFD32F2F);
        status.setPadding(0, Ui.dp(this, 12), 0, 0);
        root.addView(status);

        setContentView(root);
    }

    private void doLogin() {
        if (busy) return;
        String u = user.getText().toString().trim();
        String p = pass.getText().toString();
        if (u.length() == 0 || p.length() == 0) {
            status.setText("请填写账号和密码");
            return;
        }
        busy = true;
        status.setTextColor(Ui.fg2(this));
        status.setText("登录中…");
        Api.get(this).login(u, p, (v, e) -> {
            busy = false;
            if (!(v instanceof JSONObject)) {
                status.setTextColor(0xFFD32F2F);
                status.setText(e == null ? "登录失败" : e);
                return;
            }
            JSONObject o = (JSONObject) v;
            String jwt = o.optString("jwttoken", "");
            JSONObject mi = o.optJSONObject("memberInfo");
            String avs = mi == null ? "" : mi.optString("s", "");
            if (jwt.length() == 0) {
                status.setTextColor(0xFFD32F2F);
                status.setText("返回数据异常，登录失败");
                return;
            }
            Api.get(this).setLogin(jwt, avs);
            status.setTextColor(0xFF2E7D32);
            status.setText("登录成功");
            Ui.toast(this, "登录成功");
            finish();
        });
    }
}
