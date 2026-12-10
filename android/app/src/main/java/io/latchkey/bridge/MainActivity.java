package io.latchkey.bridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Latchkey main screen, 1.3.0-C UI.
 *
 * The shell (five pages, bottom tabs by default, switchable navigation drawer,
 * teal theme and component kit in {@link Ui}) is ported from the LocalKey
 * 1.3.0 variant C reference (flavors/C: DEFAULT_LAYOUT=tabs, LAYOUT_SWITCH=true).
 * All actions call the unchanged Latchkey 1.2.3 logic below (pairing, revoke,
 * key rotation, log view/export/clear, start/stop, permissions, battery).
 */
public final class MainActivity extends Activity {
    private static final int REQ_STORAGE = 11;
    private static final int REQ_NOTIFICATIONS = 12;
    private static final int REQ_SCAN = 13;
    private static final int REQ_CAMERA = 14;
    private static final int REQ_BT = 15;
    private static final int REQ_BT_ENABLE = 16;
    private static final int REQ_BT_DISCOVERABLE = 17;

    // Variant C: tabs by default, user may switch to drawer (persisted).
    static final String VARIANT = "C";
    static final String UI_PREFS = "latchkey_ui";
    static final String PREF_CAMERA_ASKED = "camera_asked";
    private static final String PREF_BT_ASKED = "bluetooth_asked";
    private static final String PREF_LAYOUT = "layout_mode";
    private static final String LAYOUT_TABS = "tabs";
    private static final String LAYOUT_DRAWER = "drawer";
    private static final String STATE_PAGE = "active_page";
    private static final int PAGE_HOME = 0;
    private static final int PAGE_SECURITY = 1;
    private static final int PAGE_AUDIT = 2;
    private static final int PAGE_SETTINGS = 3;
    private static final String[] PAGE_TITLES = {"Home", "Security", "Audit", "Settings"};

    private String layoutMode = LAYOUT_TABS;
    private int primaryMode;
    private int secondaryMode;
    private int styleMode;
    private TextView pageLabel;
    private final Accordion homeAccordion = new Accordion();
    private final Accordion settingsAccordion = new Accordion();
    private final Accordion securityAccordion = new Accordion();
    private final Accordion auditAccordion = new Accordion();
    private Collapsible homeBtHolder;
    private int activePage = PAGE_HOME;
    private View[] pages;
    private FrameLayout pageHost;
    private View drawerScrim;
    private LinearLayout drawerPanel;
    private boolean drawerOpen;
    private final List<NavBinding> navBindings = new ArrayList<NavBinding>();

    // Home
    private View statusDot;
    private TextView statusPill;
    private TextView statusText;
    private TextView endpointText;
    private Button startBtn;
    private TextView readinessCount;
    private TextView readinessHint;
    private TextView permText;
    private Button permBtn;
    private TextView notifyText;
    private Button notifyBtn;
    private TextView batteryText;
    private Button batteryBtn;
    private TextView cameraText;
    private Button cameraBtn;
    private TextView btPermissionState;
    private Button btPermissionAction;
    private boolean cameraAsked;
    private TextView statsText;
    // LAN
    private TextView pairHint;
    private Button pairBtn;
    private TextView pairingStateText;
    private Button pairingToggleBtn;
    private Button cancelLinkBtn;
    private TextView lanStatusText;
    private TextView lanPeersText;
    private Button lanToggleBtn;
    private Button lanShowBtn;
    private Button lanRevokeAllBtn;
    private LinearLayout lanPeersContainer;
    private LinearLayout lanSecurityPeersContainer;
    private String lastLanPeerSignature = "";
    private String lastLanSecuritySignature = "";
    private LinearLayout lanInterfaceContainer;
    private TextView lanInterfaceStatus;
    private String lastLanInterfaceSignature = "";
    private Dialog lanDialog;
    private TextView clientsText;
    private TextView clientsCount;
    private LinearLayout clientsContainer;
    private Button revokeClientsBtn;
    private TextView keyText;
    private TextView fingerprintText;
    private Button revealBtn;
    // Bluetooth
    private TextView btStatus;
    private TextView btSummary;
    private TextView btPairedSummary;
    private TextView btScanState;
    private TextView btPeersCount;
    private LinearLayout btPeersContainer;
    private LinearLayout btNearbyContainer;
    private Button homeBtDiscoverable;
    private Button homeBtScan;
    private Button homeBtRefresh;
    private ProgressBar homeBtProgress;
    private ProgressBar homeBtScanProgress;
    private Button btPeerRefresh;
    private android.widget.Switch btToggle;
    private boolean syncingSwitches;
    private boolean btScanning;
    private boolean btRefreshing;
    private long lastPeerStatusVersion;
    private BroadcastReceiver btReceiver;
    private BluetoothDevice pendingBondDevice;
    private String btDialogId;
    private final Map<String, BluetoothDevice> btDevices =
            new LinkedHashMap<String, BluetoothDevice>();
    // Audit
    private TextView auditSummary;
    private TextView auditText;
    private ScrollView auditScroll;
    private Button diagnosticBtn;
    private TextView diagnosticStatusPill;
    private TextView diagnosticSummary;
    private TextView diagnosticLastRun;
    private String lastDiagnosticPath;
    private String lastAuditText;

    private String key = "";
    private boolean keyVisible = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EventLog.init(this);
        EventLog.info("app", "create", "MainActivity created");
        ThemePalette.applySaved(this);
        String saved = getSharedPreferences(UI_PREFS, MODE_PRIVATE).getString(PREF_LAYOUT, LAYOUT_TABS);
        layoutMode = LAYOUT_DRAWER.equals(saved) ? LAYOUT_DRAWER : LAYOUT_TABS;
        primaryMode = ThemePalette.currentPrimary(this);
        secondaryMode = ThemePalette.currentSecondary(this);
        styleMode = ThemePalette.currentStyle(this);
        cameraAsked = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                .getBoolean(PREF_CAMERA_ASKED, false);
        if (savedInstanceState != null) {
            activePage = savedInstanceState.getInt(STATE_PAGE, PAGE_HOME);
            if (activePage < PAGE_HOME || activePage > PAGE_SETTINGS) activePage = PAGE_HOME;
        }
        View root = buildShell();
        setContentView(root);
        applyInsets(root);
        hardenTouches(getWindow().getDecorView());

