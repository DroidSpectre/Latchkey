package io.latchkey.bridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScanActivity extends Activity
        implements SurfaceHolder.Callback, Camera.PreviewCallback {
    static final String EXTRA_PAYLOAD = "payload";
    private static final int REQ_CAMERA = 21;

    private FrameLayout root;
    private SurfaceView preview;
    private TextView status;
    private LinearLayout permissionPanel;
    private TextView permissionBody;
    private Button permissionPrimary;
    private Camera camera;
    private ExecutorService decoder;
    private boolean surfaceReady;
    private boolean cameraAsked;
    private final AtomicBoolean decoding = new AtomicBoolean();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cameraAsked = getSharedPreferences(MainActivity.UI_PREFS, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_CAMERA_ASKED, false);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        status = new TextView(this);
        status.setText("Point the camera at the Latchkey QR code");
        status.setTextColor(Color.WHITE);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(14), dp(24), dp(14));
        status.setBackgroundColor(0xB3000000);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        statusParams.topMargin = dp(48);
        root.addView(status, statusParams);
        root.addView(buildPermissionPanel(), permissionParams());
        setContentView(root);
        applyInsets();
        decoder = Executors.newSingleThreadExecutor();
        setResult(RESULT_CANCELED);
        updatePermissionUi();
        if (!hasCameraPermission() && !cameraAsked) {
            requestCameraPermission();
        }
    }

    private LinearLayout buildPermissionPanel() {
        permissionPanel = new LinearLayout(this);
        permissionPanel.setOrientation(LinearLayout.VERTICAL);
        permissionPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        permissionPanel.setPadding(dp(22), dp(20), dp(22), dp(16));
        permissionPanel.setBackground(Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        permissionPanel.setElevation(dp(10));
        permissionPanel.setVisibility(View.GONE);

        TextView title = Ui.text(this, "Camera access needed", 20f, Ui.TEXT, Ui.sansBold());
        permissionPanel.addView(title);
        permissionBody = Ui.text(this, "", 12.5f, Ui.MUTED, Ui.sans());
        permissionBody.setLineSpacing(0f, 1.12f);
        permissionBody.setPadding(0, dp(7), 0, 0);
        permissionPanel.addView(permissionBody);

        permissionPrimary = Ui.button(this, "Allow camera", Ui.KIND_PRIMARY, Ui.TEAL, false);
        permissionPrimary.setOnClickListener(v -> permissionAction());
        LinearLayout.LayoutParams primary = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        primary.topMargin = dp(16);
        permissionPanel.addView(permissionPrimary, primary);

        Button settings = Ui.button(this, "Open settings", Ui.KIND_SECONDARY, Ui.TEAL, false);
        settings.setOnClickListener(v -> openCameraSettings());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        sp.topMargin = dp(7);
        permissionPanel.addView(settings, sp);

        Button cancel = Ui.button(this, "Cancel", Ui.KIND_MUTED, Ui.FAINT, false);
        cancel.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        cp.topMargin = dp(7);
        permissionPanel.addView(cancel, cp);
        return permissionPanel;
    }

    private FrameLayout.LayoutParams permissionParams() {
        int margin = dp(26);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        params.leftMargin = margin;
        params.rightMargin = margin;
        return params;
    }

    private void applyInsets() {
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    top = bars.top;
                    bottom = bars.bottom;
                }
                view.setPadding(0, 0, 0, bottom);
                ViewGroup.LayoutParams raw = status.getLayoutParams();
                if (raw instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) raw;
                    params.topMargin = dp(48) + top;
                    status.setLayoutParams(params);
                }
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    private void updatePermissionUi() {
        boolean granted = hasCameraPermission();
        boolean blocked = cameraAsked && !granted
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
        if (granted) {
            permissionPanel.setVisibility(View.GONE);
            status.setText("Point the camera at the Latchkey QR code");
            if (surfaceReady) {
                openCamera();
            }
            return;
        }
        closeCamera();
        permissionPanel.setVisibility(View.VISIBLE);
        status.setText("Camera access is off");
        if (blocked) {
            permissionBody.setText("Camera access is blocked. Enable it in Android Settings, "
                    + "then return here to scan the pairing QR code. "
                    + "Latchkey never saves or uploads photos.");
            Ui.styleButton(this, permissionPrimary, "Open settings",
                    Ui.KIND_PRIMARY, Ui.RED, false);
            permissionPrimary.setContentDescription("Open camera settings");
        } else {
            permissionBody.setText("Allow camera access to scan the pairing QR code. "
                    + "Latchkey never saves or uploads photos.");
            Ui.styleButton(this, permissionPrimary, "Allow camera",
                    Ui.KIND_PRIMARY, Ui.TEAL, false);
            permissionPrimary.setContentDescription("Allow camera access");
        }
    }

    private void permissionAction() {
        if (hasCameraPermission()) {
            updatePermissionUi();
            return;
        }
        if (cameraAsked
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            openCameraSettings();
            return;
        }
        if (cameraAsked) {
            showRationale();
            return;
        }
        requestCameraPermission();
    }

    private void showRationale() {
        new AlertDialog.Builder(this)
                .setTitle("Allow camera access?")
                .setMessage("Latchkey uses the camera only to scan a pairing QR code. "
                        + "No photos are saved or uploaded.")
                .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        requestCameraPermission();
                    }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    private void requestCameraPermission() {
        cameraAsked = true;
        getSharedPreferences(MainActivity.UI_PREFS, MODE_PRIVATE).edit()
                .putBoolean(MainActivity.PREF_CAMERA_ASKED, true).apply();
        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
    }

    private void openCameraSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception failure) {
            Toast.makeText(this, "App settings unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) {
            return;
        }
        cameraAsked = true;
        getSharedPreferences(MainActivity.UI_PREFS, MODE_PRIVATE).edit()
                .putBoolean(MainActivity.PREF_CAMERA_ASKED, true).apply();
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        updatePermissionUi();
        if (!granted) {
            Toast.makeText(this, "Camera permission is required to scan a pairing code",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (hasCameraPermission()) {
            openCamera();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        closeCamera();
    }

    private void openCamera() {
        if (camera != null || !surfaceReady || !hasCameraPermission()) {
            return;
        }
        try {
            camera = Camera.open();
            if (camera == null) {
                throw new IllegalStateException("no camera");
            }
            Camera.Parameters parameters = camera.getParameters();
            Camera.Size size = chooseSize(parameters.getSupportedPreviewSizes());
            if (size != null) {
                parameters.setPreviewSize(size.width, size.height);
            }
            if (parameters.getSupportedFocusModes() != null
                    && parameters.getSupportedFocusModes()
                    .contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            camera.setParameters(parameters);
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(preview.getHolder());
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Exception failure) {
            closeCamera();
            Toast.makeText(this, "Camera is unavailable", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void closeCamera() {
        Camera current = camera;
        camera = null;
        if (current != null) {
            try {
                current.setPreviewCallback(null);
                current.stopPreview();
            } catch (Exception ignored) {
            }
            try {
                current.release();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera source) {
        if (data == null || source == null || !decoding.compareAndSet(false, true)) {
            return;
        }
        Camera.Size size;
        try {
            size = source.getParameters().getPreviewSize();
        } catch (Exception failure) {
            decoding.set(false);
            return;
        }
        final byte[] copy = data.clone();
        final int width = size.width;
        final int height = size.height;
        decoder.submit(new Runnable() {
            @Override
            public void run() {
                Result result = decode(copy, width, height);
                if (result == null) {
                    decoding.set(false);
                    return;
                }
                final String text = result.getText();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setResult(RESULT_OK, new Intent().putExtra(EXTRA_PAYLOAD, text));
                        finish();
                    }
                });
            }
        });
    }

    private static Result decode(byte[] data, int width, int height) {
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(
                    data, width, height, 0, 0, width, height, false);
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
            Map<DecodeHintType, Object> hints =
                    new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
            hints.put(DecodeHintType.POSSIBLE_FORMATS,
                    Collections.singletonList(BarcodeFormat.QR_CODE));
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            return new MultiFormatReader().decode(bitmap, hints);
        } catch (Exception failure) {
            return null;
        }
    }

    private static Camera.Size chooseSize(java.util.List<Camera.Size> sizes) {
        if (sizes == null || sizes.isEmpty()) {
            return null;
        }
        Camera.Size best = null;
        for (Camera.Size size : sizes) {
            long pixels = (long) size.width * size.height;
            if (size.width >= 640 && size.height >= 480) {
                if (best == null || pixels < (long) best.width * best.height) {
                    best = size;
                }
            }
        }
        return best != null ? best : sizes.get(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        cameraAsked = getSharedPreferences(MainActivity.UI_PREFS, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_CAMERA_ASKED, false);
        updatePermissionUi();
    }

    @Override
    protected void onPause() {
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        if (decoder != null) {
            decoder.shutdownNow();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
