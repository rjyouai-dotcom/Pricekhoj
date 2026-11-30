package com.pricekhoj.android;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private EditText server, pincode, latitude, longitude;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF102A43);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 32, 28, 24);
        root.setBackgroundColor(0xFFF4F7FB);

        TextView title = new TextView(this);
        title.setText("PriceKhoj Assistant");
        title.setTextSize(26);
        title.setTextColor(0xFF102A43);
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("Set your PriceKhoj server and delivery location. Automatic comparison needs the two permissions below and your explicit consent.");
        note.setTextSize(14);
        note.setPadding(0, 12, 0, 18);
        root.addView(note);

        server = field(root, "PriceKhoj server URL (HTTPS)", "https://pricekhoj.onrender.com");
        pincode = field(root, "6-digit PIN code", "600100");
        latitude = field(root, "GPS latitude", "");
        longitude = field(root, "GPS longitude", "");

        Button locate = button("Get my current GPS location");
        root.addView(locate);
        locate.setOnClickListener(v -> getLocation());

        Button save = button("Save settings");
        root.addView(save);
        save.setOnClickListener(v -> {
            String base = server.getText().toString().trim().replaceAll("/+$", "");
            String pin = pincode.getText().toString().trim();
            if (!base.startsWith("https://")) {
                Toast.makeText(this, "Please enter your HTTPS PriceKhoj server URL.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!pin.matches("\\d{6}")) {
                Toast.makeText(this, "Please enter a valid 6-digit PIN code.", Toast.LENGTH_LONG).show();
                return;
            }
            getSharedPreferences("pricekhoj", MODE_PRIVATE).edit()
                .putString("server", base)
                .putString("pincode", pin)
                .putString("lat", latitude.getText().toString().trim())
                .putString("lon", longitude.getText().toString().trim())
                .apply();
            Toast.makeText(this, "Settings saved.", Toast.LENGTH_SHORT).show();
        });

        Button overlay = button("1. Allow display over other apps");
        root.addView(overlay);
        overlay.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });

        Button accessibility = button("2. Enable PriceKhoj product detection");
        root.addView(accessibility);
        accessibility.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        TextView warning = new TextView(this);
        warning.setText("Privacy and consent: Automatic detection uses Android Accessibility permission to inspect visible, non-editable text in supported shopping apps. It skips password and editable input fields and does not take screenshots. Do not enable it if you are uncomfortable. PriceKhoj sends a detected product name and your saved delivery location to its comparison server.");
        warning.setTextSize(12);
        warning.setTextColor(0xFF52606D);
        warning.setPadding(0, 20, 0, 0);
        root.addView(warning);

        setContentView(root);
        android.content.SharedPreferences prefs = getSharedPreferences("pricekhoj", MODE_PRIVATE);
        server.setText(prefs.getString("server", "https://pricekhoj.onrender.com"));
        pincode.setText(prefs.getString("pincode", "600100"));
        latitude.setText(prefs.getString("lat", ""));
        longitude.setText(prefs.getString("lon", ""));
    }

    private void getLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 41);
            return;
        }
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            Location best = null;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                Location found = lm.getLastKnownLocation(provider);
                if (found != null && (best == null || found.getTime() > best.getTime())) best = found;
            }
            if (best != null) {
                latitude.setText(String.valueOf(best.getLatitude()));
                longitude.setText(String.valueOf(best.getLongitude()));
                Toast.makeText(this, "Location filled. Tap Save settings.", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "No recent location yet. Turn on phone Location and try again.", Toast.LENGTH_LONG).show();
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "Please allow location permission.", Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 41) {
            boolean granted = false;
            for (int result : grantResults) if (result == PackageManager.PERMISSION_GRANTED) granted = true;
            if (granted) getLocation();
            else Toast.makeText(this, "Location permission is needed to compare local availability.", Toast.LENGTH_LONG).show();
        }
    }

    private EditText field(LinearLayout root, String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setHint(hint);
        e.setText(value);
        root.addView(e);
        return e;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        return b;
    }
}