        key = KeyStoreManager.getOrCreateKey(this);
        updateKeyViews();
        handleIntent(getIntent());
        refresh();
        refreshBluetoothPeers();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        if (intent.hasExtra(BluetoothPairing.EXTRA_ID)) {
            intent.removeExtra(BluetoothPairing.EXTRA_ID);
            selectPage(PAGE_HOME);
            if (homeBtHolder != null && homeAccordion.expanded != homeBtHolder) {
                toggleCollapsible(homeBtHolder);
            }
            getWindow().getDecorView().post(this::showCurrentBluetoothPairing);
        }
    }

    private static BluetoothDevice deviceExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_PAGE, activePage);
    }

    /** Edge-to-edge safe: pad the whole shell by system bars + display cutout. */
    private void applyInsets(View root) {
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                int left = insets.getSystemWindowInsetLeft();
                int top = insets.getSystemWindowInsetTop();
                int right = insets.getSystemWindowInsetRight();
                int bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    left = bars.left;
                    top = bars.top;
                    right = bars.right;
                    bottom = bars.bottom;
                }
                view.setPadding(left, top, right, bottom);
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    @Override
    protected void onResume() {
        super.onResume();
        EventLog.info("app", "resume", "MainActivity resumed");
        cameraAsked = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                .getBoolean(PREF_CAMERA_ASKED, false);
        BluetoothPairing.setListener(this::showBluetoothPairing);
        registerBtReceiver();
        handler.removeCallbacks(ticker);
        if (ServerRuntime.running && LatchkeyService.lanEnabled(this)
                && !ServerRuntime.lanRunning) {
            LatchkeyService.ensureLan(this);
        }
        if (ServerRuntime.running && LatchkeyService.btEnabled(this)
                && !LatchkeyService.isBtRunning()) {
            LatchkeyService.ensureBt(this);
        }
        refresh();
        if (activePage == PAGE_SECURITY) refreshBluetoothPeers();
        handler.post(this::showCurrentBluetoothPairing);
        handler.postDelayed(this::checkPendingBond, 800L);
        handler.postDelayed(ticker, 1000L);
    }

    @Override
    protected void onPause() {
        EventLog.info("app", "pause", "MainActivity paused");
        handler.removeCallbacks(ticker);
        BluetoothPairing.setListener(null);
        unregisterBtReceiver();
        if (keyVisible) {
            keyVisible = false;
            updateKeyViews();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        EventLog.info("app", "destroy", "MainActivity destroyed");
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (activePage != PAGE_HOME) {
            selectPage(PAGE_HOME);
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- shell

    private boolean isDrawerLayout() {
        return LAYOUT_DRAWER.equals(layoutMode);
    }

    private View buildShell() {
        pages = new View[] { buildHomePage(), buildSecurityPage(),
                buildAuditPage(), buildSettingsPage() };
        pageHost = new FrameLayout(this);
        pageHost.setBackgroundColor(Ui.BG);
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == activePage ? View.VISIBLE : View.GONE);
            pageHost.addView(pages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return isDrawerLayout() ? buildDrawerShell() : buildTabShell();
    }

    private View buildTabShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(appBar(false), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(bottomNav(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateNavigation();
        updatePageLabel();
        return root;
    }

    private View buildDrawerShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(appBar(true), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(Color.BLACK);
        drawerScrim.setAlpha(0f);
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setClickable(true);
        drawerScrim.setContentDescription("Close navigation");
        drawerScrim.setOnClickListener(v -> closeDrawer());
        root.addView(drawerScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawerPanel = buildDrawer();
        int screen = getResources().getDisplayMetrics().widthPixels;
        // Never wider than the screen minus a 54dp tap-out strip (small phones).
        int width = Math.min(Ui.dp(this, 310), Math.max(Math.min(Ui.dp(this, 260), screen - Ui.dp(this, 54)),
                screen - Ui.dp(this, 54)));
        root.addView(drawerPanel, new FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        drawerPanel.setVisibility(View.INVISIBLE);
        drawerPanel.setTranslationX(-width);
        updateNavigation();
        updatePageLabel();
        return root;
    }

    private View appBar(boolean menuMode) {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BG);
        bar.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 8));
        if (menuMode) {
            bar.addView(navIconButton(R.drawable.ic_menu, "Open navigation", this::openDrawer),
                    new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        } else {
            bar.addView(Ui.iconBox(this, R.drawable.ic_key, Ui.TEAL, 36, 19),
                    new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        }
        TextView title = Ui.text(this, "Latchkey", 22f, Ui.TEXT, Ui.sansBold());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.leftMargin = Ui.dp(this, 11);
        bar.addView(title, titleParams);
        pageLabel = Ui.text(this,
                "\u2022 " + PAGE_TITLES[activePage] + " \u2022 0 Cards", 14f,
                activePage == PAGE_SECURITY ? Ui.RED : Ui.TEAL, Ui.sansMedium());
        pageLabel.setSingleLine(true);
        pageLabel.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = Ui.dp(this, 8);
        bar.addView(pageLabel, labelParams);
        bar.addView(Ui.pill(this, "v" + ServerRuntime.VERSION,
                Ui.MUTED, Ui.withAlpha(Ui.BORDER, 120), Ui.BORDER));
        return bar;
    }

    private View bottomNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(Ui.BG);
        bar.addView(Ui.divider(this));
        LinearLayout items = row();
        items.setGravity(Gravity.CENTER);
        items.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        items.addView(tabItem(PAGE_HOME, "Home", R.drawable.ic_home), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        items.addView(tabItem(PAGE_SECURITY, "Security", R.drawable.ic_shield), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        items.addView(tabItem(PAGE_AUDIT, "Audit", R.drawable.ic_log), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        items.addView(tabItem(PAGE_SETTINGS, "Settings", R.drawable.ic_settings), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        bar.addView(items);
        return bar;
    }

    private View tabItem(final int page, String label, int iconRes) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label);
        item.setOnClickListener(v -> selectPage(page));
        ImageView icon = Ui.icon(this, iconRes, Ui.MUTED, 21);
        item.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 21), Ui.dp(this, 21)));
        TextView text = Ui.text(this, label, 10.5f, Ui.MUTED, Ui.sansMedium());
        text.setGravity(Gravity.CENTER);
        text.setPadding(0, Ui.dp(this, 3), 0, 0);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(text, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        navBindings.add(new NavBinding(item, icon, text, page));
        return item;
    }

    private LinearLayout buildDrawer() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 22));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Ui.CARD_DEEP);
        background.setStroke(Ui.dp(this, 1), Ui.BORDER);
        float radius = Ui.dp(this, 24);
        background.setCornerRadii(new float[] { 0, 0, radius, radius, radius, radius, 0, 0 });
        panel.setBackground(background);
        panel.setElevation(Ui.dp(this, 18));
        panel.setClickable(true);

        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.iconBox(this, R.drawable.ic_key, Ui.TEAL, 44, 23),
                new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        copy.addView(Ui.text(this, "Latchkey", 23f, Ui.TEXT, Ui.sansBold()));
        copy.addView(Ui.text(this, "v" + ServerRuntime.VERSION, 10.5f, Ui.MUTED, Ui.mono()));
        header.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(navIconButton(R.drawable.ic_close, "Close navigation", this::closeDrawer),
                new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        panel.addView(header);

        TextView label = Ui.section(this, "Navigation");
        label.setPadding(0, Ui.dp(this, 28), 0, Ui.dp(this, 8));
        panel.addView(label);
        panel.addView(drawerItem(PAGE_HOME, "Home", R.drawable.ic_home));
        panel.addView(drawerItem(PAGE_SECURITY, "Security", R.drawable.ic_shield));
        panel.addView(drawerItem(PAGE_AUDIT, "Audit", R.drawable.ic_log));
        panel.addView(drawerItem(PAGE_SETTINGS, "Settings", R.drawable.ic_settings));
        panel.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
        panel.addView(Ui.divider(this));
        TextView note = Ui.text(this, "Loopback only · AES-256-GCM\nVariant " + VARIANT
                + " · port " + ServerRuntime.PORT, 10f, Ui.FAINT, Ui.sans());
        note.setLineSpacing(Ui.dp(this, 3), 1f);
        note.setPadding(0, Ui.dp(this, 14), 0, 0);
        panel.addView(note);
        return panel;
    }

    private View drawerItem(final int page, String label, int iconRes) {
        LinearLayout item = row();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label);
        item.setOnClickListener(v -> selectPage(page));
        ImageView icon = Ui.icon(this, iconRes, Ui.MUTED, 22);
        item.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView text = Ui.text(this, label, 15f, Ui.MUTED, Ui.sansMedium());
        text.setPadding(Ui.dp(this, 13), 0, 0, 0);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        navBindings.add(new NavBinding(item, icon, text, page));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        params.topMargin = Ui.dp(this, 3);
        item.setLayoutParams(params);
        return item;
    }

    private FrameLayout navIconButton(int iconRes, String description, final Runnable action) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.card(this, Ui.withAlpha(Ui.CARD, 170), Ui.BORDER, 11));
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(description);
        box.addView(Ui.icon(this, iconRes, Ui.MUTED, 21), new FrameLayout.LayoutParams(
                Ui.dp(this, 21), Ui.dp(this, 21), Gravity.CENTER));
        box.setOnClickListener(v -> action.run());
        return box;
    }

    private void updateNavigation() {
        for (NavBinding binding : navBindings) {
            boolean selected = binding.page == activePage;
            binding.container.setSelected(selected);
            binding.container.setBackground(selected
                    ? Ui.card(this, Ui.withAlpha(Ui.TEAL, 18), Ui.withAlpha(Ui.TEAL, 38), 14)
                    : null);
            binding.icon.setColorFilter(selected ? Ui.TEAL : Ui.MUTED);
            binding.label.setTextColor(selected ? Ui.TEAL : Ui.MUTED);
            binding.container.setContentDescription(binding.label.getText()
                    + (selected ? ", selected" : ""));
        }
    }

    private void selectPage(int page) {
        if (pages == null || page < 0 || page >= pages.length) return;
        activePage = page;
        updatePageLabel();
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == activePage ? View.VISIBLE : View.GONE);
        }
        updateNavigation();
        if (drawerOpen) closeDrawer();
        if (page == PAGE_HOME) {
            updateLanViews();
            refreshBluetooth();
        }
        if (page == PAGE_SECURITY) {
            updateClientViews();
            refreshBluetoothPeers();
        }
        if (page == PAGE_SETTINGS) {
            updateLanViews();
            updateClientViews();
        }
        if (page == PAGE_AUDIT) updateAuditView();
        pages[page].sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
    }

    private void openDrawer() {
        if (drawerPanel == null || drawerOpen) return;
        drawerOpen = true;
        int width = drawerPanel.getWidth() > 0 ? drawerPanel.getWidth() : Ui.dp(this, 304);
        drawerPanel.setVisibility(View.VISIBLE);
        drawerPanel.setTranslationX(-width);
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.setAlpha(0f);
        pageHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        drawerPanel.animate().translationX(0f).setDuration(220).start();
        drawerScrim.animate().alpha(0.55f).setDuration(180).start();
    }

    private void closeDrawer() {
        if (drawerPanel == null || !drawerOpen) return;
        drawerOpen = false;
        int width = drawerPanel.getWidth() > 0 ? drawerPanel.getWidth() : Ui.dp(this, 304);
        pageHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        drawerPanel.animate().translationX(-width).setDuration(180)
                .withEndAction(() -> drawerPanel.setVisibility(View.INVISIBLE)).start();
        drawerScrim.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE)).start();
    }

    // ---------------------------------------------------------------- pages

    private View buildHomePage() {
        Page page = newPage("Home", Ui.TEAL, homeAccordion, true);
        LinearLayout server = statusCard();
        makeCollapsible(server, "Start server", true);
        page.body.addView(Ui.section(this, "Start server"), topParams(10));
        page.body.addView(server, topParams(4));
        LinearLayout assistant = assistantCard();
        makeCollapsible(assistant, "Pair assistant", false);
        page.body.addView(Ui.section(this, "Pair assistant"), topParams(14));
        page.body.addView(assistant, topParams(4));
        LinearLayout lan = lanCard();
        makeCollapsible(lan, "LAN pairing", false);
        LinearLayout bt = btPairCard();
        homeBtHolder = makeCollapsible(bt, "Bluetooth pairing", false);
        page.body.addView(Ui.section(this, "Pair other devices"), topParams(14));
        page.body.addView(lan, topParams(4));
        page.body.addView(bt, topParams(14));
        page.body.addView(footer(), topParams(26));
        return page.root;
    }

    private View buildSecurityPage() {
        Page page = newPage("Security", Ui.RED, securityAccordion, true);
        LinearLayout clients = clientsCard();
        makeCollapsible(securityAccordion, clients, "Paired clients", true);
        page.body.addView(Ui.section(this, "Paired clients & keys"), topParams(4));
        page.body.addView(clients, topParams(4));
        LinearLayout key = keyCard();
        makeCollapsible(securityAccordion, key, "Legacy access key", false);
        page.body.addView(key, topParams(14));
        LinearLayout bt = bluetoothPeersCard();
        makeCollapsible(securityAccordion, bt, "Bluetooth peers", false);
        page.body.addView(Ui.section(this, "Bluetooth peers"), topParams(14));
        page.body.addView(bt, topParams(4));
        LinearLayout lan = lanPairsCard();
        makeCollapsible(securityAccordion, lan, "LAN pairs", false);
        page.body.addView(Ui.section(this, "LAN peers"), topParams(14));
        page.body.addView(lan, topParams(4));
        page.body.addView(footer(), topParams(26));
        return page.root;
    }

    private View buildAuditPage() {
        Page page = newPage("Audit", Ui.TEAL, auditAccordion);
        LinearLayout log = auditCard();
        makeCollapsible(auditAccordion, log, "Activity log", false);
        page.body.addView(Ui.section(this, "Informational"), topParams(6));
        page.body.addView(log, topParams(4));
        LinearLayout stats = statsCard();
        makeCollapsible(auditAccordion, stats, "Server statistics", false);
        page.body.addView(stats, topParams(14));
        LinearLayout events = auditViewerCard();
        makeCollapsible(auditAccordion, events, "Recent events", true);
        page.body.addView(events, topParams(14));
        LinearLayout diagnostic = diagnosticCard();
        makeCollapsible(auditAccordion, diagnostic, "Full diagnostic", false);
        page.body.addView(Ui.section(this, "Diagnostics"), topParams(14));
        page.body.addView(diagnostic, topParams(4));
        LinearLayout about = aboutCard();
        makeCollapsible(auditAccordion, about, "About LatchKey", false);
        page.body.addView(Ui.section(this, "About"), topParams(14));
        page.body.addView(about, topParams(4));
        page.body.addView(footer(), topParams(26));
        return page.root;
    }

    private View buildSettingsPage() {
        Page page = newPage("Settings", Ui.TEAL, settingsAccordion);
        LinearLayout access = readinessCard();
        makeCollapsible(settingsAccordion, access, "Access & permissions", true);
        page.body.addView(Ui.section(this, "Access & permissions"), topParams(4));
        page.body.addView(access, topParams(4));
        LinearLayout network = lanNetworkCard();
        makeCollapsible(settingsAccordion, network, "Network information", false);
        page.body.addView(Ui.section(this, "Network information"), topParams(14));
        page.body.addView(network, topParams(4));
        LinearLayout layout = layoutCard();
        makeCollapsible(settingsAccordion, layout, "Navigation layout", false);
        page.body.addView(Ui.section(this, "Settings & style"), topParams(14));
        page.body.addView(layout, topParams(4));
        LinearLayout colors = themeCard();
        makeCollapsible(settingsAccordion, colors, "Colors", false);
        page.body.addView(colors, topParams(14));
        LinearLayout styles = stylesCard();
        makeCollapsible(settingsAccordion, styles, "Styles", false);
        page.body.addView(styles, topParams(14));
        page.body.addView(footer(), topParams(26));
        return page.root;
    }

    private Page newPage(String eyebrow, int accent, Accordion accordion) {
        return newPage(eyebrow, accent, accordion, false);
    }

    private Page newPage(String eyebrow, int accent, Accordion accordion, boolean scrollable) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        if (styleMode == ThemePalette.STYLE_SOFT) {
            int shade = Ui.mix(Ui.BG, Ui.TEAL, 0.06f);
            root.setBackground(Ui.gradient(this, shade, Ui.BG, 0, 0));
        } else if (styleMode == ThemePalette.STYLE_RETRO) {
            root.setBackground(Ui.gradient(this, Color.rgb(20, 20, 20),
                    Color.rgb(8, 8, 8), 0, 0));
        } else {
            root.setBackgroundColor(Ui.BG);
        }
        root.setClipToPadding(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 18));
        if (scrollable) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.addView(body, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            root.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        if (Build.VERSION.SDK_INT >= 28) root.setAccessibilityHeading(true);
        root.setContentDescription(eyebrow + " page");
        return new Page(root, body);
    }

    private LinearLayout bluetoothPeersCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Bluetooth peers", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btPeersCount = Ui.pill(this, "0 PHONES", Ui.TEAL,
                Ui.withAlpha(Ui.TEAL, 16), Ui.BORDER);
        titleRow.addView(btPeersCount);
        btPeerRefresh = Ui.button(this, "Refresh", Ui.KIND_SECONDARY, Ui.TEAL, true);
        btPeerRefresh.setContentDescription("Check paired Bluetooth phones");
        btPeerRefresh.setOnClickListener(v -> refreshBtPeerStatuses());
        LinearLayout.LayoutParams peerRefreshParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38));
        peerRefreshParams.leftMargin = Ui.dp(this, 6);
        titleRow.addView(btPeerRefresh, peerRefreshParams);
        card.addView(titleRow);

        TextView description = Ui.text(this,
                "Phones paired from this device. Tap Refresh to check them, or a phone to forget the Latchkey pairing.",
                12f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 7));
        card.addView(description);

        btPeersContainer = new LinearLayout(this);
        btPeersContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(btPeersContainer);
        return card;
    }

    private LinearLayout lanPairsCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "LAN pairs", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "TLS", Ui.TEAL,
                Ui.withAlpha(Ui.TEAL, 16), Ui.withAlpha(Ui.TEAL, 62)));
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Paired LAN peers can read and write files over TLS until revoked. "
                        + "Inbound peers linked to this phone; outbound peers this phone linked to.",
                12f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 7));
        card.addView(description);
        lanSecurityPeersContainer = new LinearLayout(this);
        lanSecurityPeersContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(lanSecurityPeersContainer);
        return card;
    }

    private void rebuildLanSecurityPeers(List<LanStore.Peer> peers) {
        if (lanSecurityPeersContainer == null) return;
        lanSecurityPeersContainer.removeAllViews();
        if (peers.isEmpty()) {
            lanSecurityPeersContainer.addView(Ui.text(this, "No LAN pairs", 11f,
                    Ui.FAINT, Ui.sans()));
            return;
        }
        for (int i = 0; i < peers.size(); i++) {
            final LanStore.Peer peer = peers.get(i);
            if (i > 0) lanSecurityPeersContainer.addView(Ui.divider(this));
            LinearLayout row = row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            row.addView(Ui.iconBox(this, R.drawable.ic_link, Ui.TEAL, 30, 15),
                    new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(Ui.dp(this, 9), 0, Ui.dp(this, 6), 0);
            copy.addView(Ui.text(this, peer.name, 13f, Ui.TEXT, Ui.sansMedium()));
            String direction = LanStore.DIR_IN.equals(peer.dir)
                    ? "Inbound · paired to this phone" : "Outbound · linked from this phone";
            copy.addView(Ui.text(this, direction, 10f, Ui.MUTED, Ui.sans()));
            final TextView state = Ui.text(this,
                    PeerStatus.label(PeerStatus.effective("lan", peer.id, peer.lastSeen)),
                    10f, PeerStatus.color(PeerStatus.effective("lan", peer.id, peer.lastSeen)),
                    Ui.sans());
            copy.addView(state);
            PeerStatus.probeAsync(this, "lan", peer.id, new PeerStatus.Callback() {
                public void onResult(String status) {
                    state.setText(PeerStatus.label(status));
                    state.setTextColor(PeerStatus.color(status));
                }
            });
            row.addView(copy, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button caps = Ui.button(this, "Caps: " + PeerCaps.label(peer.caps),
                    Ui.KIND_SECONDARY, Ui.TEAL, true);
            caps.setOnClickListener(v -> {
                int next;
                if (peer.caps == PeerCaps.ALL) next = PeerCaps.CAP_READ;
                else if (peer.caps == PeerCaps.CAP_READ) {
                    next = PeerCaps.CAP_READ | PeerCaps.CAP_WRITE;
                } else next = PeerCaps.ALL;
                LanStore.setCaps(this, peer.id, peer.dir, next);
                refresh();
            });
            row.addView(caps, new LinearLayout.LayoutParams(
                    Ui.dp(this, 128), Ui.dp(this, 38)));
            Button revoke = Ui.button(this, "Revoke", Ui.KIND_DANGER, Ui.RED, true);
            revoke.setContentDescription("Revoke LAN peer " + peer.name);
            revoke.setOnClickListener(v -> revokeLanPeer(peer));
            row.addView(revoke, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38)));
            lanSecurityPeersContainer.addView(row);
        }
    }

    private LinearLayout statusCard() {
        LinearLayout card = vcard(20, 18, Ui.gradient(this, Color.rgb(16, 34, 45), Color.rgb(10, 17, 28),
                Ui.withAlpha(Ui.TEAL, 58), 20));
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = Ui.circle(this, Ui.FAINT, 9);
        top.addView(statusDot);
        TextView eyebrow = Ui.eyebrow(this, "Start server");
        eyebrow.setPadding(Ui.dp(this, 8), 0, 0, 0);
        top.addView(eyebrow);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        statusPill = Ui.pill(this, "OFFLINE", Ui.FAINT, Ui.withAlpha(Ui.FAINT, 18), Ui.BORDER);
        top.addView(statusPill);
        card.addView(top);

        statusText = Ui.text(this, getString(R.string.status_stopped), 27f, Ui.TEXT, Ui.sansBold());
        statusText.setPadding(0, Ui.dp(this, 12), 0, 0);
        statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(statusText);
        endpointText = Ui.text(this, "127.0.0.1:" + ServerRuntime.PORT, 12.5f, Ui.MUTED, Ui.mono());
        endpointText.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(endpointText);

        startBtn = Ui.button(this, getString(R.string.btn_start), Ui.KIND_PRIMARY, Ui.TEAL);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (ServerRuntime.running) {
                    EventLog.info("ui", "stop", "stop requested from activity");
                    LatchkeyService.stop(MainActivity.this);
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            refresh();
                        }
                    }, 350L);
                } else {
                    startServer();
                }
            }
        });
        LinearLayout.LayoutParams startParams = topParams(17);
        card.addView(startBtn, startParams);

        return card;
    }

    private LinearLayout readinessCard() {
        LinearLayout panel = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.withAlpha(Ui.AMBER, 80), 20));
        panel.setPadding(Ui.dp(this, 18), Ui.dp(this, 17), Ui.dp(this, 18), Ui.dp(this, 10));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Permissions", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        readinessCount = Ui.pill(this, "0/5 SETUP", Ui.AMBER, Ui.withAlpha(Ui.AMBER, 18), Ui.withAlpha(Ui.AMBER, 62));
        titleRow.addView(readinessCount);
        panel.addView(titleRow);
        readinessHint = Ui.text(this,
                "File access, notifications, battery, camera for QR scanning, and Nearby devices.",
                12f, Ui.MUTED, Ui.sans());
        readinessHint.setLineSpacing(0f, 1.12f);
        readinessHint.setPadding(0, Ui.dp(this, 5), 0, 0);
        readinessHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(readinessHint);

        ReadinessRow file = addReadinessRow(panel, R.drawable.ic_folder, Ui.TEAL, "File access");
        permText = file.state;
        permBtn = file.action;
        permBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                EventLog.info("ui", "permission", "opened all-files settings");
                openAllFilesSettings();
            }
        });
        ReadinessRow notify = addReadinessRow(panel, R.drawable.ic_bell, Ui.AMBER, "Notifications");
        notifyText = notify.state;
        notifyBtn = notify.action;
        notifyBtn.setOnClickListener(v -> notificationAction());
        ReadinessRow battery = addReadinessRow(panel, R.drawable.ic_battery, Ui.VIOLET, "Battery optimization");
        batteryText = battery.state;
        batteryBtn = battery.action;
        batteryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                EventLog.info("ui", "battery", "battery exemption requested");
                requestBatteryExemption();
            }
        });
        ReadinessRow camera = addReadinessRow(panel, R.drawable.ic_camera, Ui.TEAL, "Camera (QR)");
        cameraText = camera.state;
        cameraBtn = camera.action;
        cameraBtn.setOnClickListener(v -> cameraAction());
        ReadinessRow bluetooth = addReadinessRow(panel, R.drawable.ic_bluetooth,
                Ui.TEAL, "Nearby devices");
        btPermissionState = bluetooth.state;
        btPermissionAction = bluetooth.action;
        btPermissionAction.setOnClickListener(v -> bluetoothPermissionAction());
        return panel;
    }

    private ReadinessRow addReadinessRow(LinearLayout parent, int iconRes, int tint, String title) {
        if (parent.getChildCount() > 1) parent.addView(Ui.divider(this));
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        row.addView(Ui.iconBox(this, iconRes, tint, 36, 18), new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        copy.addView(Ui.text(this, title, 14f, Ui.TEXT, Ui.sansMedium()));
        TextView state = Ui.text(this, "Checking…", 11.5f, Ui.MUTED, Ui.sans());
        state.setPadding(0, Ui.dp(this, 2), 0, 0);
        copy.addView(state);
        row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button action = Ui.button(this, "Manage", Ui.KIND_SECONDARY, tint, true);
        action.setContentDescription("Manage " + title);
        row.addView(action, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 48)));
        parent.addView(row);
        return new ReadinessRow(state, action);
    }

    private LinearLayout assistantCard() {
        LinearLayout card = vcard(18, 17, Ui.gradient(this, Color.rgb(27, 21, 43), Color.rgb(14, 12, 24),
                Ui.withAlpha(Ui.VIOLET, 78), 20));
        card.addView(Ui.text(this, getString(R.string.pair_title), 18f, Ui.TEXT, Ui.sansBold()));
        pairHint = Ui.text(this, getString(R.string.pair_hint), 12.5f, Ui.MUTED, Ui.sans());
        pairHint.setLineSpacing(0f, 1.12f);
        pairHint.setPadding(0, Ui.dp(this, 5), 0, 0);
        pairHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(pairHint);
        clientsText = Ui.text(this, getString(R.string.clients_none), 12f, Ui.VIOLET, Ui.sansMedium());
        clientsText.setPadding(0, Ui.dp(this, 12), 0, 0);
        card.addView(clientsText);
        JSONObject initialPairingState = PairingManager.status(this);
        pairingStateText = Ui.text(this, initialPairingState.optBoolean("enabled", true)
                ? "Pairing open" : "Pairing closed", 11.5f, Ui.MUTED, Ui.sansMedium());
        pairingStateText.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(pairingStateText);
        pairingToggleBtn = Ui.button(this, "Open pairing", Ui.KIND_SECONDARY, Ui.VIOLET, true);
        pairingToggleBtn.setOnClickListener(v -> {
            PairingManager.setEnabled(this, !PairingManager.isEnabled(this));
            updatePairingState();
        });
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40));
        toggleParams.topMargin = Ui.dp(this, 8);
        card.addView(pairingToggleBtn, toggleParams);
        cancelLinkBtn = Ui.button(this, "Cancel link", Ui.KIND_MUTED, Ui.RED, true);
        cancelLinkBtn.setOnClickListener(v -> {
            PairingManager.cancelLink();
            updatePairingState();
            Toast.makeText(this, "Pairing link cancelled", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40));
        cancelParams.topMargin = Ui.dp(this, 6);
        card.addView(cancelLinkBtn, cancelParams);
        pairBtn = Ui.button(this, getString(R.string.pair_btn), Ui.KIND_PRIMARY, Ui.VIOLET, true);
        pairBtn.setOnClickListener(v -> pairAssistant());
        LinearLayout.LayoutParams pairParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        pairParams.topMargin = Ui.dp(this, 14);
        card.addView(pairBtn, pairParams);
        updatePairingState();
        return card;
    }

    private LinearLayout btPairCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD,
                Ui.withAlpha(Ui.VIOLET, 62), 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Bluetooth pairing", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "TWO-WAY", Ui.VIOLET,
                Ui.withAlpha(Ui.VIOLET, 16), Ui.withAlpha(Ui.VIOLET, 62)));
        card.addView(titleRow);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setContentDescription("Bluetooth pairing details");
        TextView description = Ui.text(this,
                "Turn sharing on, then make this phone discoverable to receive a scan or scan to find another phone. "
                        + "For file access both ways, pair from both phones.",
                12f, Ui.MUTED, Ui.sans());
        description.setLineSpacing(0f, 1.12f);
        description.setPadding(0, Ui.dp(this, 5), 0, 0);
        body.addView(description);

        btStatus = Ui.text(this, "Checking Bluetooth\u2026", 15f, Ui.TEXT, Ui.sansMedium());
        btStatus.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(btStatus);
        btSummary = Ui.text(this, "", 12f, Ui.MUTED, Ui.sans());
        btSummary.setLineSpacing(0f, 1.12f);
        btSummary.setPadding(0, Ui.dp(this, 5), 0, 0);
        body.addView(btSummary);

        LinearLayout summaryRow = row();
        summaryRow.setGravity(Gravity.CENTER_VERTICAL);
        summaryRow.setPadding(0, Ui.dp(this, 8), 0, 0);
        btPairedSummary = Ui.text(this, "", 12f, Ui.MUTED, Ui.sans());
        btPairedSummary.setLineSpacing(0f, 1.12f);
        summaryRow.addView(btPairedSummary, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        homeBtProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        homeBtProgress.setIndeterminate(true);
        if (homeBtProgress.getIndeterminateDrawable() != null) {
            homeBtProgress.getIndeterminateDrawable().setTint(Ui.VIOLET);
        }
        homeBtProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(
                Ui.dp(this, 20), Ui.dp(this, 20));
        spinnerParams.leftMargin = Ui.dp(this, 6);
        summaryRow.addView(homeBtProgress, spinnerParams);
        homeBtRefresh = Ui.button(this, "Refresh", Ui.KIND_SECONDARY, Ui.VIOLET, true);
        homeBtRefresh.setContentDescription("Check paired Bluetooth phones");
        homeBtRefresh.setOnClickListener(v -> refreshBtPeerStatuses());
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38));
        refreshParams.leftMargin = Ui.dp(this, 6);
        summaryRow.addView(homeBtRefresh, refreshParams);
        body.addView(summaryRow);

        btToggle = new android.widget.Switch(this);
        btToggle.setText("Bluetooth server");
        btToggle.setTextColor(Ui.TEXT);
        btToggle.setTextSize(14f);
        btToggle.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2));
        btToggle.setOnCheckedChangeListener((button, checked) -> {
            if (syncingSwitches) return;
            toggleBluetooth(checked);
        });
        body.addView(btToggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));

        LinearLayout actions = row();
        actions.setLayoutParams(topParams(12));
        homeBtDiscoverable = Ui.button(this, "Make discoverable",
                Ui.KIND_SECONDARY, Ui.VIOLET, true);
        homeBtDiscoverable.setContentDescription("Make this phone discoverable for 120 seconds");
        homeBtDiscoverable.setOnClickListener(v -> requestDiscoverable());
        LinearLayout.LayoutParams discoverParams = new LinearLayout.LayoutParams(
                0, Ui.dp(this, 44), 1f);
        discoverParams.rightMargin = Ui.dp(this, 3);
        actions.addView(homeBtDiscoverable, discoverParams);
        homeBtScan = Ui.button(this, "Scan nearby", Ui.KIND_PRIMARY, Ui.VIOLET, true);
        homeBtScan.setContentDescription("Scan for nearby phones to pair");
        homeBtScan.setOnClickListener(v -> startBtScan());
        LinearLayout.LayoutParams scanParams = new LinearLayout.LayoutParams(
                0, Ui.dp(this, 44), 1f);
        scanParams.leftMargin = Ui.dp(this, 3);
        actions.addView(homeBtScan, scanParams);
        body.addView(actions);
        LinearLayout scanStateRow = row();
        scanStateRow.setGravity(Gravity.CENTER_VERTICAL);
        scanStateRow.setPadding(0, Ui.dp(this, 8), 0, 0);
        homeBtScanProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        homeBtScanProgress.setIndeterminate(true);
        if (homeBtScanProgress.getIndeterminateDrawable() != null) {
            homeBtScanProgress.getIndeterminateDrawable().setTint(Ui.TEAL);
        }
        homeBtScanProgress.setVisibility(View.GONE);
        scanStateRow.addView(homeBtScanProgress, new LinearLayout.LayoutParams(
                Ui.dp(this, 16), Ui.dp(this, 16)));
        btScanState = Ui.text(this, "", 10.5f, Ui.MUTED, Ui.sans());
        btScanState.setPadding(Ui.dp(this, 5), 0, 0, 0);
        scanStateRow.addView(btScanState, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(scanStateRow);
        btNearbyContainer = new LinearLayout(this);
        btNearbyContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(btNearbyContainer);
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private LinearLayout clientsCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Paired clients", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        clientsCount = Ui.pill(this, "0", Ui.VIOLET, Ui.withAlpha(Ui.VIOLET, 18), Ui.withAlpha(Ui.VIOLET, 62));
        titleRow.addView(clientsCount);
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Each paired client has its own key. Use Policy and Revoke per client; Revoke all also rotates the legacy key.",
                12f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 7));
        card.addView(description);
        clientsContainer = new LinearLayout(this);
        clientsContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(clientsContainer);
        revokeClientsBtn = Ui.button(this, "Revoke all & rotate key", Ui.KIND_DANGER, Ui.RED, true);
        revokeClientsBtn.setOnClickListener(v -> confirmRevokeClients());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        p.topMargin = Ui.dp(this, 8);
        card.addView(revokeClientsBtn, p);
        return card;
    }

    private LinearLayout keyCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Legacy access key", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "LEGACY", Ui.AMBER, Ui.withAlpha(Ui.AMBER, 18), Ui.withAlpha(Ui.AMBER, 62)));
        card.addView(titleRow);
        TextView description = Ui.text(this, getString(R.string.key_hint), 12.5f, Ui.MUTED, Ui.sans());
        description.setLineSpacing(0f, 1.12f);
        description.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(description);
        TextView fpLabel = Ui.section(this, "Fingerprint");
        fpLabel.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        card.addView(fpLabel);
        fingerprintText = Ui.text(this, "", 11.5f, Ui.MUTED, Ui.mono());
        fingerprintText.setTextIsSelectable(true);
        card.addView(fingerprintText);
        TextView keyLabel = Ui.section(this, "Key");
        keyLabel.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 5));
        card.addView(keyLabel);
        keyText = Ui.text(this, "", 13.5f, Ui.TEXT, Ui.mono());
        keyText.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        keyText.setBackground(Ui.inset(this, 12));
        keyText.setOnClickListener(v -> toggleReveal());
        card.addView(keyText);
        LinearLayout actions = row();
        actions.setPadding(0, Ui.dp(this, 13), 0, 0);
        revealBtn = Ui.button(this, "Reveal", Ui.KIND_SECONDARY, Ui.TEAL, true);
        revealBtn.setOnClickListener(v -> toggleReveal());
        actions.addView(revealBtn, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        Button copy = Ui.button(this, "Copy", Ui.KIND_SECONDARY, Ui.TEAL, true);
        copy.setContentDescription("Copy legacy key");
        copy.setOnClickListener(v -> copyKey());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        cp.leftMargin = Ui.dp(this, 6);
        cp.rightMargin = Ui.dp(this, 6);
        actions.addView(copy, cp);
        Button rotate = Ui.button(this, "Rotate", Ui.KIND_DANGER, Ui.RED, true);
        rotate.setContentDescription("Rotate legacy key");
        rotate.setOnClickListener(v -> {
            EventLog.info("ui", "regenerate", "key regeneration confirmation opened");
            confirmRegenerate();
        });
        actions.addView(rotate, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        card.addView(actions);
        return card;
    }

    private LinearLayout auditCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Activity log", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "JSONL", Ui.TEAL, Ui.withAlpha(Ui.TEAL, 18), Ui.withAlpha(Ui.TEAL, 58)));
        card.addView(titleRow);
        auditSummary = Ui.text(this, "", 12f, Ui.MUTED, Ui.sans());
        auditSummary.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(auditSummary);
        LinearLayout actions = row();
        actions.setPadding(0, Ui.dp(this, 13), 0, 0);
        Button view = Ui.button(this, getString(R.string.btn_view_log), Ui.KIND_SECONDARY, Ui.TEAL, true);
        view.setOnClickListener(v -> showLog());
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        vp.rightMargin = Ui.dp(this, 6);
        actions.addView(view, vp);
        Button export = Ui.button(this, getString(R.string.btn_export_log), Ui.KIND_PRIMARY, Ui.TEAL, true);
        export.setOnClickListener(v -> exportLog());
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        ep.rightMargin = Ui.dp(this, 6);
        actions.addView(export, ep);
        Button clear = Ui.button(this, getString(R.string.btn_clear_log), Ui.KIND_DANGER, Ui.RED, true);
        clear.setOnClickListener(v -> clearLog());
        actions.addView(clear, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        card.addView(actions);
        return card;
    }

    private LinearLayout diagnosticCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Full diagnostic", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        diagnosticStatusPill = Ui.pill(this, getString(R.string.diagnostic_not_run),
                Ui.AMBER, Ui.withAlpha(Ui.AMBER, 18), Ui.withAlpha(Ui.AMBER, 62));
        titleRow.addView(diagnosticStatusPill);
        card.addView(titleRow);
        diagnosticSummary = Ui.text(this, "No diagnostic has been run yet.", 12f,
                Ui.MUTED, Ui.sans());
        diagnosticSummary.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(diagnosticSummary);
        diagnosticLastRun = Ui.text(this, "Reports: /sdcard/Download/Latchkey/diagnostics/",
                10.5f, Ui.FAINT, Ui.mono());
        diagnosticLastRun.setPadding(0, Ui.dp(this, 7), 0, 0);
        card.addView(diagnosticLastRun);
        diagnosticBtn = Ui.button(this, getString(R.string.btn_run_diagnostic),
                Ui.KIND_PRIMARY, Ui.TEAL, true);
        diagnosticBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { runFullDiagnostic(); }
        });
        card.addView(diagnosticBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46), 0f));
        return card;
    }

    private LinearLayout statsCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Server statistics", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "RUNTIME", Ui.FAINT,
                Ui.withAlpha(Ui.FAINT, 16), Ui.BORDER));
        card.addView(titleRow);
        statsText = Ui.text(this, "", 10.5f, Ui.MUTED, Ui.mono());
        statsText.setLineSpacing(Ui.dp(this, 2), 1f);
        statsText.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        statsText.setBackground(Ui.inset(this, 12));
        card.addView(statsText, topParams(10));
        return card;
    }

    private LinearLayout auditViewerCard() {
        LinearLayout card = vcard(16, 15, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Recent events", 16f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "LATEST 80", Ui.FAINT, Ui.withAlpha(Ui.FAINT, 16), Ui.BORDER));
        card.addView(titleRow);
        auditText = Ui.text(this, "No events yet.", 9.5f, Ui.TEXT, Ui.mono());
        auditText.setTextIsSelectable(true);
        auditText.setLineSpacing(Ui.dp(this, 2), 1f);
        auditText.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        auditScroll = new ScrollView(this);
        auditScroll.setBackground(Ui.inset(this, 12));
        auditScroll.setFillViewport(false);
        auditScroll.setVerticalScrollBarEnabled(false);
        auditScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        auditScroll.addView(auditText);
        LinearLayout.LayoutParams auditParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 320));
        auditParams.topMargin = Ui.dp(this, 10);
        card.addView(auditScroll, auditParams);
        return card;
    }

    private LinearLayout layoutCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Navigation layout", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "LAYOUT A / B", Ui.TEAL, Ui.withAlpha(Ui.TEAL, 18), Ui.withAlpha(Ui.TEAL, 58)));
        card.addView(titleRow);
        TextView description = Ui.text(this, "Choose how to move between the five Latchkey screens.",
                12.5f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 12));
        card.addView(description);
        card.addView(layoutChoice("A", "Bottom tabs", LAYOUT_TABS, R.drawable.ic_home, Ui.TEAL));
        card.addView(layoutChoice("B", "Navigation drawer", LAYOUT_DRAWER, R.drawable.ic_menu, Ui.VIOLET));
        return card;
    }

    private View layoutChoice(String code, String title, final String mode, int iconRes, int accent) {
        boolean selected = mode.equals(layoutMode);
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 48));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        row.setBackground(selected
                ? Ui.card(this, Ui.withAlpha(accent, 18), Ui.withAlpha(accent, 72), 14)
                : Ui.card(this, Ui.CARD_DEEP, Ui.BORDER, 14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(title + (selected ? ", selected" : ""));
        row.addView(Ui.iconBox(this, iconRes, selected ? accent : Ui.MUTED, 36, 18),
                new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 6), 0);
        copy.addView(Ui.text(this, title, 14f, Ui.TEXT, Ui.sansMedium()));
        copy.addView(Ui.text(this, "Layout " + code, 10.5f, Ui.MUTED, Ui.sans()));
        row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            row.addView(Ui.icon(this, R.drawable.ic_check, accent, 18),
                    new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        }
        row.setOnClickListener(v -> chooseLayout(mode));
        row.setLayoutParams(topParams(7));
        return row;
    }

    private void chooseLayout(String mode) {
        if (mode.equals(layoutMode)) return;
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(PREF_LAYOUT, mode).apply();
        EventLog.info("ui", "layout", "layout changed to " + mode);
        recreate();
    }

    private LinearLayout themeCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Themes / styles", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "5 + 5", Ui.TEAL,
                Ui.withAlpha(Ui.TEAL, 18), Ui.withAlpha(Ui.TEAL, 58)));
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Choose primary and secondary colors independently. Card tint follows secondary.",
                12.5f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 10));
        card.addView(description);
        card.addView(Ui.section(this, "Primary"), topParams(4));
        card.addView(colorSwatches(true, primaryMode));
        card.addView(Ui.text(this, ThemePalette.label(primaryMode) + " primary",
                10.5f, Ui.MUTED, Ui.sans()), topParams(6));
        card.addView(Ui.section(this, "Secondary"), topParams(12));
        card.addView(colorSwatches(false, secondaryMode));
        card.addView(Ui.text(this, ThemePalette.label(secondaryMode) + " secondary",
                10.5f, Ui.MUTED, Ui.sans()), topParams(6));
        return card;
    }

    private LinearLayout stylesCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Styles", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "PAGE LOOK", Ui.TEAL,
                Ui.withAlpha(Ui.TEAL, 18), Ui.withAlpha(Ui.TEAL, 58)));
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Choose the page background style. Soft tints with your primary color.",
                12.5f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 10));
        card.addView(description);
        card.addView(styleChoice(ThemePalette.STYLE_CLASSIC));
        card.addView(styleChoice(ThemePalette.STYLE_SOFT));
        card.addView(styleChoice(ThemePalette.STYLE_RETRO));
        return card;
    }

    private View colorSwatches(final boolean primary, final int selected) {
        LinearLayout row = row();
        for (int i = 0; i < ThemePalette.COLORS.length; i++) {
            final int index = i;
            View swatch = new View(this);
            int color = primary ? ThemePalette.primary(i) : ThemePalette.secondary(i);
            swatch.setBackground(Ui.card(this, color,
                    index == selected ? Ui.TEXT : Ui.withAlpha(Ui.BORDER, 220), 10));
            swatch.setClickable(true);
            swatch.setFocusable(true);
            swatch.setContentDescription((primary ? "Primary " : "Secondary ")
                    + ThemePalette.label(i) + (index == selected ? ", selected" : ""));
            swatch.setOnClickListener(v -> chooseColor(primary, index));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 38), 1f);
            params.rightMargin = Ui.dp(this, i == ThemePalette.COLORS.length - 1 ? 0 : 4);
            row.addView(swatch, params);
        }
        return row;
    }

    private void chooseColor(boolean primary, int index) {
        if (primary) {
            if (index == primaryMode) return;
            primaryMode = index;
        } else {
            if (index == secondaryMode) return;
            secondaryMode = index;
        }
        ThemePalette.apply(this, primaryMode, secondaryMode);
        EventLog.info("ui", "theme", (primary ? "primary" : "secondary")
                + " color changed to " + ThemePalette.label(index));
        recreate();
    }

    private View styleChoice(final int style) {
        boolean selected = style == styleMode;
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 46));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        row.setBackground(selected
                ? Ui.card(this, Ui.withAlpha(Ui.TEAL, 20), Ui.withAlpha(Ui.TEAL, 72), 14)
                : Ui.card(this, Ui.CARD_DEEP, Ui.BORDER, 14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(ThemePalette.styleLabel(style)
                + (selected ? ", selected" : ""));
        row.addView(Ui.text(this, ThemePalette.styleLabel(style), 13.5f, Ui.TEXT, Ui.sansMedium()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            row.addView(Ui.icon(this, R.drawable.ic_check, Ui.TEAL, 18),
                    new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        }
        row.setOnClickListener(v -> chooseStyle(style));
        row.setLayoutParams(topParams(7));
        return row;
    }

    private void chooseStyle(int style) {
        if (style == styleMode) return;
        styleMode = style;
        ThemePalette.apply(this, primaryMode, secondaryMode, styleMode);
        EventLog.info("ui", "theme", "style changed to " + ThemePalette.styleLabel(style));
        recreate();
    }

    private LinearLayout aboutCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 17), Ui.dp(this, 18), Ui.dp(this, 10));
        card.addView(Ui.text(this, "About Latchkey", 18f, Ui.TEXT, Ui.sansBold()));
        TextView description = Ui.text(this, getString(R.string.footer), 12.5f, Ui.MUTED, Ui.sans());
        description.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 4));
        card.addView(description);
        addAboutRow(card, "Version", ServerRuntime.VERSION + " (" + versionCode() + ")");
        addAboutRow(card, "UI variant", VARIANT + " · " + (isDrawerLayout() ? "Navigation drawer" : "Bottom tabs"));
        addAboutRow(card, "Endpoint", "127.0.0.1:" + ServerRuntime.PORT);
        addAboutRow(card, "Package", getPackageName());
        return card;
    }

    private String versionCode() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return String.valueOf(Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode);
        } catch (Exception e) {
            return "?";
        }
    }

    private void addAboutRow(LinearLayout parent, String label, String value) {
        parent.addView(Ui.divider(this));
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        row.addView(Ui.text(this, label, 13f, Ui.MUTED, Ui.sans()));
        TextView valueView = Ui.text(this, value, 12.5f, Ui.TEXT, Ui.mono());
        valueView.setSingleLine(true);
        valueView.setEllipsize(TextUtils.TruncateAt.END);
        valueView.setGravity(Gravity.END);
        row.addView(valueView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row);
    }

    private LinearLayout footer() {
        LinearLayout footer = row();
        footer.setGravity(Gravity.CENTER);
        footer.addView(Ui.icon(this, R.drawable.ic_shield, Ui.FAINT, 14),
                new LinearLayout.LayoutParams(Ui.dp(this, 14), Ui.dp(this, 14)));
        TextView note = Ui.text(this, "Loopback only · AES-256-GCM · pairing links are single-use\n"
                + "Android/data and Android/obb may remain restricted.", 10.5f, Ui.FAINT, Ui.sans());
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(Ui.dp(this, 3), 1f);
        note.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        footer.addView(note, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        footer.addView(Ui.icon(this, R.drawable.ic_shield, Ui.FAINT, 14),
                new LinearLayout.LayoutParams(Ui.dp(this, 14), Ui.dp(this, 14)));
        return footer;
    }

    private LinearLayout vcard(int padH, int padV, android.graphics.drawable.Drawable bg) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, padH), Ui.dp(this, padV), Ui.dp(this, padH), Ui.dp(this, padV));
        int top = Ui.mix(Ui.CARD, Ui.VIOLET, 0.12f);
        int bottom = Ui.mix(Ui.CARD_DEEP, Ui.VIOLET, 0.05f);
        card.setBackground(Ui.gradient(this, top, bottom,
                Ui.withAlpha(Ui.VIOLET, 78), 20));
        return card;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout.LayoutParams topParams(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, topDp);
        return params;
    }

    private Collapsible makeCollapsible(LinearLayout card, String label, boolean expanded) {
        return makeCollapsible(homeAccordion, card, label, expanded);
    }

    private Collapsible makeCollapsible(Accordion group, LinearLayout card, String label,
                                        boolean expanded) {
        View first = card.getChildAt(0);
        if (first == null) return null;
        card.removeViewAt(0);
        LinearLayout header = row();
        header.addView(first, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chevron = Ui.text(this, expanded ? "▾" : "▸", 16f, Ui.TEAL, Ui.sansBold());
        header.addView(chevron, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        while (card.getChildCount() > 0) {
            View child = card.getChildAt(0);
            card.removeViewAt(0);
            content.addView(child);
        }
        final Accordion accordion = group;
        final Collapsible holder = new Collapsible(card, content, chevron, group.cards.size());
        group.cards.add(holder);
        header.setClickable(true);
        header.setFocusable(true);
        header.setContentDescription("Toggle " + label);
        header.setOnClickListener(v -> toggleCollapsible(accordion, holder));
        card.addView(header);
        card.addView(content);
        if (expanded) {
            group.expanded = holder;
        } else {
            content.setVisibility(View.GONE);
        }
        updateAccordionHints(group);
        return holder;
    }

    private void updateAccordionHints(Accordion group) {
        if (group == currentAccordion()) updatePageLabel();
    }

    private Accordion currentAccordion() {
        if (activePage == PAGE_HOME) return homeAccordion;
        if (activePage == PAGE_SECURITY) return securityAccordion;
        if (activePage == PAGE_AUDIT) return auditAccordion;
        if (activePage == PAGE_SETTINGS) return settingsAccordion;
        return null;
    }

    private void updatePageLabel() {
        if (pageLabel == null) return;
        Accordion group = currentAccordion();
        int hidden = group == null ? 0 : group.cards.size() - (group.expanded == null ? 0 : 1);
        pageLabel.setText("\u2022 " + PAGE_TITLES[activePage] + " \u2022 " + hidden + " Cards");
        pageLabel.setTextColor(activePage == PAGE_SECURITY ? Ui.RED : Ui.TEAL);
    }

    private void toggleCollapsible(Collapsible target) {
        toggleCollapsible(homeAccordion, target);
    }

    private void toggleCollapsible(Accordion group, Collapsible target) {
        if (group.expanded == target) {
            target.content.setVisibility(View.GONE);
            target.chevron.setText("▸");
            group.expanded = null;
            updateAccordionHints(group);
            return;
        }
        if (group.expanded != null) {
            group.expanded.content.setVisibility(View.GONE);
            group.expanded.chevron.setText("▸");
        }
        target.content.setVisibility(View.VISIBLE);
        target.chevron.setText("▾");
        group.expanded = target;
        updateAccordionHints(group);
    }

    /** Reject taps delivered through an overlay (tapjacking), as in LocalKey. */
    private static void hardenTouches(View view) {
        view.setFilterTouchesWhenObscured(true);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hardenTouches(group.getChildAt(i));
            }
        }
    }

    // ---------------------------------------------------------------- state

    private void toggleReveal() {
        keyVisible = !keyVisible;
        EventLog.info("ui", "key", keyVisible ? "key revealed" : "key hidden");
        updateKeyViews();
    }

    private void updateKeyViews() {
        keyText.setText(keyVisible ? key : getString(R.string.key_hidden));
        keyText.setContentDescription(keyVisible ? "Legacy key shown" : "Legacy key hidden, tap to reveal");
        if (revealBtn != null) revealBtn.setText(keyVisible ? "Hide" : "Reveal");
        try {
            String fingerprint = Crypto.fingerprint(Crypto.decodeKey(key));
            if (KeyStoreManager.isPersisted()) {
                fingerprintText.setText("SHA-256  " + fingerprint);
                fingerprintText.setTextColor(Ui.MUTED);
            } else {
                fingerprintText.setText("SHA-256  " + fingerprint + "\n"
                        + KeyStoreManager.storageWarning());
                fingerprintText.setTextColor(Ui.RED);
            }
        } catch (Exception e) {
            fingerprintText.setText("SHA-256  unavailable");
            fingerprintText.setTextColor(Ui.RED);
        }
    }

    private LinearLayout lanCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "Nearby phones", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "TLS", Ui.TEAL, Ui.withAlpha(Ui.TEAL, 18),
                Ui.withAlpha(Ui.TEAL, 62)));
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Pair phones over your own Wi-Fi or hotspot with a short-lived QR code. "
                        + "LAN peers get full file access until you revoke them.",
                12.5f, Ui.MUTED, Ui.sans());
        description.setLineSpacing(0f, 1.12f);
        description.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(description);
        lanStatusText = Ui.text(this, "LAN off", 12f, Ui.MUTED, Ui.sansMedium());
        lanStatusText.setPadding(0, Ui.dp(this, 12), 0, 0);
        lanStatusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(lanStatusText);
        lanPeersText = Ui.text(this, "", 10.5f, Ui.MUTED, Ui.mono());
        lanPeersText.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(lanPeersText);
        lanPeersContainer = new LinearLayout(this);
        lanPeersContainer.setOrientation(LinearLayout.VERTICAL);
        lanPeersContainer.setVisibility(View.GONE);
        card.addView(lanPeersContainer, topParams(6));

        LinearLayout actions = row();
        actions.setPadding(0, Ui.dp(this, 13), 0, 0);
        lanToggleBtn = Ui.button(this, "Enable LAN", Ui.KIND_PRIMARY, Ui.TEAL, true);
        lanToggleBtn.setOnClickListener(v -> toggleLan());
        actions.addView(lanToggleBtn, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        lanShowBtn = Ui.button(this, "Show QR", Ui.KIND_SECONDARY, Ui.TEAL, true);
        lanShowBtn.setOnClickListener(v -> showLanQr());
        LinearLayout.LayoutParams showParams =
                new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        showParams.leftMargin = Ui.dp(this, 6);
        showParams.rightMargin = Ui.dp(this, 6);
        actions.addView(lanShowBtn, showParams);
        Button scan = Ui.button(this, "Scan", Ui.KIND_SECONDARY, Ui.VIOLET, true);
        scan.setOnClickListener(v -> scanLanQr());
        actions.addView(scan, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f));
        card.addView(actions);
        lanRevokeAllBtn = Ui.button(this, "Revoke all LAN peers", Ui.KIND_DANGER, Ui.RED, true);
        lanRevokeAllBtn.setOnClickListener(v -> revokeLanPeers());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        rp.topMargin = Ui.dp(this, 8);
        lanRevokeAllBtn.setVisibility(View.GONE);
        card.addView(lanRevokeAllBtn, rp);
        return card;
    }

    private void updateLanViews() {
        if (lanStatusText == null) return;
        boolean on = ServerRuntime.lanRunning;
        boolean waiting = !on && LatchkeyService.lanEnabled(this);
        boolean enabled = on || waiting;
        if (on) {
            lanStatusText.setText("LAN on \u00b7 " + ServerRuntime.lanAddress + ":"
                    + ServerRuntime.lanPort);
            lanStatusText.setTextColor(Ui.GREEN);
        } else if (waiting) {
            lanStatusText.setText("LAN waiting for a private Wi-Fi or hotspot interface");
            lanStatusText.setTextColor(Ui.AMBER);
        } else {
            lanStatusText.setText("LAN off \u00b7 enable to show a pairing QR");
            lanStatusText.setTextColor(Ui.MUTED);
        }
        Ui.styleButton(this, lanToggleBtn, enabled ? "Disable LAN" : "Enable LAN",
                enabled ? Ui.KIND_DANGER : Ui.KIND_PRIMARY, enabled ? Ui.RED : Ui.TEAL, true);
        lanShowBtn.setEnabled(on);
        lanShowBtn.setAlpha(on ? 1f : 0.42f);
        lanShowBtn.setContentDescription(on
                ? "Show LAN pairing QR code"
                : "Show LAN pairing QR code, unavailable until LAN is enabled");
        List<LanStore.Peer> peers = LanStore.list(this);
        if (peers.isEmpty()) {
            lanPeersText.setText("No LAN peers");
        } else {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < peers.size() && i < 4; i++) {
                if (i > 0) names.append(", ");
                LanStore.Peer peer = peers.get(i);
                names.append(peer.name).append(' ')
                        .append(PeerStatus.label(PeerStatus.effective("lan", peer.id,
                                peer.lastSeen)));
            }
            lanPeersText.setText(peers.size() + " LAN peer" + (peers.size() == 1 ? "" : "s")
                    + " \u00b7 " + names);
        }
        lanPeersContainer.setVisibility(peers.isEmpty() ? View.GONE : View.VISIBLE);
        lanRevokeAllBtn.setVisibility(peers.isEmpty() ? View.GONE : View.VISIBLE);
        StringBuilder signature = new StringBuilder();
        for (LanStore.Peer peer : peers) {
            signature.append(peer.id).append('|').append(peer.dir).append('|')
                    .append(peer.lastSeen / 60000L).append('|').append(peer.name).append('\n');
        }
        if (!signature.toString().equals(lastLanPeerSignature)) {
            lastLanPeerSignature = signature.toString();
            rebuildLanPeers(peers);
        }
        StringBuilder securitySignature = new StringBuilder();
        for (LanStore.Peer peer : peers) {
            securitySignature.append(peer.id).append('|').append(peer.dir)
                    .append('|').append(peer.name).append('\n');
        }
        if (!securitySignature.toString().equals(lastLanSecuritySignature)) {
            lastLanSecuritySignature = securitySignature.toString();
            rebuildLanSecurityPeers(peers);
        }
        updateLanInterfaceViews();
    }

    private void rebuildLanPeers(List<LanStore.Peer> peers) {
        lanPeersContainer.removeAllViews();
        SimpleDateFormat day = new SimpleDateFormat("MMM d, HH:mm", Locale.US);
        for (int i = 0; i < peers.size(); i++) {
            final LanStore.Peer peer = peers.get(i);
            if (i > 0) lanPeersContainer.addView(Ui.divider(this));
            LinearLayout row = row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            row.addView(Ui.iconBox(this, R.drawable.ic_link, Ui.TEAL, 32, 16),
                    new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 6), 0);
            copy.addView(Ui.text(this, peer.name, 13f, Ui.TEXT, Ui.sansMedium()));
            String direction = LanStore.DIR_IN.equals(peer.dir)
                    ? "Paired to this phone" : "Linked from this phone";
            String seen = peer.lastSeen > 0
                    ? " \u00b7 " + day.format(new Date(peer.lastSeen)) : "";
            copy.addView(Ui.text(this, direction + seen, 10.5f, Ui.MUTED, Ui.sans()));
            final String peerId = peer.id;
            final TextView state = Ui.text(this,
                    PeerStatus.label(PeerStatus.effective("lan", peerId, peer.lastSeen)),
                    10.5f, PeerStatus.color(PeerStatus.effective("lan", peerId, peer.lastSeen)),
                    Ui.sans());
            copy.addView(state);
            PeerStatus.probeAsync(this, "lan", peerId, new PeerStatus.Callback() {
                public void onResult(String status) {
                    state.setText(PeerStatus.label(status));
                    state.setTextColor(PeerStatus.color(status));
                }
            });
            row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button revoke = Ui.button(this, "Revoke", Ui.KIND_DANGER, Ui.RED, true);
            revoke.setContentDescription("Revoke LAN peer " + peer.name);
            revoke.setOnClickListener(v -> revokeLanPeer(peer));
            row.addView(revoke, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38)));
            lanPeersContainer.addView(row);
        }
    }

    private void revokeLanPeer(LanStore.Peer peer) {
        boolean revoked = LanStore.revoke(this, peer.id, peer.dir);
        if (revoked) {
            LanPairingManager.invalidate();
            EventLog.info("lan", "revoke", "revoked LAN peer " + peer.name);
            Toast.makeText(this, "Revoked " + peer.name, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Could not revoke " + peer.name, Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private void toggleLan() {
        boolean enable = !ServerRuntime.lanRunning && !LatchkeyService.lanEnabled(this);
        if (enable) {
            if (!ServerRuntime.running) {
                startServer();
            }
            LatchkeyService.setLanEnabled(this, true);
            Toast.makeText(this, "Starting LAN bridge", Toast.LENGTH_SHORT).show();
        } else {
            LatchkeyService.setLanEnabled(this, false);
            Toast.makeText(this, "Stopping LAN bridge", Toast.LENGTH_SHORT).show();
        }
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 900L);
    }

    private LinearLayout lanNetworkCard() {
        LinearLayout card = vcard(18, 17, Ui.card(this, Ui.CARD, Ui.BORDER, 20));
        LinearLayout titleRow = row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "LAN network", 18f, Ui.TEXT, Ui.sansBold()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(Ui.pill(this, "INTERFACE", Ui.TEAL, Ui.withAlpha(Ui.TEAL, 18),
                Ui.withAlpha(Ui.TEAL, 58)));
        card.addView(titleRow);
        TextView description = Ui.text(this,
                "Choose the private interface used for the LAN bridge and pairing QR code.",
                12.5f, Ui.MUTED, Ui.sans());
        description.setLineSpacing(0f, 1.12f);
        description.setPadding(0, Ui.dp(this, 5), 0, 0);
        card.addView(description);
        lanInterfaceStatus = Ui.text(this, "Checking interfaces\u2026", 11.5f, Ui.MUTED,
                Ui.sansMedium());
        lanInterfaceStatus.setPadding(0, Ui.dp(this, 11), 0, 0);
        lanInterfaceStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(lanInterfaceStatus);
        lanInterfaceContainer = new LinearLayout(this);
        lanInterfaceContainer.setOrientation(LinearLayout.VERTICAL);
        lanInterfaceContainer.setPadding(0, Ui.dp(this, 10), 0, 0);
        card.addView(lanInterfaceContainer);
        Button refresh = Ui.button(this, "Refresh interfaces", Ui.KIND_SECONDARY, Ui.TEAL, true);
        refresh.setOnClickListener(v -> {
            LanPairingManager.invalidate();
            lastLanInterfaceSignature = "";
            updateLanViews();
            Toast.makeText(this, "LAN interfaces refreshed", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        rp.topMargin = Ui.dp(this, 10);
        card.addView(refresh, rp);
        return card;
    }

    private void updateLanInterfaceViews() {
        if (lanInterfaceStatus == null || lanInterfaceContainer == null) return;
        String preferred = LanNetwork.preferred(this);
        List<LanNetwork.Candidate> candidates = LanNetwork.candidates();
        LanNetwork.Candidate selected = LanNetwork.select(this);
        boolean active = ServerRuntime.lanRunning;
        if (selected == null) {
            lanInterfaceStatus.setText("No private LAN interface \u2014 connect to Wi-Fi or start a hotspot");
            lanInterfaceStatus.setTextColor(Ui.AMBER);
        } else if (active && ServerRuntime.lanAddress != null
                && !selected.hostAddress().equals(ServerRuntime.lanAddress)) {
            lanInterfaceStatus.setText("Switching LAN to " + selected.iface + " \u2026");
            lanInterfaceStatus.setTextColor(Ui.AMBER);
        } else if (active) {
            lanInterfaceStatus.setText("Active on " + selected.iface + " \u00b7 "
                    + ServerRuntime.lanAddress + ":" + ServerRuntime.lanPort);
            lanInterfaceStatus.setTextColor(Ui.GREEN);
        } else if (preferred.length() > 0 && !preferred.equals(selected.iface)) {
            lanInterfaceStatus.setText("Preferred " + preferred + " unavailable \u00b7 using "
                    + selected.iface + " " + selected.hostAddress());
            lanInterfaceStatus.setTextColor(Ui.AMBER);
        } else {
            lanInterfaceStatus.setText("Available on " + selected.iface + " \u00b7 "
                    + selected.hostAddress() + "/" + selected.prefix);
            lanInterfaceStatus.setTextColor(Ui.MUTED);
        }
        StringBuilder signature = new StringBuilder();
        signature.append(preferred).append('|').append(active).append('|')
                .append(ServerRuntime.lanAddress).append('|');
        for (LanNetwork.Candidate candidate : candidates) {
            signature.append(candidate.iface).append(':').append(candidate.hostAddress())
                    .append('/').append(candidate.prefix).append(';');
        }
        if (signature.toString().equals(lastLanInterfaceSignature)) {
            return;
        }
        lastLanInterfaceSignature = signature.toString();
        lanInterfaceContainer.removeAllViews();
        boolean automatic = preferred.length() == 0
                || (selected != null && !preferred.equals(selected.iface));
        lanInterfaceContainer.addView(lanInterfaceRow(null, "Automatic",
                "Best available private interface", automatic, Ui.TEAL));
        for (LanNetwork.Candidate candidate : candidates) {
            boolean chosen = candidate.iface.equals(preferred);
            lanInterfaceContainer.addView(lanInterfaceRow(candidate.iface, candidate.iface,
                    candidate.hostAddress() + "/" + candidate.prefix, chosen, Ui.VIOLET));
        }
    }

    private View lanInterfaceRow(final String iface, String title, String detail,
                                 boolean selected, int accent) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 48));
        row.setPadding(Ui.dp(this, 11), Ui.dp(this, 10), Ui.dp(this, 11), Ui.dp(this, 10));
        row.setBackground(selected
                ? Ui.card(this, Ui.withAlpha(accent, 18), Ui.withAlpha(accent, 72), 14)
                : Ui.card(this, Ui.CARD_DEEP, Ui.BORDER, 14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(title + ", " + detail + (selected ? ", selected" : ""));
        row.addView(Ui.iconBox(this, R.drawable.ic_link, selected ? accent : Ui.MUTED,
                34, 17), new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 6), 0);
        copy.addView(Ui.text(this, title, 13.5f, Ui.TEXT, Ui.sansMedium()));
        copy.addView(Ui.text(this, detail, 10.5f, Ui.MUTED, Ui.mono()));
        row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            row.addView(Ui.icon(this, R.drawable.ic_check, accent, 18),
                    new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        }
        row.setOnClickListener(v -> chooseLanInterface(iface));
        row.setLayoutParams(topParams(7));
        return row;
    }

    private void chooseLanInterface(String iface) {
        String value = iface == null ? "" : iface;
        if (value.equals(LanNetwork.preferred(this))) {
            return;
        }
        LanNetwork.setPreferred(this, value);
        LanPairingManager.invalidate();
        lastLanInterfaceSignature = "";
        EventLog.info("lan", "interface", value.length() == 0
                ? "automatic interface selected" : "interface selected: " + value);
        if (LatchkeyService.lanEnabled(this)) {
            LatchkeyService.restartLan(this);
        }
        Toast.makeText(this, value.length() == 0
                ? "Using automatic LAN interface" : "Using LAN interface " + value,
                Toast.LENGTH_SHORT).show();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 800L);
    }

    private void showLanQr() {
        if (!ServerRuntime.lanRunning) {
            Toast.makeText(this, "LAN bridge is not running yet", Toast.LENGTH_SHORT).show();
            return;
        }
        LanPairingManager.Offer offer = null;
        try {
            offer = LanPairingManager.createOffer(this);
            Bitmap bitmap = qrBitmap(offer.code, 720);
            showQrDialog(offer, bitmap);
        } catch (Exception failure) {
            if (offer != null) {
                LanPairingManager.invalidate(offer.offerId);
            }
            Toast.makeText(this, "Could not create a QR code: " + failure.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showQrDialog(final LanPairingManager.Offer offer, Bitmap bitmap) {
        if (lanDialog != null) {
            lanDialog.dismiss();
        }
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 16));
        content.setBackgroundColor(Ui.CARD);
        content.addView(Ui.text(this, "Scan to pair", 20f, Ui.TEXT, Ui.sansBold()));
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setBackgroundColor(Color.WHITE);
        image.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                Ui.dp(this, 280), Ui.dp(this, 280));
        ip.topMargin = Ui.dp(this, 12);
        content.addView(image, ip);
        TextView host = Ui.text(this, offer.address + ":" + offer.port,
                12f, Ui.MUTED, Ui.mono());
        host.setPadding(0, Ui.dp(this, 10), 0, 0);
        content.addView(host);
        final TextView countdown = Ui.text(this, "", 12f, Ui.AMBER, Ui.sansMedium());
        countdown.setPadding(0, Ui.dp(this, 4), 0, 0);
        content.addView(countdown);
        Button hide = Ui.button(this, "Hide", Ui.KIND_SECONDARY, Ui.TEAL, true);
        hide.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        hp.topMargin = Ui.dp(this, 12);
        content.addView(hide, hp);
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                long remaining = offer.remainingMs();
                if (remaining <= 0L) {
                    countdown.setText("Code expired");
                    LanPairingManager.invalidate(offer.offerId);
                    dialog.dismiss();
                    return;
                }
                countdown.setText("Expires in " + (remaining / 1000L) + "s");
                handler.postDelayed(this, 250L);
            }
        };
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface ignored) {
                handler.removeCallbacks(tick);
                LanPairingManager.invalidateIfCurrent(offer.offerId);
                lanDialog = null;
            }
        });
        lanDialog = dialog;
        dialog.show();
        tick.run();
    }

    private void scanLanQr() {
        startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCAN && resultCode == RESULT_OK && data != null) {
            String payload = data.getStringExtra(ScanActivity.EXTRA_PAYLOAD);
            if (payload != null) {
                claimLan(payload);
            }
        }
        if (requestCode == REQ_BT_ENABLE) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Bluetooth on", Toast.LENGTH_SHORT).show();
            }
            handler.postDelayed(this::refresh, 500L);
        }
        if (requestCode == REQ_BT_DISCOVERABLE && resultCode == RESULT_CANCELED) {
            Toast.makeText(this, "Discoverable mode was not enabled",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void claimLan(final String code) {
        Toast.makeText(this, "Pairing over LAN\u2026", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LanQrPayload payload = LanQrPayload.decode(code);
                    final LanStore.Peer peer = LanPairingManager.claim(MainActivity.this, payload);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "Paired with " + peer.name,
                                    Toast.LENGTH_LONG).show();
                            refresh();
                        }
                    });
                } catch (final Exception failure) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "Pairing failed: " + failure.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "lan-claim").start();
    }

    private void revokeLanPeers() {
        LanPairingManager.invalidate();
        int revoked = LanStore.revokeAll(this, null);
        Toast.makeText(this, "Revoked " + revoked + " LAN peer" + (revoked == 1 ? "" : "s"),
                Toast.LENGTH_SHORT).show();
        refresh();
    }

    private static Bitmap qrBitmap(String text, int size) throws Exception {
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                pixels[y * size + x] = matrix.get(x, y) ? 0xFF111111 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }

    private void refresh() {
        if (statusText == null) return;
        updatePairingState();
        boolean running = ServerRuntime.running;
        boolean error = !running && ServerRuntime.lastError != null;
        int dot;
        if (running) {
            dot = Ui.GREEN;
            statusText.setText(R.string.status_running);
            endpointText.setText("127.0.0.1:" + ServerRuntime.port
                    + "  \u2022  up " + formatUptime(ServerRuntime.uptimeMs()));
            Ui.setPill(statusPill, "ONLINE", Ui.GREEN, Ui.withAlpha(Ui.GREEN, 18), Ui.withAlpha(Ui.GREEN, 62));
            Ui.styleButton(this, startBtn, getString(R.string.btn_stop), Ui.KIND_DANGER, Ui.RED, false);
        } else if (error) {
            dot = Ui.RED;
            statusText.setText(R.string.status_error);
            endpointText.setText(ServerRuntime.lastError);
            Ui.setPill(statusPill, "ERROR", Ui.RED, Ui.withAlpha(Ui.RED, 18), Ui.withAlpha(Ui.RED, 62));
            Ui.styleButton(this, startBtn, getString(R.string.btn_start), Ui.KIND_PRIMARY, Ui.TEAL, false);
        } else {
            dot = Ui.FAINT;
            statusText.setText(R.string.status_stopped);
            endpointText.setText("127.0.0.1:" + ServerRuntime.PORT + "  \u2022  not running");
            Ui.setPill(statusPill, "OFFLINE", Ui.FAINT, Ui.withAlpha(Ui.FAINT, 18), Ui.BORDER);
            Ui.styleButton(this, startBtn, getString(R.string.btn_start), Ui.KIND_PRIMARY, Ui.TEAL, false);
        }
        ((GradientDrawable) statusDot.getBackground()).setColor(dot);

        int ready = 0;
        boolean granted = hasAllFilesAccess();
        if (granted) {
            ready++;
            permText.setText(R.string.perm_granted);
            permText.setTextColor(Ui.GREEN);
            Ui.styleButton(this, permBtn, "Manage", Ui.KIND_SECONDARY, Ui.TEAL, true);
        } else {
            permText.setText("Not granted \u2014 file access will fail");
            permText.setTextColor(Ui.RED);
            Ui.styleButton(this, permBtn, getString(R.string.btn_grant), Ui.KIND_PRIMARY, Ui.TEAL, true);
        }
        boolean notify = notificationsAllowed();
        if (notify) {
            ready++;
            notifyText.setText("Allowed");
            notifyText.setTextColor(Ui.GREEN);
            Ui.styleButton(this, notifyBtn, "Manage", Ui.KIND_SECONDARY, Ui.AMBER, true);
        } else {
            notifyText.setText("Blocked \u2014 status notification hidden");
            notifyText.setTextColor(Ui.AMBER);
            Ui.styleButton(this, notifyBtn, "Allow", Ui.KIND_PRIMARY, Ui.AMBER, true);
        }
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean exempt = power != null && power.isIgnoringBatteryOptimizations(getPackageName());
        if (exempt) {
            ready++;
            batteryText.setText("Unrestricted");
            batteryText.setTextColor(Ui.GREEN);
            Ui.styleButton(this, batteryBtn, "Manage", Ui.KIND_SECONDARY, Ui.VIOLET, true);
        } else {
            batteryText.setText("Optimized \u2014 server may be stopped");
            batteryText.setTextColor(Ui.AMBER);
            Ui.styleButton(this, batteryBtn, getString(R.string.btn_battery), Ui.KIND_PRIMARY, Ui.VIOLET, true);
        }
        boolean camera = hasCameraPermission();
        boolean cameraBlocked = cameraAsked && !camera
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
        if (camera) {
            ready++;
            cameraText.setText("Granted \u2014 ready to scan QR codes");
            cameraText.setTextColor(Ui.GREEN);
            Ui.styleButton(this, cameraBtn, "Manage", Ui.KIND_SECONDARY, Ui.TEAL, true);
            cameraBtn.setContentDescription("Manage camera permission");
        } else if (cameraBlocked) {
            cameraText.setText("Blocked \u2014 enable camera in Settings");
            cameraText.setTextColor(Ui.RED);
            Ui.styleButton(this, cameraBtn, "Settings", Ui.KIND_PRIMARY, Ui.RED, true);
            cameraBtn.setContentDescription("Open camera permission settings");
        } else {
            cameraText.setText("Not granted \u2014 needed for QR scanning");
            cameraText.setTextColor(Ui.AMBER);
            Ui.styleButton(this, cameraBtn, getString(R.string.btn_grant), Ui.KIND_PRIMARY, Ui.TEAL, true);
            cameraBtn.setContentDescription("Grant camera permission");
        }
        boolean bluetooth = hasBluetoothPermissions();
        if (bluetooth) {
            ready++;
            btPermissionState.setText("Granted");
            btPermissionState.setTextColor(Ui.GREEN);
            Ui.styleButton(this, btPermissionAction, "Manage", Ui.KIND_SECONDARY, Ui.TEAL, true);
        } else {
            btPermissionState.setText(Build.VERSION.SDK_INT >= 31
                    ? "Not granted \u2014 needed for Bluetooth pairing"
                    : "Location permission needed for Bluetooth");
            btPermissionState.setTextColor(Ui.AMBER);
            Ui.styleButton(this, btPermissionAction, getString(R.string.btn_grant),
                    Ui.KIND_PRIMARY, Ui.TEAL, true);
        }
        readinessHint.setText(ready == 5
                ? "All permissions ready. Camera is only used to scan pairing QR codes."
                : "Camera is only for QR scanning; file access, notifications and Nearby devices keep the bridge reliable.");
        if (ready == 5) {
            Ui.setPill(readinessCount, "READY", Ui.GREEN, Ui.withAlpha(Ui.GREEN, 18), Ui.withAlpha(Ui.GREEN, 62));
        } else {
            Ui.setPill(readinessCount, ready + "/5 SETUP", Ui.AMBER, Ui.withAlpha(Ui.AMBER, 18), Ui.withAlpha(Ui.AMBER, 62));
        }

        if (statsText != null) {
            statsText.setText("requests " + ServerRuntime.requests.get()
                    + "  \u2022  in " + human(ServerRuntime.bytesIn.get())
                    + "  \u2022  out " + human(ServerRuntime.bytesOut.get())
                    + "  \u2022  auth fails " + ServerRuntime.authFailures.get()
                    + "\nlast  " + ServerRuntime.lastOp + "  " + shorten(ServerRuntime.lastPath, 34)
                    + "  " + ServerRuntime.lastMs + " ms");
        }
        updateClientViews();
        updateLanViews();
        refreshBluetooth();
        long peerVersion = PeerStatus.version();
        if (peerVersion != lastPeerStatusVersion) {
            lastPeerStatusVersion = peerVersion;
            if (activePage == PAGE_SECURITY) refreshBluetoothPeers();
        }
        if (activePage == PAGE_AUDIT) updateAuditView();
    }

    private int lastClientCount = -1;
    private String lastClientPolicySignature;

    private void updateClientViews() {
        if (clientsText == null) return;
        int count = PairStore.count(this);
        if (count == 0) {
            clientsText.setText(R.string.clients_none);
        } else if (count == 1) {
            clientsText.setText(R.string.clients_one);
        } else {
            clientsText.setText(getString(R.string.clients_many, count));
        }
        clientsCount.setText(String.valueOf(count));
        revokeClientsBtn.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        List<PairStore.Client> clients = PairStore.list(this);
        Set<String> activeIds = new HashSet<String>();
        StringBuilder signature = new StringBuilder();
        for (PairStore.Client client : clients) {
            activeIds.add(client.id);
            signature.append(client.id).append(':').append(client.policy).append(';');
        }
        BtBindingStore.retain(this, activeIds);
        String nextSignature = signature.toString();
        if (count == lastClientCount && nextSignature.equals(lastClientPolicySignature)) return;
        lastClientCount = count;
        lastClientPolicySignature = nextSignature;
        clientsContainer.removeAllViews();
        if (count == 0) {
            clientsContainer.addView(Ui.text(this, "No clients paired yet.", 12f, Ui.FAINT, Ui.sans()));
            return;
        }
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (PairStore.Client client : clients) {
            LinearLayout row = row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
            row.addView(Ui.iconBox(this, R.drawable.ic_link, Ui.VIOLET, 32, 16),
                    new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(Ui.dp(this, 11), 0, 0, 0);
            copy.addView(Ui.text(this, client.name, 13.5f, Ui.TEXT, Ui.sansMedium()));
            String fp = client.fingerprint == null ? "" : client.fingerprint;
            if (fp.length() > 16) fp = fp.substring(0, 16) + "\u2026";
            copy.addView(Ui.text(this, fp + (client.createdAt > 0 ? "  \u00b7  " + day.format(new Date(client.createdAt)) : ""),
                    10.5f, Ui.MUTED, Ui.mono()));
            row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final String clientId = client.id;
            Button policyBtn = Ui.button(this,
                    "Policy: " + PairStore.Policy.label(client.policy),
                    Ui.KIND_SECONDARY, Ui.VIOLET, true);
            policyBtn.setOnClickListener(v -> {
                int next = client.policy + 1;
                if (next > PairStore.Policy.NO_PROXY) next = PairStore.Policy.FULL;
                PairStore.setPolicy(this, clientId, next);
                refresh();
                updateClientViews();
            });
            row.addView(policyBtn, new LinearLayout.LayoutParams(
                    Ui.dp(this, 118), Ui.dp(this, 38)));
            Button revokeBtn = Ui.button(this, "Revoke", Ui.KIND_DANGER, Ui.RED, true);
            revokeBtn.setOnClickListener(v -> {
                PairStore.revokeOne(this, clientId);
                refresh();
                updateClientViews();
            });
            row.addView(revokeBtn, new LinearLayout.LayoutParams(
                    Ui.dp(this, 72), Ui.dp(this, 38)));
            clientsContainer.addView(row);
        }
    }

    private void updateAuditView() {
        if (auditText == null) return;
        String text = EventLog.snapshotText(80, clock);
        if (text.equals(lastAuditText)) return;
        lastAuditText = text;
        auditText.setText(text.length() == 0 ? "No events yet." : text);
        int lines = text.length() == 0 ? 0 : text.split("\n").length;
        auditSummary.setText(lines + " recent event(s) shown. Stored on this device only; "
                + "export writes JSONL to Download/Latchkey/logs.");
    }

    private boolean notificationsAllowed() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        android.app.NotificationManager nm =
                (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nm == null || nm.areNotificationsEnabled();
    }

    private void notificationAction() {
        EventLog.info("ui", "notifications", "notification settings requested");
        if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed()
                && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Notification settings unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void cameraAction() {
        EventLog.info("ui", "camera", "camera permission action selected");
        if (hasCameraPermission()) {
            openAppSettings();
            return;
        }
        if (cameraAsked
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            openAppSettings();
            return;
        }
        if (cameraAsked) {
            showCameraRationale();
            return;
        }
        requestCameraPermission();
    }

    private void showCameraRationale() {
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
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putBoolean(PREF_CAMERA_ASKED, true).apply();
        EventLog.info("ui", "camera", "camera permission requested");
        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception failure) {
            EventLog.warn("ui", "settings", "app settings unavailable");
            Toast.makeText(this, "App settings unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleBluetooth(boolean enable) {
        if (syncingSwitches) return;
        if (!ServerRuntime.running) {
            Toast.makeText(this, "Start the server first", Toast.LENGTH_SHORT).show();
            syncSwitch(btToggle, LatchkeyService.isBtRunning());
            return;
        }
        if (enable) {
            if (!hasBluetoothPermissions()) {
                syncSwitch(btToggle, false);
                requestBluetoothPermissions();
                return;
            }
            BluetoothAdapter adapter = bluetoothAdapter();
            boolean on = false;
            if (adapter != null) {
                try {
                    on = adapter.isEnabled();
                } catch (SecurityException ignored) {
                }
            }
            if (adapter == null) {
                Toast.makeText(this, "Bluetooth is unavailable on this phone",
                        Toast.LENGTH_SHORT).show();
                syncSwitch(btToggle, false);
                return;
            }
            if (!on) {
                Toast.makeText(this, "Turn Bluetooth on, then enable sharing",
                        Toast.LENGTH_SHORT).show();
                syncSwitch(btToggle, false);
                try {
                    startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                            REQ_BT_ENABLE);
                } catch (Exception e) {
                    Toast.makeText(this, "Turn Bluetooth on in Settings",
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }
            LatchkeyService.setBtEnabled(this, true);
            EventLog.info("ui", "bluetooth", "Bluetooth sharing enabled");
        } else {
            LatchkeyService.setBtEnabled(this, false);
            EventLog.info("ui", "bluetooth", "Bluetooth sharing disabled");
        }
        handler.postDelayed(this::refresh, 700L);
    }

    private void requestDiscoverable() {
        if (!LatchkeyService.isBtRunning()) {
            Toast.makeText(this, "Enable Bluetooth sharing first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions();
            return;
        }
        try {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120),
                    REQ_BT_DISCOVERABLE);
            EventLog.info("ui", "bluetooth", "discoverable mode requested");
        } catch (Exception e) {
            Toast.makeText(this, "Could not open discoverable settings",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void startBtScan() {
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions();
            return;
        }
        BluetoothAdapter adapter = bluetoothAdapter();
        if (adapter == null) {
            Toast.makeText(this, "Bluetooth is unavailable on this phone",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        boolean enabled;
        try {
            enabled = adapter.isEnabled();
        } catch (SecurityException e) {
            requestBluetoothPermissions();
            return;
        }
        if (!enabled) {
            Toast.makeText(this, "Turn Bluetooth on first", Toast.LENGTH_SHORT).show();
            try {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                        REQ_BT_ENABLE);
            } catch (Exception ignored) {
            }
            return;
        }
        if (btScanning) {
            Toast.makeText(this, "Bluetooth scan already running", Toast.LENGTH_SHORT).show();
            return;
        }
        if (btRefreshing) {
            Toast.makeText(this, "Wait for the Bluetooth check to finish", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (adapter.isDiscovering()) adapter.cancelDiscovery();
            btDevices.clear();
            renderNearbyDevices();
            btScanning = adapter.startDiscovery();
            if (!btScanning) {
                Toast.makeText(this, "Could not start Bluetooth scan",
                        Toast.LENGTH_SHORT).show();
            }
            EventLog.info("ui", "bluetooth", "Bluetooth scan started");
        } catch (SecurityException e) {
            requestBluetoothPermissions();
        }
        refreshBluetooth();
    }

    private void registerBtReceiver() {
        if (btReceiver != null) return;
        btReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                    BluetoothDevice device = deviceExtra(intent);
                    if (device == null) return;
                    String address = btAddress(device);
                    if (address.length() == 0) return;
                    btDevices.put(address, device);
                    renderNearbyDevices();
                } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                    btScanning = false;
                    renderNearbyDevices();
                    refreshBluetooth();
                } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                    onBondStateChanged(intent);
                } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                    PeerStatus.clearType("bt");
                    updateBtPairedSummary();
                    refreshBluetoothPeers();
                    refreshBluetooth();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(btReceiver, filter);
            }
        } catch (Exception e) {
            btReceiver = null;
            EventLog.warn("bluetooth", "receiver-failed",
                    "could not register Bluetooth receiver");
        }
    }

    private void unregisterBtReceiver() {
        if (btReceiver == null) return;
        BluetoothAdapter adapter = bluetoothAdapter();
        if (adapter != null) {
            try {
                if (adapter.isDiscovering()) adapter.cancelDiscovery();
            } catch (SecurityException ignored) {
            }
        }
        try {
            unregisterReceiver(btReceiver);
        } catch (Exception ignored) {
        }
        btReceiver = null;
        btScanning = false;
    }

    private void checkPendingBond() {
        BluetoothDevice device = pendingBondDevice;
        if (device == null) return;
        int state;
        try {
            state = device.getBondState();
        } catch (SecurityException e) {
            return;
        }
        if (state == BluetoothDevice.BOND_BONDED) {
            pendingBondDevice = null;
            String address = btAddress(device);
            if (address.length() > 0) btDevices.put(address, device);
            renderNearbyDevices();
            startBtPairing(device);
        } else if (state == BluetoothDevice.BOND_NONE) {
            pendingBondDevice = null;
            Toast.makeText(this, "Bluetooth pairing was cancelled",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void onBondStateChanged(Intent intent) {
        BluetoothDevice device = deviceExtra(intent);
        if (device == null) return;
        int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
        String address = btAddress(device);
        if (pendingBondDevice != null) {
            String pendingAddress = btAddress(pendingBondDevice);
            if (!pendingAddress.equalsIgnoreCase(address)) return;
            if (state == BluetoothDevice.BOND_BONDED) {
                BluetoothDevice paired = pendingBondDevice;
                pendingBondDevice = null;
                btDevices.put(address, paired);
                renderNearbyDevices();
                startBtPairing(paired);
            } else if (state == BluetoothDevice.BOND_NONE) {
                pendingBondDevice = null;
                Toast.makeText(this, "Bluetooth pairing was cancelled",
                        Toast.LENGTH_SHORT).show();
            }
        }
        renderNearbyDevices();
    }

    private void renderNearbyDevices() {
        if (btNearbyContainer == null) return;
        btNearbyContainer.removeAllViews();
        if (btDevices.isEmpty()) {
            TextView empty = Ui.text(this, "Tap Scan to look for phones nearby.",
                    12f, Ui.FAINT, Ui.sans());
            empty.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
            btNearbyContainer.addView(empty);
        } else {
            for (BluetoothDevice device : btDevices.values()) {
                String address = btAddress(device);
                if (address.length() == 0) continue;
                if (btNearbyContainer.getChildCount() > 0) {
                    btNearbyContainer.addView(Ui.divider(this));
                }
                btNearbyContainer.addView(btNearbyRow(device, address));
            }
        }
        if (btScanState != null) {
            if (btScanning) {
                btScanState.setText("Scanning\u2026  " + btDevices.size() + " found");
                btScanState.setTextColor(Ui.TEAL);
            } else if (btDevices.isEmpty()) {
                btScanState.setText("No nearby devices yet");
                btScanState.setTextColor(Ui.MUTED);
            } else {
                btScanState.setText(btDevices.size() == 1
                        ? "1 device found" : btDevices.size() + " devices found");
                btScanState.setTextColor(Ui.MUTED);
            }
        }
    }

    private View btNearbyRow(final BluetoothDevice device, String address) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        row.setClickable(true);
        row.setFocusable(true);
        row.addView(Ui.iconBox(this, R.drawable.ic_bluetooth, Ui.TEAL, 34, 17),
                new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 8), 0);
        TextView title = Ui.text(this, btName(device), 13.5f, Ui.TEXT, Ui.sansMedium());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title);
        int bondState;
        try {
            bondState = device.getBondState();
        } catch (SecurityException e) {
            bondState = BluetoothDevice.BOND_NONE;
        }
        TextView detail = Ui.text(this, address + " \u00b7 " + bondLabel(bondState),
                10f, Ui.MUTED, Ui.mono());
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0, Ui.dp(this, 2), 0, 0);
        copy.addView(detail);
        row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.FAINT, 15),
                new LinearLayout.LayoutParams(Ui.dp(this, 15), Ui.dp(this, 15)));
        row.setOnClickListener(v -> connectBtDevice(device));
        return row;
    }

    private void connectBtDevice(BluetoothDevice device) {
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions();
            return;
        }
        if (!ServerRuntime.running) {
            Toast.makeText(this, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        String address = btAddress(device);
        if (address.length() == 0) return;
        int state;
        try {
            state = device.getBondState();
        } catch (SecurityException e) {
            requestBluetoothPermissions();
            return;
        }
        if (state == BluetoothDevice.BOND_BONDING) {
            Toast.makeText(this, "Finish the system Bluetooth pairing first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (state == BluetoothDevice.BOND_BONDED) {
            startBtPairing(device);
            return;
        }
        if (pendingBondDevice != null) {
            Toast.makeText(this, "Finish the current Bluetooth pairing first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            pendingBondDevice = device;
            if (!device.createBond()) {
                pendingBondDevice = null;
                Toast.makeText(this, "Could not start Bluetooth pairing",
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Confirm the system Bluetooth pairing",
                        Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException e) {
            pendingBondDevice = null;
            requestBluetoothPermissions();
        }
    }

    private void startBtPairing(final BluetoothDevice device) {
        if (!ServerRuntime.running) {
            Toast.makeText(this, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions();
            return;
        }
        final String address = btAddress(device);
        final BluetoothAdapter adapter = bluetoothAdapter();
        if (address.length() == 0 || adapter == null) {
            Toast.makeText(this, "Bluetooth is unavailable on this phone",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        BtPeerStore.Peer existing = BtPeerStore.findByAddress(this, address);
        final String clientId = existing == null || existing.clientId.length() == 0
                ? java.util.UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.US)
                : existing.clientId;
        final String clientName = safeBtName(android.os.Build.MODEL, "android");
        Toast.makeText(this, "Requesting Latchkey pairing\u2026", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] key = null;
                try {
                    JSONObject response = BluetoothClient.requestPairing(adapter, address,
                            clientId, clientName, ServerRuntime.VERSION);
                    key = Crypto.decodeKey(response.optString("key", ""));
                    if (key.length != Crypto.KEY_BYTES) {
                        throw new IllegalArgumentException("invalid key length");
                    }
                    JSONObject server = response.optJSONObject("server");
                    String name = server == null ? btName(device)
                            : server.optString("name", btName(device));
                    name = safeBtName(name, "Bluetooth phone");
                    final BtPeerStore.Peer peer = BtPeerStore.put(MainActivity.this,
                            "bt-" + address.replace(":", "").toLowerCase(Locale.US),
                            name, address, clientId, key,
                            response.optString("fingerprint", ""));
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "Paired with " + peer.name, Toast.LENGTH_SHORT).show();
                            refreshBluetoothPeers();
                            refresh();
                        }
                    });
                } catch (BluetoothClient.PairingException e) {
                    final String message = btPairError(e.code);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, message,
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception e) {
                    EventLog.error("bluetooth", "pairing-failed",
                            "could not pair over Bluetooth");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "Could not pair over Bluetooth", Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    if (key != null) Arrays.fill(key, (byte) 0);
                }
            }
        }, "latchkey-bt-pair").start();
    }

    private static String btPairError(String code) {
        if ("pairing_denied".equals(code)) return "Pairing was denied on the other phone.";
        if ("pairing_timeout".equals(code)) {
            return "Pairing timed out. Keep Latchkey open on the other phone.";
        }
        if ("pairing_busy".equals(code)) {
            return "Another Bluetooth pairing is already pending.";
        }
        if ("bt_not_bonded".equals(code)) return "Finish the system Bluetooth pairing first.";
        if ("bt_permission".equals(code)) return "Grant the Nearby devices permission.";
        if ("bt_off".equals(code)) return "Turn Bluetooth on first.";
        if ("remote_offline".equals(code)) {
            return "Could not reach the other phone. Make sure Bluetooth sharing is on there.";
        }
        return "Pairing failed: " + code;
    }

    private void refreshBluetooth() {
        if (btStatus == null || btToggle == null) return;
        BluetoothAdapter adapter = bluetoothAdapter();
        boolean available = adapter != null;
        boolean enabled = false;
        String adapterName = "Bluetooth";
        if (available) {
            try {
                enabled = adapter.isEnabled();
                String value = adapter.getName();
                if (value != null && value.length() > 0) adapterName = value;
            } catch (SecurityException ignored) {
            }
        }
        boolean permissions = hasBluetoothPermissions();
        boolean running = ServerRuntime.running;
        boolean sharing = LatchkeyService.isBtRunning();

        if (sharing) {
            String label = LatchkeyService.btAddressLabel();
            btStatus.setText("Sharing on" + (label == null ? "" : " \u00b7 " + label));
            btStatus.setTextColor(Ui.TEAL);
        } else if (!available) {
            btStatus.setText("Bluetooth is unavailable on this phone.");
            btStatus.setTextColor(Ui.AMBER);
        } else if (!enabled) {
            btStatus.setText("Bluetooth is off.");
            btStatus.setTextColor(Ui.AMBER);
        } else if (!permissions) {
            btStatus.setText("Nearby devices permission is required.");
            btStatus.setTextColor(Ui.AMBER);
        } else {
            btStatus.setText("Bluetooth sharing is off.");
            btStatus.setTextColor(Ui.MUTED);
        }

        if (!running) {
            btSummary.setText("Start the server to enable Bluetooth sharing.");
        } else if (sharing) {
            btSummary.setText("Other Latchkey phones can pair with " + adapterName
                    + " while Bluetooth sharing stays on.");
        } else {
            btSummary.setText("Turn on Bluetooth sharing to pair phones without Wi-Fi.");
        }

        syncSwitch(btToggle, sharing);
        btToggle.setEnabled(running && available);
        btToggle.setAlpha(running && available ? 1f : 0.5f);

        boolean ready = running && enabled && permissions && sharing;
        boolean scanReady = enabled && permissions;
        if (homeBtDiscoverable != null) {
            homeBtDiscoverable.setEnabled(ready);
            homeBtDiscoverable.setAlpha(ready ? 1f : 0.45f);
        }
        updateBtBusyControls(scanReady);
        updateBtPairedSummary();

        if (btPermissionState != null) {
            if (permissions) {
                btPermissionState.setText("Granted");
                btPermissionState.setTextColor(Ui.GREEN);
                btPermissionAction.setText("Manage");
            } else {
                btPermissionState.setText(Build.VERSION.SDK_INT >= 31
                        ? "Nearby devices permission needed" : "Location permission needed");
                btPermissionState.setTextColor(Ui.AMBER);
                btPermissionAction.setText("Grant");
            }
        }
    }

    private void updateBtBusyControls(boolean scanReady) {
        if (homeBtScan == null) return;
        boolean busy = btScanning || btRefreshing;
        boolean enabled = scanReady && !busy;
        homeBtScan.setEnabled(enabled);
        homeBtScan.setAlpha(enabled ? 1f : 0.45f);
        if (homeBtScanProgress != null) {
            homeBtScanProgress.setVisibility(btScanning ? View.VISIBLE : View.GONE);
        }
    }

    private void updateBtPairedSummary() {
        if (btPairedSummary == null) return;
        List<BtPeerStore.Peer> peers = BtPeerStore.list(this);
        int online = 0;
        int known = 0;
        long checkedAt = 0L;
        for (int i = 0; i < peers.size(); i++) {
            String id = peers.get(i).id;
            String status = PeerStatus.effective("bt", id, 0L);
            if (!PeerStatus.UNKNOWN.equals(status)) known++;
            if (PeerStatus.ONLINE.equals(status)) online++;
            checkedAt = Math.max(checkedAt, PeerStatus.checkedAt("bt", id));
        }
        String text;
        if (btRefreshing) {
            text = "Paired phones: " + peers.size() + " \u00b7 checking\u2026";
        } else if (peers.isEmpty()) {
            text = "No paired phones yet. Pair one with Scan nearby.";
        } else if (checkedAt <= 0L || known == 0) {
            text = "Paired phones: " + peers.size() + " \u00b7 status unknown";
        } else {
            text = "Paired phones: " + peers.size() + " \u00b7 " + online
                    + " online \u00b7 checked " + btCheckedAgo(checkedAt);
        }
        if (!text.contentEquals(btPairedSummary.getText())) btPairedSummary.setText(text);

        boolean ready = !peers.isEmpty() && !btRefreshing && !btScanning;
        String label = btRefreshing ? "Refreshing\u2026" : "Refresh";
        if (homeBtRefresh != null) {
            homeBtRefresh.setEnabled(ready);
            homeBtRefresh.setAlpha(ready ? 1f : 0.45f);
            if (!label.contentEquals(homeBtRefresh.getText())) homeBtRefresh.setText(label);
        }
        if (btPeerRefresh != null) {
            btPeerRefresh.setEnabled(ready);
            btPeerRefresh.setAlpha(ready ? 1f : 0.45f);
            if (!label.contentEquals(btPeerRefresh.getText())) btPeerRefresh.setText(label);
        }
        if (homeBtProgress != null) {
            homeBtProgress.setVisibility(btRefreshing ? View.VISIBLE : View.GONE);
        }
    }

    private String btCheckedAgo(long checkedAt) {
        long age = Math.max(0L, System.currentTimeMillis() - checkedAt);
        if (age < 1000L) return "just now";
        if (age < 60000L) return (age / 1000L) + "s ago";
        if (age < 3600000L) return (age / 60000L) + "m ago";
        return (age / 3600000L) + "h ago";
    }

    private void refreshBtPeerStatuses() {
        if (btRefreshing) return;
        if (btScanning) {
            Toast.makeText(this, "Wait for the Bluetooth scan to finish", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<BtPeerStore.Peer> peers = BtPeerStore.list(this);
        if (peers.isEmpty()) {
            updateBtPairedSummary();
            Toast.makeText(this, "Pair a Bluetooth phone first", Toast.LENGTH_SHORT).show();
            return;
        }
        btRefreshing = true;
        updateBtPairedSummary();
        refreshBluetooth();
        refreshBluetoothPeers();
        refreshBtPeerStatusAt(peers, 0);
    }

    private void refreshBtPeerStatusAt(final List<BtPeerStore.Peer> peers, final int index) {
        if (index >= peers.size()) {
            btRefreshing = false;
            refreshBluetoothPeers();
            refreshBluetooth();
            return;
        }
        final BtPeerStore.Peer peer = peers.get(index);
        PeerStatus.probeAsync(this, "bt", peer.id, new PeerStatus.Callback() {
            public void onResult(String status) {
                refreshBluetoothPeers();
                updateBtPairedSummary();
                refreshBtPeerStatusAt(peers, index + 1);
            }
        });
    }

    private void refreshBluetoothPeers() {
        if (btPeersContainer == null) return;
        List<BtPeerStore.Peer> peers = BtPeerStore.list(this);
        btPeersContainer.removeAllViews();
        for (int i = 0; i < peers.size(); i++) {
            BtPeerStore.Peer peer = peers.get(i);
            if (btPeersContainer.getChildCount() > 0) btPeersContainer.addView(Ui.divider(this));
            btPeersContainer.addView(btPeerRow(peer));
        }
        if (peers.isEmpty()) {
            TextView empty = Ui.text(this,
                    "No Bluetooth phones paired yet. Pair one from Nearby Bluetooth.",
                    12f, Ui.FAINT, Ui.sans());
            empty.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
            btPeersContainer.addView(empty);
        }
        btPeersCount.setText(peers.size() == 1 ? "1 PHONE" : peers.size() + " PHONES");
        lastPeerStatusVersion = PeerStatus.version();
        updateBtPairedSummary();
    }

    private View btPeerRow(final BtPeerStore.Peer peer) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        row.setClickable(true);
        row.setFocusable(true);
        row.addView(Ui.iconBox(this, R.drawable.ic_bluetooth, Ui.TEAL, 34, 17),
                new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 8), 0);
        TextView title = Ui.text(this, peer.name, 13.5f, Ui.TEXT, Ui.sansMedium());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title);
        TextView detail = Ui.text(this, peer.address, 10f, Ui.MUTED, Ui.mono());
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0, Ui.dp(this, 2), 0, 0);
        copy.addView(detail);
        final String peerId = peer.id;
        final TextView state = Ui.text(this,
                PeerStatus.label(PeerStatus.effective("bt", peerId, 0L)), 10f,
                PeerStatus.color(PeerStatus.effective("bt", peerId, 0L)), Ui.sans());
        state.setPadding(0, Ui.dp(this, 1), 0, 0);
        copy.addView(state);
        row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button caps = Ui.button(this, "Caps: " + PeerCaps.label(peer.caps),
                Ui.KIND_SECONDARY, Ui.TEAL, true);
        caps.setOnClickListener(v -> {
            int next;
            if (peer.caps == PeerCaps.ALL) next = PeerCaps.CAP_READ;
            else if (peer.caps == PeerCaps.CAP_READ) {
                next = PeerCaps.CAP_READ | PeerCaps.CAP_WRITE;
            } else next = PeerCaps.ALL;
            BtPeerStore.setCaps(this, peer.id, next);
            refreshBluetoothPeers();
            refresh();
        });
        row.addView(caps, new LinearLayout.LayoutParams(
                Ui.dp(this, 128), Ui.dp(this, 38)));

        row.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.FAINT, 15),
                new LinearLayout.LayoutParams(Ui.dp(this, 15), Ui.dp(this, 15)));
        row.setOnClickListener(v -> confirmForgetBtPeer(peer));
        return row;
    }

    private void confirmForgetBtPeer(final BtPeerStore.Peer peer) {
        new AlertDialog.Builder(this)
                .setTitle("Forget Bluetooth phone?")
                .setMessage(peer.name + " will lose Latchkey access. "
                        + "The Android Bluetooth bond is not removed.")
                .setPositiveButton("Forget", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        BtPeerStore.revoke(MainActivity.this, peer.id);
                        refreshBluetoothPeers();
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showBluetoothPairing(final BluetoothPairing.Request request) {
        if (request == null || isFinishing() || request.id.equals(btDialogId)) return;
        btDialogId = request.id;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Allow Bluetooth pairing?")
                .setMessage(request.name + " (" + request.address + ") wants to pair with Latchkey."
                        + "\n\nOnly allow this if you recognize the other phone.")
                .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        BluetoothPairing.respond(request.id, true);
                    }
                })
                .setNegativeButton("Deny", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        BluetoothPairing.respond(request.id, false);
                    }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override
                    public void onCancel(DialogInterface d) {
                        BluetoothPairing.respond(request.id, false);
                    }
                })
                .show();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                if (request.id.equals(btDialogId)) btDialogId = null;
            }
        });
    }

    private void showCurrentBluetoothPairing() {
        BluetoothPairing.Request request = BluetoothPairing.current();
        if (request != null) showBluetoothPairing(request);
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBluetoothPermissions() {
        String[] permissions;
        if (Build.VERSION.SDK_INT >= 31) {
            permissions = new String[] {
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE
            };
        } else {
            permissions = new String[] { Manifest.permission.ACCESS_FINE_LOCATION };
        }
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                .putBoolean(PREF_BT_ASKED, true).apply();
        EventLog.info("ui", "permission", "Bluetooth permission requested");
        requestPermissions(permissions, REQ_BT);
    }

    private void bluetoothPermissionAction() {
        if (hasBluetoothPermissions()) {
            openAppSettings();
            return;
        }
        boolean asked = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                .getBoolean(PREF_BT_ASKED, false);
        String permission = Build.VERSION.SDK_INT >= 31
                ? Manifest.permission.BLUETOOTH_CONNECT
                : Manifest.permission.ACCESS_FINE_LOCATION;
        if (asked && !shouldShowRequestPermissionRationale(permission)) {
            openAppSettings();
            return;
        }
        requestBluetoothPermissions();
    }

    private BluetoothAdapter bluetoothAdapter() {
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    private static String btAddress(BluetoothDevice device) {
        try {
            String value = device.getAddress();
            return value == null ? "" : value;
        } catch (SecurityException e) {
            return "";
        }
    }

    private static String btName(BluetoothDevice device) {
        try {
            String value = device.getName();
            return value == null || value.length() == 0 ? "Bluetooth device" : value;
        } catch (SecurityException e) {
            return "Bluetooth device";
        }
    }

    private static String bondLabel(int state) {
        if (state == BluetoothDevice.BOND_BONDED) return "Bonded";
        if (state == BluetoothDevice.BOND_BONDING) return "Bonding\u2026";
        return "Not bonded";
    }

    private static String safeBtName(String value, String fallback) {
        if (value == null) return fallback;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length() && out.length() < 48; i++) {
            char c = value.charAt(i);
            if (c >= 0x20 && c <= 0x7e) out.append(c);
        }
        return out.length() == 0 ? fallback : out.toString();
    }

    private void syncSwitch(android.widget.Switch view, boolean checked) {
        if (view == null || view.isChecked() == checked) return;
        syncingSwitches = true;
        view.setChecked(checked);
        syncingSwitches = false;
    }

    private void updatePairingState() {
        if (pairingStateText == null) return;
        JSONObject state = PairingManager.status(this);
        boolean enabled = state.optBoolean("enabled", true);
        boolean active = state.optBoolean("active", false);
        long remaining = state.optLong("remaining", 0L);
        int failures = state.optInt("failures", 0);
        String text = enabled ? "Pairing open" : "Pairing closed";
        if (active) text += "  \u00b7  " + (remaining / 1000L) + "s left";
        if (failures > 0) text += "  \u00b7  " + failures + " failed";
        pairingStateText.setText(text);
        Ui.styleButton(this, pairingToggleBtn, enabled ? "Close pairing" : "Open pairing",
                enabled ? Ui.KIND_DANGER : Ui.KIND_SECONDARY,
                enabled ? Ui.RED : Ui.VIOLET, true);
        cancelLinkBtn.setEnabled(active);
        pairBtn.setEnabled(enabled);
    }

    private void pairAssistant() {
        if (!ServerRuntime.running) {
            Toast.makeText(this, "Start the server first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String link = PairingManager.createLink(this, appFingerprint(),
                    ServerRuntime.port);
            ClipboardManager clipboard =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                Toast.makeText(this, "Clipboard unavailable", Toast.LENGTH_SHORT).show();
                return;
            }
            ClipData clip = ClipData.newPlainText("Latchkey pairing link", link);
            if (Build.VERSION.SDK_INT >= 33) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
            pairHint.setText(R.string.pair_copied);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    pairHint.setText(R.string.pair_hint);
                }
            }, 5000L);
            Toast.makeText(this, "Pairing link copied", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            String message = e.getMessage();
            if (message == null || message.length() == 0) {
                message = e.getClass().getSimpleName();
            }
            EventLog.error("pair", "link-failed", message);
            Toast.makeText(this, "Could not create pairing link",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void confirmRevokeClients() {
        final int count = PairStore.count(this);
        if (count == 0) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Revoke paired clients and rotate key?")
                .setMessage(count + (count == 1 ? " client" : " clients")
                        + " will lose access immediately and the legacy key will be regenerated.")
                .setPositiveButton("Revoke & rotate", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int revoked = PairManager.revokeAll(MainActivity.this);
                        BtBindingStore.clear(MainActivity.this);
                        String newKey = PairManager.regenerateKey(MainActivity.this);
                        EventLog.warn("key", "regenerate",
                                "access key regenerated from app revoke");
                        key = KeyStoreManager.getOrCreateKey(MainActivity.this);
                        updateKeyViews();
                        updateClientViews();
                        LatchkeyService.restart(MainActivity.this);
                        Toast.makeText(MainActivity.this,
                                "Revoked " + revoked + (revoked == 1 ? " client" : " clients")
                                        + " · key rotated",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String appFingerprint() {
        try {
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), flags);
            Signature[] signatures = null;
            if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
                signatures = info.signingInfo.getApkContentsSigners();
            } else if (info.signatures != null) {
                signatures = info.signatures;
            }
            if (signatures != null && signatures.length > 0) {
                return Crypto.fingerprint(signatures[0].toByteArray());
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void showLog() {
        String text = EventLog.snapshotText(500, clock);
        if (text.length() == 0) {
            text = "No activity yet.";
        }
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextIsSelectable(true);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextSize(11);
        int padding = dp(16);
        view.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle("Activity log (last 500)")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .show();
        EventLog.info("log", "view", "recent activity log viewed");
    }

    private void runFullDiagnostic() {
        if (diagnosticBtn == null) return;
        diagnosticBtn.setEnabled(false);
        diagnosticSummary.setText("Running diagnostic\u2026");
        final String tag = "v" + ServerRuntime.VERSION;
        new Thread(new Runnable() {
            public void run() {
                final DiagnosticReport report = Diagnostics.run(MainActivity.this, tag);
                writeDiagnosticReport(report);
                runOnUiThread(new Runnable() {
                    public void run() {
                        String status = report.status();
                        int color = "RED".equals(status) ? Ui.RED
                                : ("GREEN".equals(status) ? Ui.GREEN : Ui.AMBER);
                        Ui.setPill(diagnosticStatusPill, diagnosticStatusLabel(status),
                                color, Ui.withAlpha(color, 18), Ui.withAlpha(color, 62));
                        JSONObject counts = report.summary();
                        diagnosticSummary.setText(counts.optInt("PASS") + " pass  \u00b7  "
                                + counts.optInt("WARN") + " warn  \u00b7  "
                                + counts.optInt("FAIL") + " fail  \u00b7  "
                                + counts.optInt("AGENT-ONLY") + " agent-only");
                        diagnosticLastRun.setText("Last: " + lastDiagnosticPath);
                        diagnosticBtn.setEnabled(true);
                        Toast.makeText(MainActivity.this,
                                "Diagnostic " + status + " \u2022 " + lastDiagnosticPath,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "latchkey-diagnostic").start();
    }

    private String diagnosticStatusLabel(String status) {
        if ("RED".equals(status)) return "RED / FAIL";
        if ("GREEN".equals(status)) return "GREEN / PASS";
        return "YELLOW / REVIEW";
    }

    private void writeDiagnosticReport(DiagnosticReport report) {
        File directory = new File("/sdcard/Download/Latchkey/diagnostics/");
        if (!directory.exists() && !directory.mkdirs()) {
            lastDiagnosticPath = "could not create diagnostics directory";
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        String base = "diagnostic-v" + ServerRuntime.VERSION + "-" + stamp;
        File json = new File(directory, base + ".json");
        File markdown = new File(directory, base + ".md");
        try {
            OutputStreamWriter out = new OutputStreamWriter(
                    new FileOutputStream(json), StandardCharsets.UTF_8);
            try {
                out.write(report.toJson().toString(2));
            } finally {
                out.close();
            }
            OutputStreamWriter text = new OutputStreamWriter(
                    new FileOutputStream(markdown), StandardCharsets.UTF_8);
            try {
                text.write(report.toMarkdown());
            } finally {
                text.close();
            }
            for (File file : new File[]{json, markdown}) {
                file.setReadable(false, false);
                file.setWritable(false, false);
                file.setReadable(true, true);
                file.setWritable(true, true);
            }
            lastDiagnosticPath = json.getAbsolutePath();
            EventLog.info("diagnostic", "run", report.status() + " report exported",
                    Json.put(Json.obj(), "path", lastDiagnosticPath));
        } catch (Exception failure) {
            lastDiagnosticPath = "report export failed: " + failure.getMessage();
        }
    }

    private void exportLog() {
        final File directory = new File(
                Environment.getExternalStorageDirectory(), "Download/Latchkey/logs");
        final String name = "latchkey-events-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + ".jsonl";
        final File destination = new File(directory, name);
        EventLog.info("log", "export", "activity log export requested");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    long bytes = EventLog.exportTo(destination);
                    EventLog.info("log", "exported", bytes + " bytes exported",
                            Json.put(Json.obj(), "path", destination.getAbsolutePath()));
                    final String message = "Exported " + human(bytes) + " to "
                            + destination.getAbsolutePath();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, message,
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (final Exception e) {
                    String message = e.getMessage();
                    if (message == null || message.length() == 0) {
                        message = e.getClass().getSimpleName();
                    }
                    EventLog.error("log", "export-failed", message);
                    final String text = message;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "Export failed: " + text, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "latchkey-log-export").start();
    }

    private void clearLog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_log_title)
                .setMessage(R.string.clear_log_message)
                .setPositiveButton(R.string.btn_clear_log,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        try {
                                            JSONObject cleared = EventLog.clear();
                                            int files = cleared.optInt("files", 0);
                                            long bytes = cleared.optLong("bytes", 0L);
                                            final String message = "Cleared " + files
                                                    + " log file(s), " + human(bytes);
                                            runOnUiThread(new Runnable() {
                                                @Override
                                                public void run() {
                                                    Toast.makeText(MainActivity.this,
                                                            message, Toast.LENGTH_SHORT).show();
                                                }
                                            });
                                        } catch (final Exception e) {
                                            String message = e.getMessage();
                                            if (message == null || message.length() == 0) {
                                                message = e.getClass().getSimpleName();
                                            }
                                            EventLog.error("log", "clear-failed", message);
                                            final String text = message;
                                            runOnUiThread(new Runnable() {
                                                @Override
                                                public void run() {
                                                    Toast.makeText(MainActivity.this,
                                                            "Clear failed: " + text,
                                                            Toast.LENGTH_LONG).show();
                                                }
                                            });
                                        }
                                    }
                                }, "latchkey-log-clear").start();
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startServer() {
        EventLog.info("ui", "start", "start requested from activity");
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
        if (!hasAllFilesAccess()) {
            EventLog.warn("permission", "missing", "all-files access is not granted");
            Toast.makeText(this, "Grant all-files access for file reads and writes",
                    Toast.LENGTH_LONG).show();
        }
        LatchkeyService.start(this);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 600L);
    }

    private void copyKey() {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "Clipboard unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipData clip = ClipData.newPlainText("Latchkey access key", key);
        if (Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        EventLog.info("key", "copy", "access key copied to clipboard");
        Toast.makeText(this, "Key copied", Toast.LENGTH_SHORT).show();
    }

    private void confirmRegenerate() {
        new AlertDialog.Builder(this)
                .setTitle("Generate a new key?")
                .setMessage("The legacy key stops working immediately. "
                        + "Paired clients keep access until you revoke them. "
                        + "The server will restart with the new key.")
                .setPositiveButton("New key", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean wasRunning = ServerRuntime.running;
                        key = KeyStoreManager.regenerate(MainActivity.this);
                        keyVisible = false;
                        updateKeyViews();
                        if (wasRunning) {
                            EventLog.warn("key", "restart", "restarting server after key change");
                            LatchkeyService.restart(MainActivity.this);
                        }
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                refresh();
                            }
                        }, 700L);
                        Toast.makeText(MainActivity.this, "New key generated",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                return;
            } catch (Exception ignored) {
            }
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return;
            } catch (Exception ignored) {
            }
        }
        requestPermissions(new String[]{
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
        }, REQ_STORAGE);
    }

    private void requestBatteryExemption() {
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (power != null && power.isIgnoringBatteryOptimizations(getPackageName())) {
            EventLog.info("battery", "already-exempt", "battery optimization already disabled");
            Toast.makeText(this, "Battery optimization already disabled",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception first) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception second) {
                EventLog.warn("battery", "unavailable", "battery settings unavailable");
                Toast.makeText(this, "Battery settings unavailable",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        int granted = 0;
        for (int result : grantResults) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                granted++;
            }
        }
        EventLog.info("permission", "result", "request=" + requestCode
                + " granted=" + granted + "/" + grantResults.length);
        if (requestCode == REQ_BT) {
            boolean allowed = hasBluetoothPermissions();
            EventLog.info("permission", "bluetooth",
                    "bluetooth permission " + (allowed ? "granted" : "denied"));
            Toast.makeText(this, allowed
                            ? "Nearby devices allowed"
                            : "Bluetooth stays off until permission is granted.",
                    Toast.LENGTH_SHORT).show();
        }
        if (requestCode == REQ_CAMERA) {
            cameraAsked = true;
            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit()
                    .putBoolean(PREF_CAMERA_ASKED, true).apply();
            if (granted > 0) {
                Toast.makeText(this, "Camera ready for QR scanning",
                        Toast.LENGTH_SHORT).show();
            }
        }
        refresh();
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        return "\u2026" + text.substring(text.length() - Math.max(0, max - 1));
    }

    private static String human(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.US, "%.1f KiB", value);
        }
        value /= 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.US, "%.1f MiB", value);
        }
        value /= 1024.0;
        return String.format(Locale.US, "%.2f GiB", value);
    }

    private static String formatUptime(long ms) {
        long seconds = ms / 1000L;
        if (seconds < 60L) {
            return seconds + "s";
        }
        long minutes = seconds / 60L;
        if (minutes < 60L) {
            return minutes + "m " + (seconds % 60L) + "s";
        }
        long hours = minutes / 60L;
        return hours + "h " + (minutes % 60L) + "m";
    }


    private int dp(int value) {
        return Ui.dp(this, value);
    }

    private static final class Page {
        final View root;
        final LinearLayout body;

        Page(View root, LinearLayout body) {
            this.root = root;
            this.body = body;
        }
    }

    private static final class ReadinessRow {
        final TextView state;
        final Button action;

        ReadinessRow(TextView state, Button action) {
            this.state = state;
            this.action = action;
        }
    }

    private static final class Accordion {
        Collapsible expanded;
        final List<Collapsible> cards = new ArrayList<Collapsible>();
    }

    private static final class Collapsible {
        final LinearLayout card;
        final LinearLayout content;
        final TextView chevron;
        final int index;

        Collapsible(LinearLayout card, LinearLayout content, TextView chevron, int index) {
            this.card = card;
            this.content = content;
            this.chevron = chevron;
            this.index = index;
        }
    }

    private static final class NavBinding {
        final View container;
        final ImageView icon;
        final TextView label;
        final int page;

        NavBinding(View container, ImageView icon, TextView label, int page) {
            this.container = container;
            this.icon = icon;
            this.label = label;
            this.page = page;
        }
    }
}
