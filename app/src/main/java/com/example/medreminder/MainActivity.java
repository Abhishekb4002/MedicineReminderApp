package com.example.medreminder;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationCompat;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Calendar;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private static final String CHANNEL_ID = "medicine_reminder_channel";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);

        // Enable JavaScript
        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setLoadWithOverviewMode(true);
        webSettings.setUseWideViewPort(true);

        // Set WebViewClient to handle page navigation
        webView.setWebViewClient(new WebViewClient());

        // Add JavaScript Interface
        webView.addJavascriptInterface(new WebAppInterface(this), "Android");

        // Load the HTML file from assets
        webView.loadUrl("file:///android_asset/index.html");

        // Create notification channel
        createNotificationChannel();

        // Handle back button press using OnBackPressedDispatcher
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        // Check if opened from notification
        handleNotificationIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleNotificationIntent(intent);
    }

    private void handleNotificationIntent(Intent intent) {
        if (intent != null && intent.hasExtra("medicineId")) {
            int medicineId = intent.getIntExtra("medicineId", -1);
            String response = intent.getStringExtra("response");

            if (medicineId != -1 && response != null) {
                // Call JavaScript function to handle response
                webView.post(() -> {
                    webView.evaluateJavascript(
                            "handleNotificationResponse(" + medicineId + ", '" + response + "')",
                            null
                    );
                });
            }
        }
    }

    public class WebAppInterface {
        Context context;

        WebAppInterface(Context c) {
            context = c;
        }

        @JavascriptInterface
        public void showToast(String message) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        }

        @JavascriptInterface
        public void showNotification(String medicineName, String dosage, String time, int medicineId) {
            // Create notification
            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Medicine Alert!")
                    .setContentText("Time to take " + medicineName + " (" + dosage + ")")
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText("It is time to take your medicine:\n" + medicineName + " (" + dosage + ")\nScheduled at " + time))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true);

            // Add Yes action
            Intent yesIntent = new Intent(context, NotificationActionReceiver.class);
            yesIntent.putExtra("medicineId", medicineId);
            yesIntent.putExtra("response", "yes");
            yesIntent.putExtra("action", "yes");
            PendingIntent yesPendingIntent = PendingIntent.getBroadcast(
                    context,
                    medicineId * 10 + 1,
                    yesIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            builder.addAction(android.R.drawable.ic_menu_save, "Yes", yesPendingIntent);

            // Add No action
            Intent noIntent = new Intent(context, NotificationActionReceiver.class);
            noIntent.putExtra("medicineId", medicineId);
            noIntent.putExtra("response", "no");
            noIntent.putExtra("action", "no");
            PendingIntent noPendingIntent = PendingIntent.getBroadcast(
                    context,
                    medicineId * 10 + 2,
                    noIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "No", noPendingIntent);

            // Show notification
            NotificationManager notificationManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            notificationManager.notify(medicineId, builder.build());
        }

        @JavascriptInterface
        public void updateMedicineAlarms(String medicinesJson) {
            try {
                JSONArray medicines = new JSONArray(medicinesJson);
                AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);

                for (int i = 0; i < medicines.length(); i++) {
                    JSONObject medicine = medicines.getJSONObject(i);
                    int id = medicine.getInt("id");
                    String time = medicine.getString("time");
                    String status = medicine.getString("status");

                    if (status.equals("pending")) {
                        // Parse time (24-hour format: HH:mm)
                        String[] timeParts = time.split(":");
                        int hour = Integer.parseInt(timeParts[0]);
                        int minute = Integer.parseInt(timeParts[1]);

                        // Set alarm
                        Calendar calendar = Calendar.getInstance();
                        calendar.set(Calendar.HOUR_OF_DAY, hour);
                        calendar.set(Calendar.MINUTE, minute);
                        calendar.set(Calendar.SECOND, 0);

                        // If time has passed today, set for tomorrow
                        if (calendar.getTimeInMillis() <= System.currentTimeMillis()) {
                            calendar.add(Calendar.DAY_OF_YEAR, 1);
                        }

                        Intent intent = new Intent(context, MedicineAlarmReceiver.class);
                        intent.putExtra("medicineId", id);
                        intent.putExtra("medicineName", medicine.getString("name"));
                        intent.putExtra("medicineDosage", medicine.getString("dosage"));
                        intent.putExtra("medicineTime", time);

                        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                                context,
                                id,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        );

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            alarmManager.setExactAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    calendar.getTimeInMillis(),
                                    pendingIntent
                            );
                        } else {
                            alarmManager.setExact(
                                    AlarmManager.RTC_WAKEUP,
                                    calendar.getTimeInMillis(),
                                    pendingIntent
                            );
                        }
                    } else {
                        // Cancel alarm if medicine is taken or missed
                        Intent intent = new Intent(context, MedicineAlarmReceiver.class);
                        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                                context,
                                id,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        );
                        alarmManager.cancel(pendingIntent);
                    }
                }
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = "Medicine Reminders";
            String description = "Notifications for medicine schedules";
            int importance = NotificationManager.IMPORTANCE_HIGH;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, name, importance);
            channel.setDescription(description);

            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
    }
}
