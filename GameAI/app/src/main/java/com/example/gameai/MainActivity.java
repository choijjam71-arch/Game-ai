package com.example.gameai;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(48, 120, 48, 48);
        TextView t = new TextView(this);
        t.setTextSize(18);
        t.setText("1. 아래 버튼 → ‘게임 따라하기 AI’ 켜기\n2. 게임 실행\n3. [녹화]를 누르고 플레이\n4. [정지] 후 [AI]를 누르기");
        Button btn = new Button(this);
        btn.setText("접근성 설정 열기");
        btn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        l.addView(t);
        l.addView(btn);
        setContentView(l);
    }
}
