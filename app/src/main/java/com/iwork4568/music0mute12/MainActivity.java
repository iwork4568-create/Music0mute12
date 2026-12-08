package com.iwork4568.music0mute12;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_VIDEO = 20;
    private static final String CHANNEL_ID = "extract_complete";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView status;
    private Button chooseButton;
    private File outputFile;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        createNotificationChannel();
        buildScreen();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
        }
    }

    private void buildScreen() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(34), dp(24), dp(24));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFFF7F7FA);

        TextView title = new TextView(this);
        title.setText("استخراج الصوت من فيديو");
        title.setTextSize(25);
        title.setTextColor(0xFF171923);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView explanation = new TextView(this);
        explanation.setText("اختر ملف فيديو محفوظًا على جهازك وتملك حق استخدامه. يُستخرج مسار الصوت محليًا على الهاتف بصيغة M4A؛ لا يُرفع الملف إلى GitHub أو أي خادم.");
        explanation.setTextSize(16);
        explanation.setTextColor(0xFF4A5568);
        explanation.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.setMargins(0, dp(18), 0, dp(24));
        root.addView(explanation, ep);

        chooseButton = new Button(this);
        chooseButton.setText("اختيار فيديو من الجهاز");
        root.addView(chooseButton, new LinearLayout.LayoutParams(-1, -2));
        chooseButton.setOnClickListener(v -> pickVideo());

        status = new TextView(this);
        status.setText("لن يعالج التطبيق روابط YouTube. استخدم ملفًا تملكه أو لديك إذن بمعالجته.");
        status.setTextSize(15);
        status.setTextColor(0xFF4A5568);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(0, dp(24), 0, dp(16));
        root.addView(status, sp);
        setContentView(root);
    }

    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        startActivityForResult(intent, PICK_VIDEO);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_VIDEO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) { }
        chooseButton.setEnabled(false);
        status.setText("جارٍ استخراج مسار الصوت على هذا الجهاز…");
        worker.execute(() -> {
            try {
                File result = extractAudio(uri);
                main.post(() -> showSuccess(result));
            } catch (Exception e) {
                main.post(() -> {
                    chooseButton.setEnabled(true);
                    status.setText("تعذّر استخراج الصوت: " + (e.getMessage() == null ? "تنسيق غير مدعوم" : e.getMessage()));
                    Toast.makeText(this, "لم يُنتج ملف صوت", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private File extractAudio(Uri uri) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean started = false;
        File outDir = new File(getExternalFilesDir(null), "Music");
        if (!outDir.exists() && !outDir.mkdirs()) throw new IOException("تعذر إنشاء مجلد الإخراج");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File out = new File(outDir, "audio-" + stamp + ".m4a");
        try {
            android.os.ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) throw new IOException("تعذر فتح الفيديو");
            try (android.os.ParcelFileDescriptor owned = pfd) {
                FileDescriptor fd = owned.getFileDescriptor();
                extractor.setDataSource(fd);
            }
            int audioTrack = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { audioTrack = i; break; }
            }
            if (audioTrack < 0) throw new IOException("الفيديو لا يحتوي على مسار صوت");
            extractor.selectTrack(audioTrack);
            MediaFormat inputFormat = extractor.getTrackFormat(audioTrack);
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outputTrack = muxer.addTrack(inputFormat);
            muxer.start();
            started = true;
            ByteBuffer buffer = ByteBuffer.allocateDirect(1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                buffer.clear();
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = extractor.getSampleFlags();
                muxer.writeSampleData(outputTrack, buffer, info);
                extractor.advance();
            }
            return out;
        } catch (Exception e) {
            if (out.exists()) out.delete();
            throw e;
        } finally {
            extractor.release();
            if (muxer != null) {
                try { if (started) muxer.stop(); } catch (Exception ignored) { }
                muxer.release();
            }
        }
    }

    private void showSuccess(File file) {
        outputFile = file;
        chooseButton.setEnabled(true);
        status.setText("اكتمل استخراج الصوت. الملف محفوظ داخل مساحة التطبيق ويمكن تشغيله أو مشاركته.");
        Button play = new Button(this);
        play.setText("تشغيل الملف");
        root.addView(play, new LinearLayout.LayoutParams(-1, -2));
        play.setOnClickListener(v -> openOutput());
        Button share = new Button(this);
        share.setText("مشاركة / حفظ الملف");
        root.addView(share, new LinearLayout.LayoutParams(-1, -2));
        share.setOnClickListener(v -> shareOutput());
        postCompletionNotification(file);
    }

    private Uri outputUri() {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", outputFile);
    }

    private void openOutput() {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(outputUri(), "audio/mp4");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, "تشغيل الملف الصوتي"));
        } catch (Exception e) { Toast.makeText(this, "لا يوجد تطبيق لتشغيل الصوت", Toast.LENGTH_SHORT).show(); }
    }

    private void shareOutput() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("audio/mp4");
        send.putExtra(Intent.EXTRA_STREAM, outputUri());
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "حفظ أو مشاركة الصوت"));
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "اكتمال استخراج الصوت", NotificationManager.IMPORTANCE_DEFAULT);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void postCompletionNotification(File file) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        Intent open = new Intent(this, MainActivity.class);
        android.app.PendingIntent pending = android.app.PendingIntent.getActivity(this, 1, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0));
        android.app.Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("اكتمل استخراج الصوت")
                .setContentText(file.getName() + " — افتح التطبيق لتشغيله أو حفظه")
                .setContentIntent(pending).setAutoCancel(true).build();
        NotificationManagerCompat.from(this).notify(1001, notification);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdown();
    }
}
