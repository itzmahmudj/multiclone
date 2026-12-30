package dev.echo.sample;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class Hello extends Activity {
    private TextView text;
    private File marker;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(17);
        text = new TextView(this);
        text.setGravity(17);
        text.setTextSize(18);
        marker = new File(getCacheDir(), "sample.txt");
        box.addView(text);
        Button seed = new Button(this);
        seed.setText(R.string.seed);
        box.addView(seed);
        seed.setOnClickListener(v -> {
            try {
                String id = UUID.randomUUID().toString();
                getSharedPreferences("state", MODE_PRIVATE).edit().putString("id", id).apply();
                Files.write(new File(getFilesDir(), "sample.txt").toPath(), id.getBytes(StandardCharsets.UTF_8));
                Files.write(marker.toPath(), id.getBytes(StandardCharsets.UTF_8));
                Files.write(new File(getCodeCacheDir(), "sample.bin").toPath(), new byte[512 * 1024]);
                show();
            } catch (Exception e) { text.setText(R.string.error); }
        });
        setContentView(box);
    }
    @Override public void onResume() { super.onResume(); show(); }
    private void show() {
        try {
            File data = new File(getFilesDir(),"sample.txt");
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            text.setText(getString(R.string.hello) + " v" + version + "\n" +
                "SharedPreferences\n" + getSharedPreferences("state",MODE_PRIVATE).getString("id","—") +
                "\nfiles/\n" + (data.exists() ? new String(Files.readAllBytes(data.toPath()), StandardCharsets.UTF_8) : "—") + "\ncache/" + "\n" + getPackageName() + "\n\n" +
                (marker.exists() ? new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8) : getString(R.string.empty)) + "\n");
        } catch (Exception e) { text.setText(R.string.error); }
    }
}
