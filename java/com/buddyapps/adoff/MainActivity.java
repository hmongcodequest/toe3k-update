package com.buddyapps.adoff;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.adoff.gamepad.GamepadConfig;
import com.buddyapps.adoff.gamepad.GamepadEngine;
import com.buddyapps.adoff.gamepad.GamepadOverlay;
import com.buddyapps.adoff.gamepad.ShizukuBridge;
import com.buddyapps.adoff.gamepad.Toe3kGamepadIme;
import com.buddyapps.adoff.gamepad.Toe3kGamepadService;
import com.buddyapps.adoff.ui.NavBarView;
import com.buddyapps.adoff.ui.ShieldHeroView;
import com.buddyapps.adoff.ui.UiKit;
import com.buddyapps.adoff.ui.UiTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private static final int REQ_VPN = 1001;

    private TextView headerSub;
    private TextView headerProBadge;
    private NavBarView navBar;
    private ScrollView[] pages;

    // Dashboard views
    private LinearLayout heroCard;
    private ShieldHeroView shieldView;
    private TextView heroStatusTitle;
    private TextView heroStatusBadge;
    private TextView mpStatusPill;
    private Switch toggle;
    private LinearLayout privateDnsCard;
    private TextView privateDnsBody;
    private TextView blockedValue;
    private TextView totalValue;
    private LinearLayout proMetricsRow;
    private TextView lifetimeValue;
    private TextView blockRateValue;
    private TextView proCountdownBanner;
    private LinearLayout updateBannerCard;
    private TextView updateBannerTitle;
    private TextView updateBannerSub;
    private TextView updateBannerPill;
    private LinearLayout proTeaserCard;
    private TextView pingPill;
    private TextView lastBlockedBanner;
    private Button gameBtn;
    private LinearLayout testResultBox;
    private TextView testAdPill;
    private TextView testNetPill;

    // Ads tab views
    private TextView adsCountPill;
    private final Switch[] catSwitches = new Switch[3];
    private boolean ignoreCatSwitches = false;
    private LinearLayout topBlockedCard;
    private LinearLayout topBlockedContainer;
    private TextView topBlockedEmpty;
    private TextView modeBlockPill;
    private TextView modeAllowPill;
    private boolean ruleModeWhitelist = false;
    private EditText customInput;
    private LinearLayout customListContainer;
    private TextView customEmpty;
    private LinearLayout logContainer;
    private TextView logEmpty;
    private String logSearchQuery = "";
    private int logFilterMode = 0; // 0=all, 1=blocked, 2=allowed
    private final TextView[] logFilterPills = new TextView[3];

    // Settings tab views
    private TextView proSettingsBadge;
    private TextView proSettingsDetail;
    private Button proUnlockBtn;
    private Switch autoShieldSwitch;
    private boolean ignoreAutoShield = false;
    private TextView gameStatusPill;
    private TextView gboxStatusPill;
    private Switch gboxSwitch;
    private boolean ignoreGboxSwitch = false;
    private TextView privateDnsStatusPill;
    private final TextView[] dnsOptionPills = new TextView[5];
    private TextView dnsBenchResult;
    private TextView gpDeviceText;
    private TextView gpTesterText;
    private TextView gpA11yPill;
    private TextView gpOverlayPill;
    private TextView gpImePill;
    private TextView gpShizukuPill;
    private TextView gpGrabPill;
    private Switch gpMapperSwitch;
    private Switch gpShizukuSwitch;
    private Switch gpHideSwitch;
    private final TextView[] gpSteerModePills = new TextView[3];
    private TextView gpSteerModeHint;
    private boolean ignoreGpSwitches = false;
    private LinearLayout gpMappingsContainer;
    private TextView updateStatusPill;
    private TextView updateVersionMain;
    private TextView updateVersionOld;
    private LinearLayout updateChangelogBox;
    private TextView updateChangelogBody;
    private Button checkUpdateBtn;
    private String lastAlertedUpdateTag = "";
    private static final String[] DNS_MODES = {"best", "auto", "cloudflare", "google", "adguard"};
    private static final String[] DNS_LABELS = {
            "⚡ Auto-Best (ເລືອກ Ping ໄວສຸດ)",
            "Auto (ເຄືອຂ່າຍ + 1.1.1.1)",
            "Cloudflare (1.1.1.1)",
            "Google (8.8.8.8)",
            "AdGuard DNS (94.140.14.14)"
    };

    private boolean ignoreToggle = false;
    private boolean lastActiveState = false;
    private boolean pendingGameLaunch = false;
    private String lastLogSignature = "";
    private String lastTopSignature = "";
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable refresher = new Runnable() {
        public void run() {
            updateUi();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GitHubUpdater.cleanupStaleApk(this);
        Blocklist.load(this);
        GamepadEngine.init(this);

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{UiTheme.BG_TOP, UiTheme.BG_BASE}));

        final LinearLayout headerWrap = new LinearLayout(this);
        headerWrap.setOrientation(LinearLayout.VERTICAL);
        final int hPad = UiTheme.dp(this, 18);
        headerWrap.setPadding(hPad, UiTheme.dp(this, 14), hPad, UiTheme.dp(this, 10));
        headerWrap.addView(buildHeader());

        FrameLayout contentFrame = new FrameLayout(this);
        contentFrame.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        pages = new ScrollView[]{
                wrapPage(buildDashboardPage()),
                wrapPage(buildAdsPage()),
                wrapPage(buildGamepadPage()),
                wrapPage(buildSettingsPage())
        };
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            contentFrame.addView(pages[i]);
        }

        navBar = new NavBarView(
                this,
                new int[]{
                        R.drawable.ic_nav_dashboard,
                        R.drawable.ic_nav_ads,
                        R.drawable.ic_nav_gamepad,
                        R.drawable.ic_nav_settings
                },
                new String[]{"Dashboard", "Ads", "Gamepad", "Settings"}
        );
        navBar.setOnTabSelectedListener(this::switchTab);

        final LinearLayout navWrap = new LinearLayout(this);
        navWrap.setOrientation(LinearLayout.VERTICAL);
        navWrap.setBackgroundColor(UiTheme.SURFACE);
        navWrap.addView(UiKit.divider(this));
        navWrap.addView(navBar);

        shell.addView(headerWrap);
        shell.addView(contentFrame);
        shell.addView(navWrap);

        shell.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            int left = insets.getSystemWindowInsetLeft();
            int right = insets.getSystemWindowInsetRight();
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                top = sys.top;
                bottom = sys.bottom;
                left = sys.left;
                right = sys.right;
            }
            headerWrap.setPadding(hPad + left, top + UiTheme.dp(this, 12),
                    hPad + right, UiTheme.dp(this, 10));
            navWrap.setPadding(left, 0, right, bottom);
            return insets;
        });

        setContentView(shell);
        configureSystemBars();
        switchTab(0);

        if (getIntent() != null && getIntent().getBooleanExtra("request_vpn", false)) {
            requestVpnAndStart();
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 44);
            } catch (Throwable ignored) {}
        }
        maybeShowOnboarding();
    }

    private ScrollView wrapPage(View child) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(child);
        return sv;
    }

    private void switchTab(int index) {
        for (int i = 0; i < pages.length; i++) {
            if (i == index) {
                pages[i].setVisibility(View.VISIBLE);
                pages[i].setAlpha(0f);
                pages[i].animate().alpha(1f).setDuration(180).start();
            } else {
                pages[i].setVisibility(View.GONE);
            }
        }
        String[] titles = {
                "Truckers of Europe 3 Kang • Dashboard",
                "Truckers of Europe 3 Kang • Ads",
                "Truckers of Europe 3 Kang • Gamepad",
                "Truckers of Europe 3 Kang • Settings"
        };
        if (headerSub != null) headerSub.setText(titles[index]);
        updateUi();
    }

    private void configureSystemBars() {
        try {
            Window w = getWindow();
            if (w == null) return;
            w.setStatusBarColor(UiTheme.BG_TOP);
            w.setNavigationBarColor(UiTheme.SURFACE);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    c.setSystemBarsAppearance(0,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
        } catch (Throwable ignored) {}
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView logoBadge = new ImageView(this);
        logoBadge.setImageResource(R.drawable.toe3k_logo);
        int logoSize = UiTheme.dp(this, 42);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(logoSize, logoSize);
        llp.rightMargin = UiTheme.dp(this, 10);
        header.addView(logoBadge, llp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView appName = UiKit.text(this, "TOE3K", 23f, UiTheme.TEXT_PRIMARY, true);
        titleRow.addView(appName);

        headerProBadge = UiKit.pill(this, "v3.1", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = UiTheme.dp(this, 8);
        headerProBadge.setOnClickListener(v -> showProSheet());
        titleRow.addView(headerProBadge, vlp);

        headerSub = UiKit.text(this, "Truckers of Europe 3 Kang • Dashboard",
                12.5f, UiTheme.TEXT_SECONDARY, false);
        headerSub.setPadding(0, UiTheme.dp(this, 3), 0, 0);
        headerSub.setSingleLine(true);
        headerSub.setEllipsize(TextUtils.TruncateAt.END);

        titleCol.addView(titleRow);
        titleCol.addView(headerSub);

        TextView helpBtn = UiKit.pill(this, "? ວິທີໃຊ້", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY);
        helpBtn.setOnClickListener(v -> showHelpSheet());

        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(helpBtn);
        return header;
    }

    // =========================================================================
    // TAB 1: DASHBOARD
    // =========================================================================

    private View buildDashboardPage() {
        LinearLayout col = pageContainer();
        col.addView(buildHeroCard());
        col.addView(buildPrivateDnsCard());
        col.addView(space(14));
        col.addView(buildStatsRow());
        col.addView(buildProMetricsRow());
        col.addView(buildProCountdownBanner());
        col.addView(buildUpdateBannerCard());
        col.addView(buildProTeaserCard());
        col.addView(buildLastBlockedBanner());
        col.addView(space(14));
        col.addView(buildActionsCard());
        return col;
    }

    private View buildHeroCard() {
        heroCard = UiKit.card(this, 14);
        heroCard.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout topChips = new LinearLayout(this);
        topChips.setOrientation(LinearLayout.HORIZONTAL);
        topChips.setGravity(Gravity.CENTER_VERTICAL);
        topChips.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        heroStatusBadge = UiKit.pill(this, "○ ປິດຢູ່", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        mpStatusPill = UiKit.pill(this, "MP ✓", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        LinearLayout.LayoutParams mplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mplp.leftMargin = UiTheme.dp(this, 6);
        pingPill = UiKit.pill(this, "Split-DNS VPN", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);

        topChips.addView(heroStatusBadge);
        topChips.addView(mpStatusPill, mplp);
        topChips.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        topChips.addView(pingPill);
        heroCard.addView(topChips);

        shieldView = new ShieldHeroView(this);
        shieldView.setLogoRes(R.drawable.toe3k_logo);
        int shieldSize = UiTheme.dp(this, 106);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(shieldSize, shieldSize);
        slp.topMargin = UiTheme.dp(this, 4);
        slp.bottomMargin = UiTheme.dp(this, 2);
        shieldView.setOnClickListener(v -> toggle.performClick());
        heroCard.addView(shieldView, slp);

        heroStatusTitle = UiKit.text(this, "ການບລັອກໂຄສະນາປິດຢູ່", 17.5f, UiTheme.TEXT_PRIMARY, true);
        heroStatusTitle.setGravity(Gravity.CENTER);
        heroCard.addView(heroStatusTitle);

        TextView targetNote = UiKit.text(this, "ສະເພາະເກມ • ບໍ່ກະທົບຄວາມໄວແອັບອື່ນ",
                12f, UiTheme.TEXT_SECONDARY, false);
        targetNote.setPadding(0, UiTheme.dp(this, 2), 0, UiTheme.dp(this, 10));
        heroCard.addView(targetNote);

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.setBackground(UiKit.roundedRect(this, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 14));
        switchRow.setPadding(UiTheme.dp(this, 14), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));

        TextView switchLabel = UiKit.text(this, "ເປີດການບລັອກໂຄສະນາ", 15.5f, UiTheme.TEXT_PRIMARY, true);
        toggle = new Switch(this);
        UiKit.styleSwitch(this, toggle);

        switchRow.addView(switchLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchRow.addView(toggle);
        switchRow.setOnClickListener(v -> toggle.performClick());

        heroCard.addView(switchRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (ignoreToggle) return;
            if (isChecked) requestVpnAndStart();
            else stopBlocking();
        });

        applyHeroTheme(false);
        return heroCard;
    }

    private View buildPrivateDnsCard() {
        privateDnsCard = UiKit.card(this, 16);
        privateDnsCard.setBackground(UiKit.roundedRect(this, UiTheme.AMBER_DIM, UiTheme.AMBER, 1f, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiTheme.dp(this, 14);
        privateDnsCard.setLayoutParams(lp);

        privateDnsCard.addView(UiKit.text(this, "⚠ ພົບ Private DNS ຂັດຂວາງອອນລາຍ", 15f, UiTheme.AMBER, true));

        privateDnsBody = UiKit.text(this, "", 13f, UiTheme.TEXT_PRIMARY, false);
        privateDnsBody.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 12));
        privateDnsBody.setLineSpacing(UiTheme.dp(this, 3), 1f);
        privateDnsCard.addView(privateDnsBody);

        Button settingsBtn = UiKit.actionButton(this, "ເປີດຕັ້ງຄ່າ Private DNS (ປິດ ຫຼື ອັດຕະໂນມັດ)",
                UiTheme.AMBER, UiTheme.BG_BASE, 0);
        settingsBtn.setOnClickListener(v -> openNetworkSettings());
        privateDnsCard.addView(settingsBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        privateDnsCard.setVisibility(View.GONE);
        return privateDnsCard;
    }

    private View buildStatsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        blockedValue = new TextView(this);
        blockedValue.setText("0");
        LinearLayout leftTile = UiKit.metricTile(this, "ບລັອກຮອບນີ້", blockedValue, UiTheme.EMERALD_LIGHT);

        totalValue = new TextView(this);
        totalValue.setText("0");
        LinearLayout rightTile = UiKit.metricTile(this, "DNS ຮອບນີ້", totalValue, UiTheme.TEXT_PRIMARY);

        LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpLeft.rightMargin = UiTheme.dp(this, 6);
        LinearLayout.LayoutParams lpRight = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpRight.leftMargin = UiTheme.dp(this, 6);

        row.addView(leftTile, lpLeft);
        row.addView(rightTile, lpRight);
        return row;
    }

    private View buildProMetricsRow() {
        proMetricsRow = new LinearLayout(this);
        proMetricsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = UiTheme.dp(this, 10);
        proMetricsRow.setLayoutParams(rowLp);

        lifetimeValue = new TextView(this);
        lifetimeValue.setText("0");
        LinearLayout leftTile = UiKit.metricTile(this, "★ ບລັອກສະສົມ (PRO)", lifetimeValue, UiTheme.GOLD);

        blockRateValue = new TextView(this);
        blockRateValue.setText("0%");
        LinearLayout rightTile = UiKit.metricTile(this, "★ ອັດຕາບລັອກ", blockRateValue, UiTheme.BLUE_LIGHT);

        LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpLeft.rightMargin = UiTheme.dp(this, 6);
        LinearLayout.LayoutParams lpRight = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpRight.leftMargin = UiTheme.dp(this, 6);

        proMetricsRow.addView(leftTile, lpLeft);
        proMetricsRow.addView(rightTile, lpRight);
        return proMetricsRow;
    }

    private View buildProCountdownBanner() {
        proCountdownBanner = UiKit.text(this, "", 12f, UiTheme.GOLD, true);
        proCountdownBanner.setGravity(Gravity.CENTER);
        proCountdownBanner.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 9),
                UiTheme.dp(this, 12), UiTheme.dp(this, 9));
        proCountdownBanner.setBackground(UiKit.roundedRect(this,
                UiTheme.GOLD_DIM, UiTheme.adjustAlpha(UiTheme.GOLD, 0.35f), 1f, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiTheme.dp(this, 10);
        proCountdownBanner.setLayoutParams(lp);
        proCountdownBanner.setVisibility(View.GONE);
        proCountdownBanner.setOnClickListener(v -> showProSheet());
        return proCountdownBanner;
    }

    private View buildUpdateBannerCard() {
        updateBannerCard = UiKit.card(this, 14);
        updateBannerCard.setOrientation(LinearLayout.HORIZONTAL);
        updateBannerCard.setGravity(Gravity.CENTER_VERTICAL);
        updateBannerCard.setBackground(UiKit.rippleSurface(this, UiTheme.EMERALD_DIM,
                UiTheme.adjustAlpha(UiTheme.EMERALD, 0.2f), UiTheme.EMERALD, 1f, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiTheme.dp(this, 10);
        updateBannerCard.setLayoutParams(lp);
        updateBannerCard.setVisibility(View.GONE);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        updateBannerTitle = UiKit.text(this, "⬆️ ມີເວີຊັນໃໝ່!", 17f, UiTheme.EMERALD_LIGHT, true);
        updateBannerSub = UiKit.text(this, "ແຕະເພື່ອດາວໂຫຼດ ແລະ ອັບເດດທັນທີ", 12f, UiTheme.TEXT_PRIMARY, false);
        updateBannerSub.setPadding(0, UiTheme.dp(this, 3), 0, 0);
        textCol.addView(updateBannerTitle);
        textCol.addView(updateBannerSub);

        updateBannerPill = UiKit.pill(this, "ອັບເດດ", UiTheme.EMERALD, UiTheme.BG_BASE);
        updateBannerCard.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        updateBannerCard.addView(updateBannerPill);
        updateBannerCard.setOnClickListener(v -> onUpdateActionClicked());
        return updateBannerCard;
    }

    private View buildProTeaserCard() {
        proTeaserCard = UiKit.card(this, 14);
        proTeaserCard.setOrientation(LinearLayout.HORIZONTAL);
        proTeaserCard.setGravity(Gravity.CENTER_VERTICAL);
        proTeaserCard.setBackground(UiKit.rippleSurface(this, UiTheme.GOLD_DIM,
                UiTheme.adjustAlpha(UiTheme.GOLD, 0.2f), UiTheme.GOLD, 1f, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiTheme.dp(this, 10);
        proTeaserCard.setLayoutParams(lp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(UiKit.text(this, "★ ເປີດໃຊ້ງານ TOE3K PRO ດ້ວຍ License Key", 14f, UiTheme.GOLD, true));
        TextView sub = UiKit.text(this, "Auto-Shield, Whitelist, ສະຖິຕິສະສົມ, ວັດ Ping & ປຸ່ມລັດ",
                11.5f, UiTheme.TEXT_PRIMARY, false);
        sub.setPadding(0, UiTheme.dp(this, 2), 0, 0);
        textCol.addView(sub);

        TextView pill = UiKit.pill(this, "ໃສ່ Key", UiTheme.GOLD, UiTheme.BG_BASE);
        proTeaserCard.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        proTeaserCard.addView(pill);
        proTeaserCard.setOnClickListener(v -> showProSheet());
        return proTeaserCard;
    }

    private View buildLastBlockedBanner() {
        lastBlockedBanner = UiKit.text(this, "", 12.5f, UiTheme.EMERALD_LIGHT, false);
        lastBlockedBanner.setBackground(UiKit.roundedRect(this, UiTheme.EMERALD_DIM, UiTheme.BORDER_ACTIVE, 1f, 12));
        lastBlockedBanner.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 8), UiTheme.dp(this, 12), UiTheme.dp(this, 8));
        lastBlockedBanner.setSingleLine(true);
        lastBlockedBanner.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiTheme.dp(this, 10);
        lastBlockedBanner.setLayoutParams(lp);
        lastBlockedBanner.setVisibility(View.GONE);
        return lastBlockedBanner;
    }

    private View buildActionsCard() {
        LinearLayout card = UiKit.card(this, 16);

        TextView label = UiKit.sectionLabel(this, "ການຄວບຄຸມດ່ວນ");
        label.setPadding(0, 0, 0, UiTheme.dp(this, 12));
        card.addView(label);

        gameBtn = UiKit.actionButton(this, "▶  ເປີດເກມ Truckers of Europe 3",
                UiTheme.BLUE, UiTheme.TEXT_PRIMARY, 0);
        gameBtn.setOnClickListener(v -> onGameLaunchClicked());
        card.addView(gameBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Button testBtn = UiKit.actionButton(this, "ທົດສອບການບລັອກ & ວັດ Ping",
                UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = UiTheme.dp(this, 10);
        card.addView(testBtn, tlp);

        testResultBox = new LinearLayout(this);
        testResultBox.setOrientation(LinearLayout.HORIZONTAL);
        testResultBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = UiTheme.dp(this, 10);
        testResultBox.setLayoutParams(rlp);
        testResultBox.setVisibility(View.GONE);

        testAdPill = UiKit.pill(this, "ໂຄສະນາ: -", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        testNetPill = UiKit.pill(this, "ອິນເຕີເນັດ: -", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);

        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = UiTheme.dp(this, 6);
        testAdPill.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2.leftMargin = UiTheme.dp(this, 6);
        testNetPill.setGravity(Gravity.CENTER);

        testResultBox.addView(testAdPill, p1);
        testResultBox.addView(testNetPill, p2);
        card.addView(testResultBox);

        testBtn.setOnClickListener(v -> runTest(testBtn));
        return card;
    }

    // =========================================================================
    // TAB 2: ADS
    // =========================================================================

    private View buildAdsPage() {
        LinearLayout col = pageContainer();
        col.addView(buildAdsSummaryCard());
        col.addView(space(14));
        col.addView(buildCategoryCard());
        col.addView(space(14));
        col.addView(buildTopBlockedCard());
        col.addView(space(14));
        col.addView(buildCustomDomainsCard());
        col.addView(space(14));
        col.addView(buildLogCard());
        return col;
    }

    private View buildAdsSummaryCard() {
        LinearLayout card = UiKit.card(this, 16);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(UiKit.rippleSurface(this, UiTheme.SURFACE,
                UiTheme.adjustAlpha(UiTheme.BLUE_LIGHT, 0.12f), UiTheme.BORDER, 1f, 18));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(UiKit.text(this, "ຖານຂໍ້ມູນໂດເມນໂຄສະນາ", 15.5f, UiTheme.TEXT_PRIMARY, true));
        TextView sub = UiKit.text(this, "Supersonic, ironSource, Unity Ads, AdMob, AppLovin…",
                12f, UiTheme.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, UiTheme.dp(this, 3), 0, 0);
        textCol.addView(sub);

        adsCountPill = UiKit.pill(this, Blocklist.count() + " ໂດເມນ",
                UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);

        card.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = UiTheme.dp(this, 10);
        card.addView(adsCountPill, clp);

        card.setOnClickListener(v -> showBlocklistSheet());
        return card;
    }

    private View buildCategoryCard() {
        LinearLayout card = UiKit.card(this, 16);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        top.addView(UiKit.sectionLabel(this, "ໝວດໝູ່ການບລັອກ (PRO)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(UiKit.pill(this, "PRO", UiTheme.GOLD_DIM, UiTheme.GOLD));
        card.addView(top);

        String[] names = {
                "ໂຄສະນາວິດີໂອ (Rewarded/Video)",
                "ແບນເນີ & Ad Exchanges",
                "ຕົວຕິດຕາມ & Analytics"
        };
        String[] counts = {
                Blocklist.VIDEO_DOMAINS.length + " ໂດເມນ",
                Blocklist.BANNER_DOMAINS.length + " ໂດເມນ",
                Blocklist.TRACKER_DOMAINS.length + " ໂດເມນ"
        };

        for (int i = 0; i < 3; i++) {
            final int idx = i;
            if (i > 0) card.addView(UiKit.divider(this));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, UiTheme.dp(this, 8), 0, UiTheme.dp(this, 8));

            LinearLayout lcol = new LinearLayout(this);
            lcol.setOrientation(LinearLayout.VERTICAL);
            lcol.addView(UiKit.text(this, names[i], 13.5f, UiTheme.TEXT_PRIMARY, true));
            lcol.addView(UiKit.text(this, counts[i], 11.5f, UiTheme.TEXT_SECONDARY, false));

            Switch sw = new Switch(this);
            UiKit.styleSwitch(this, sw);
            catSwitches[i] = sw;

            sw.setOnCheckedChangeListener((b, checked) -> {
                if (ignoreCatSwitches) return;
                if (!ProConfig.isPro(this)) {
                    ignoreCatSwitches = true;
                    sw.setChecked(!checked);
                    ignoreCatSwitches = false;
                    showProSheet();
                    return;
                }
                ProConfig.setCategory(this, idx, checked);
                refreshVpnRules();
            });

            row.addView(lcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(sw);
            card.addView(row);
        }
        syncCategorySwitches();
        return card;
    }

    private void syncCategorySwitches() {
        ignoreCatSwitches = true;
        catSwitches[0].setChecked(ProConfig.isCatVideo());
        catSwitches[1].setChecked(ProConfig.isCatBanner());
        catSwitches[2].setChecked(ProConfig.isCatTracker());
        ignoreCatSwitches = false;
    }

    private View buildTopBlockedCard() {
        topBlockedCard = UiKit.card(this, 16);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        top.addView(UiKit.sectionLabel(this, "ອັນດັບໂຄສະນາທີ່ບລັອກຫຼາຍສຸດ (PRO)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(UiKit.pill(this, "TOP 5", UiTheme.GOLD_DIM, UiTheme.GOLD));
        topBlockedCard.addView(top);
        topBlockedCard.addView(UiKit.divider(this));

        topBlockedEmpty = UiKit.text(this, "ຍັງບໍ່ມີຂໍ້ມູນສະສົມ — ເປີດ VPN ແລະ ທົດສອບ ຫຼື ເຂົ້າເກມ.",
                12f, UiTheme.TEXT_MUTED, false);
        topBlockedEmpty.setPadding(0, UiTheme.dp(this, 10), 0, 0);
        topBlockedCard.addView(topBlockedEmpty);

        topBlockedContainer = new LinearLayout(this);
        topBlockedContainer.setOrientation(LinearLayout.VERTICAL);
        topBlockedContainer.setPadding(0, UiTheme.dp(this, 6), 0, 0);
        topBlockedCard.addView(topBlockedContainer);
        return topBlockedCard;
    }

    private View buildCustomDomainsCard() {
        LinearLayout card = UiKit.card(this, 16);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, UiTheme.dp(this, 10));
        top.addView(UiKit.sectionLabel(this, "ກົດຂັ້ນສູງ (WILDCARD & WHITELIST)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(UiKit.pill(this, "PRO", UiTheme.GOLD_DIM, UiTheme.GOLD));
        card.addView(top);

        // Mode switcher: Block vs Whitelist
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.bottomMargin = UiTheme.dp(this, 10);

        modeBlockPill = UiKit.pill(this, "ບລັອກເອງ (Block)", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        modeBlockPill.setGravity(Gravity.CENTER);
        modeAllowPill = UiKit.pill(this, "ຍົກເວັ້ນ (Whitelist)", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        modeAllowPill.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = UiTheme.dp(this, 6);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2.leftMargin = UiTheme.dp(this, 6);

        modeBlockPill.setOnClickListener(v -> {
            ruleModeWhitelist = false;
            refreshRuleModePills();
            refreshCustomDomains();
        });
        modeAllowPill.setOnClickListener(v -> {
            if (!ProConfig.isPro(this)) {
                showProSheet();
                return;
            }
            ruleModeWhitelist = true;
            refreshRuleModePills();
            refreshCustomDomains();
        });

        modeRow.addView(modeBlockPill, p1);
        modeRow.addView(modeAllowPill, p2);
        card.addView(modeRow, mlp);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        customInput = UiKit.inputField(this, "ຕົວຢ່າງ: *.ads.* ຫຼື ads.example.com");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = UiTheme.dp(this, 8);
        inputRow.addView(customInput, ilp);

        Button addBtn = UiKit.actionButton(this, "+ ເພີ່ມ", UiTheme.EMERALD, UiTheme.BG_BASE, 0);
        addBtn.setMinimumHeight(UiTheme.dp(this, 42));
        addBtn.setOnClickListener(v -> {
            String raw = customInput.getText() == null ? "" : customInput.getText().toString();
            if ((raw.contains("*") || ruleModeWhitelist) && !ProConfig.isPro(this)) {
                showProSheet();
                return;
            }
            boolean ok = ruleModeWhitelist
                    ? Blocklist.addWhitelistDomain(this, raw)
                    : Blocklist.addCustomDomain(this, raw);
            if (ok) {
                customInput.setText("");
                refreshCustomDomains();
                refreshVpnRules();
                updateUi();
                Toast.makeText(this, ruleModeWhitelist ? "ເພີ່ມ Whitelist ແລ້ວ" : "ເພີ່ມໂດເມນບລັອກແລ້ວ",
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "ກະລຸນາໃສ່ໂດເມນທີ່ຖືກຕ້ອງ ຫຼື ມີຢູ່ແລ້ວ", Toast.LENGTH_SHORT).show();
            }
        });
        inputRow.addView(addBtn);
        card.addView(inputRow);

        customEmpty = UiKit.text(this, "ຍັງບໍ່ມີລາຍການ — ກົດທີ່ລາຍການໃນບັນທຶກ DNS ດ້ານລຸ່ມເພື່ອເພີ່ມໄດ້.",
                12f, UiTheme.TEXT_MUTED, false);
        customEmpty.setPadding(0, UiTheme.dp(this, 12), 0, 0);
        card.addView(customEmpty);

        customListContainer = new LinearLayout(this);
        customListContainer.setOrientation(LinearLayout.VERTICAL);
        customListContainer.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        card.addView(customListContainer);

        // Export / Import row (PRO)
        LinearLayout ioRow = new LinearLayout(this);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams iolp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iolp.topMargin = UiTheme.dp(this, 12);

        Button exportBtn = UiKit.actionButton(this, "Export JSON", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        exportBtn.setMinimumHeight(UiTheme.dp(this, 40));
        exportBtn.setTextSize(13f);
        exportBtn.setOnClickListener(v -> exportRules());

        Button importBtn = UiKit.actionButton(this, "Import JSON", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        importBtn.setMinimumHeight(UiTheme.dp(this, 40));
        importBtn.setTextSize(13f);
        importBtn.setOnClickListener(v -> showImportDialog());

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = UiTheme.dp(this, 6);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = UiTheme.dp(this, 6);
        ioRow.addView(exportBtn, b1);
        ioRow.addView(importBtn, b2);
        card.addView(ioRow, iolp);

        refreshRuleModePills();
        refreshCustomDomains();
        return card;
    }

    private void refreshRuleModePills() {
        if (ruleModeWhitelist) {
            stylePill(modeBlockPill, "ບລັອກເອງ (Block)", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            stylePill(modeAllowPill, "✓ ຍົກເວັ້ນ (Whitelist)", UiTheme.GOLD_DIM, UiTheme.GOLD);
        } else {
            stylePill(modeBlockPill, "✓ ບລັອກເອງ (Block)", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            stylePill(modeAllowPill, "ຍົກເວັ້ນ (Whitelist)", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        }
    }

    private void refreshCustomDomains() {
        List<String> list = ruleModeWhitelist
                ? Blocklist.getWhitelistDomains(this)
                : Blocklist.getCustomDomains(this);
        customListContainer.removeAllViews();
        if (list.isEmpty()) {
            customEmpty.setVisibility(View.VISIBLE);
        } else {
            customEmpty.setVisibility(View.GONE);
            for (final String domain : list) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6));

                TextView name = UiKit.text(this, domain, 13.5f, UiTheme.TEXT_PRIMARY, false);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);

                TextView del = UiKit.pill(this, "ລຶບ", UiTheme.RED_DIM, UiTheme.RED);
                del.setOnClickListener(v -> {
                    if (ruleModeWhitelist) Blocklist.removeWhitelistDomain(this, domain);
                    else Blocklist.removeCustomDomain(this, domain);
                    refreshCustomDomains();
                    refreshVpnRules();
                    updateUi();
                });

                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(del);
                customListContainer.addView(row);
            }
        }
        if (adsCountPill != null) {
            adsCountPill.setText(Blocklist.count() + " ໂດເມນ");
        }
        updateGamepadUi();
    }

    private View buildLogCard() {
        LinearLayout card = UiKit.card(this, 16);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, UiTheme.dp(this, 10));

        TextView label = UiKit.sectionLabel(this, "ກິດຈະກຳ DNS ລ່າສຸດ");
        TextView clearBtn = UiKit.pill(this, "ລ້າງ", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        clearBtn.setOnClickListener(v -> {
            AdBlockVpnService.clearRecent();
            lastLogSignature = "";
            updateUi();
        });

        top.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(clearBtn);
        card.addView(top);

        EditText searchEt = UiKit.inputField(this, "🔍 ຄົ້ນຫາໂດເມນໃນບັນທຶກ...");
        searchEt.setTextSize(13f);
        searchEt.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                logSearchQuery = s == null ? "" : s.toString().trim().toLowerCase(java.util.Locale.US);
                lastLogSignature = "";
                updateUi();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = UiTheme.dp(this, 8);
        card.addView(searchEt, slp);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = UiTheme.dp(this, 10);
        String[] filterLabels = {"ທັງໝົດ", "ຖືກບລັອກ", "ຜ່ານແລ້ວ"};
        for (int i = 0; i < 3; i++) {
            final int fIdx = i;
            TextView pill = UiKit.pill(this, filterLabels[i], UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            pill.setOnClickListener(v -> {
                logFilterMode = fIdx;
                refreshLogFilterPills();
                lastLogSignature = "";
                updateUi();
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) plp.leftMargin = UiTheme.dp(this, 6);
            logFilterPills[i] = pill;
            filterRow.addView(pill, plp);
        }
        refreshLogFilterPills();
        card.addView(filterRow, flp);

        card.addView(UiKit.divider(this));

        logEmpty = UiKit.text(this, "ຍັງບໍ່ມີການເຊື່ອມຕໍ່ DNS — ເປີດສະວິດແລ້ວກົດທົດສອບ ຫຼື ເຂົ້າເກມ.",
                12.5f, UiTheme.TEXT_MUTED, false);
        logEmpty.setPadding(0, UiTheme.dp(this, 12), 0, UiTheme.dp(this, 4));
        card.addView(logEmpty);

        logContainer = new LinearLayout(this);
        logContainer.setOrientation(LinearLayout.VERTICAL);
        logContainer.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        card.addView(logContainer);

        return card;
    }

    // =========================================================================
    // TAB 3: GAMEPAD (FULL: IME + SHIZUKU ANALOG + OVERLAY)
    // =========================================================================

    private View buildGamepadPage() {
        LinearLayout col = pageContainer();

        // 1. Controller & Live Tester card
        LinearLayout devCard = UiKit.card(this, 16);
        devCard.setBackground(UiKit.gradientCard(this,
                Color.parseColor("#0D2142"), UiTheme.SURFACE, UiTheme.BORDER_ACTIVE, 20));
        devCard.addView(UiKit.sectionLabel(this, "ຈອຍເກມທີ່ເຊື່ອມຕໍ່ (BLUETOOTH / USB)"));

        gpDeviceText = UiKit.text(this, "ກຳລັງກວດຫາຈອຍເກມ...", 14.5f, UiTheme.TEXT_PRIMARY, true);
        gpDeviceText.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 10));
        devCard.addView(gpDeviceText);

        LinearLayout testerBox = new LinearLayout(this);
        testerBox.setOrientation(LinearLayout.VERTICAL);
        testerBox.setBackground(UiKit.roundedRect(this, UiTheme.BG_BASE, UiTheme.BORDER, 1f, 12));
        testerBox.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));
        testerBox.addView(UiKit.text(this, "🎮 ທົດສອບປຸ່ມ & Analog Stick (ກົດຈອຍຕອນນີ້ໄດ້ເລີຍ)",
                11.5f, UiTheme.EMERALD_LIGHT, true));
        gpTesterText = UiKit.text(this, "ປຸ່ມ: -  •  LS: (0.00, 0.00)  •  RS: (0.00, 0.00)",
                12.5f, UiTheme.TEXT_SECONDARY, false);
        gpTesterText.setFontFeatureSettings("tnum");
        gpTesterText.setPadding(0, UiTheme.dp(this, 4), 0, 0);
        testerBox.addView(gpTesterText);
        devCard.addView(testerBox);
        col.addView(devCard);
        col.addView(space(14));

        // 2. Permissions & Services card
        LinearLayout permCard = UiKit.card(this, 16);
        TextView pLabel = UiKit.sectionLabel(this, "ການຕັ້ງຄ່າລະບົບ GAMEPAD (FULL MODE)");
        pLabel.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        permCard.addView(pLabel);

        gpA11yPill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout rA11y = UiKit.settingRow(this, "1. Accessibility (ສຳຜັດໜ້າຈໍ)",
                "ແຕະເພື່ອເປີດ TOE3K Gamepad", gpA11yPill);
        rA11y.setOnClickListener(v -> openAccessibilitySettings());
        permCard.addView(rA11y);

        gpOverlayPill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout rOv = UiKit.settingRow(this, "2. ສະແດງທັບແອັບອື່ນ (Overlay)",
                "ສຳລັບລາກວາງຈຸດປຸ່ມເທິງໜ້າຈໍເກມ", gpOverlayPill);
        rOv.setOnClickListener(v -> openOverlaySettings());
        permCard.addView(rOv);

        gpImePill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout rIme = UiKit.settingRow(this, "3. TOE3K Gamepad IME",
                "ເປີດ ແລະ ເລືອກເປັນຄີບອດຕອນຫຼິ້ນ", gpImePill);
        rIme.setOnClickListener(v -> openImeChooser());
        permCard.addView(rIme);

        gpShizukuPill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout rShi = UiKit.settingRow(this, "4. Shizuku (Analog 360° Full)",
                "ອ່ານຄ່າ Joystick ໂດຍກົງແບບບໍ່ຕ້ອງ Root", gpShizukuPill);
        rShi.setOnClickListener(v -> onShizukuRowClicked());
        permCard.addView(rShi);

        gpGrabPill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout rGrab = UiKit.settingRow(this, "5. ເຊື່ອງຈອຍຈາກເກມ (Exclusive Grab)",
                "ລັອກຈອຍໃຫ້ຜ່ານ TOE3K 100% ບໍ່ຕີກັບເກມ (ຕ້ອງການ Root)", gpGrabPill);
        rGrab.setOnClickListener(v -> {
            syncGamepadStream();
            handler.postDelayed(this::updateGamepadUi, 600);
        });
        permCard.addView(rGrab);

        col.addView(permCard);
        col.addView(space(14));

        // 3. Controls & Overlay card
        LinearLayout ctrlCard = UiKit.card(this, 16);
        ctrlCard.addView(UiKit.sectionLabel(this, "ຄວບຄຸມ & ຈັດວາງປຸ່ມ TRUCKERS OF EUROPE 3"));

        LinearLayout mapRow = new LinearLayout(this);
        mapRow.setOrientation(LinearLayout.HORIZONTAL);
        mapRow.setGravity(Gravity.CENTER_VERTICAL);
        mapRow.setPadding(0, UiTheme.dp(this, 10), 0, UiTheme.dp(this, 6));
        LinearLayout mcol = new LinearLayout(this);
        mcol.setOrientation(LinearLayout.VERTICAL);
        mcol.addView(UiKit.text(this, "ເປີດໃຊ້ງານ Gamepad Mapper", 14.5f, UiTheme.TEXT_PRIMARY, true));
        mcol.addView(UiKit.text(this, "ແປງປຸ່ມຈອຍ + Analog ເປັນການສຳຜັດໜ້າຈໍ", 11.5f, UiTheme.TEXT_SECONDARY, false));
        gpMapperSwitch = new Switch(this);
        UiKit.styleSwitch(this, gpMapperSwitch);
        gpMapperSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (ignoreGpSwitches) return;
            GamepadConfig.setMapperEnabled(this, checked);
            syncGamepadStream();
            updateGamepadUi();
        });
        mapRow.addView(mcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mapRow.addView(gpMapperSwitch);
        ctrlCard.addView(mapRow);

        LinearLayout shiRow = new LinearLayout(this);
        shiRow.setOrientation(LinearLayout.HORIZONTAL);
        shiRow.setGravity(Gravity.CENTER_VERTICAL);
        shiRow.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 12));
        LinearLayout scol = new LinearLayout(this);
        scol.setOrientation(LinearLayout.VERTICAL);
        scol.addView(UiKit.text(this, "ໃຊ້ Shizuku Analog 360°", 14f, UiTheme.TEXT_PRIMARY, true));
        scol.addView(UiKit.text(this, "ລ້ຽວພວງມາໄລແບບ Smooth ດ້ວຍ Left Stick", 11.5f, UiTheme.TEXT_SECONDARY, false));
        gpShizukuSwitch = new Switch(this);
        UiKit.styleSwitch(this, gpShizukuSwitch);
        gpShizukuSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (ignoreGpSwitches) return;
            GamepadConfig.setShizukuAnalogEnabled(this, checked);
            syncGamepadStream();
            updateGamepadUi();
        });
        shiRow.addView(scol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        shiRow.addView(gpShizukuSwitch);
        ctrlCard.addView(shiRow);

        LinearLayout hideRow = new LinearLayout(this);
        hideRow.setOrientation(LinearLayout.HORIZONTAL);
        hideRow.setGravity(Gravity.CENTER_VERTICAL);
        hideRow.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 12));
        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        hcol.addView(UiKit.text(this, "ເຊື່ອງຈອຍຈາກເກມ (ບໍ່ໃຫ້ຕີກັນ)", 14f, UiTheme.TEXT_PRIMARY, true));
        hcol.addView(UiKit.text(this, "ລັອກ EVIOCGRAB ເພື່ອໃຫ້ເກມເບິ່ງບໍ່ເຫັນຈອຍເກມ", 11.5f, UiTheme.TEXT_SECONDARY, false));
        gpHideSwitch = new Switch(this);
        UiKit.styleSwitch(this, gpHideSwitch);
        gpHideSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (ignoreGpSwitches) return;
            GamepadConfig.setHideFromGame(this, checked);
            ShizukuBridge.stopAnalogStream();
            syncGamepadStream();
            handler.postDelayed(this::updateGamepadUi, 400);
        });
        hideRow.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hideRow.addView(gpHideSwitch);
        ctrlCard.addView(hideRow);

        TextView smLabel = UiKit.text(this, "ໂໝດພວງມາໄລ (Steering Mode)", 14f, UiTheme.TEXT_PRIMARY, true);
        smLabel.setPadding(0, UiTheme.dp(this, 4), 0, UiTheme.dp(this, 4));
        ctrlCard.addView(smLabel);
        gpSteerModeHint = UiKit.text(this, "", 11.5f, UiTheme.TEXT_SECONDARY, false);
        gpSteerModeHint.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        ctrlCard.addView(gpSteerModeHint);

        LinearLayout smRow = new LinearLayout(this);
        smRow.setOrientation(LinearLayout.HORIZONTAL);
        smRow.setPadding(0, 0, 0, UiTheme.dp(this, 14));
        String[] smNames = {"Hybrid ໃນເກມ ★", "ວົງມົນ 360° Touch", "ປຸ່ມ ◀ ▶"};
        for (int i = 0; i < 3; i++) {
            final int modeIdx = i;
            TextView pill = UiKit.pill(this, smNames[i], UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(UiTheme.dp(this, 8), UiTheme.dp(this, 8), UiTheme.dp(this, 8), UiTheme.dp(this, 8));
            pill.setOnClickListener(v -> {
                GamepadConfig.setSteerMode(this, modeIdx);
                GamepadEngine.releaseAllInputs();
                ShizukuBridge.stopAnalogStream();
                syncGamepadStream();
                updateGamepadUi();
                handler.postDelayed(this::updateGamepadUi, 500);
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) slp.leftMargin = UiTheme.dp(this, 6);
            gpSteerModePills[i] = pill;
            smRow.addView(pill, slp);
        }
        ctrlCard.addView(smRow);

        Button overlayBtn = UiKit.actionButton(this, "🎯  ເປີດໜ້າຈໍລອຍຈັດວາງປຸ່ມ (Overlay)",
                UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT, UiTheme.EMERALD);
        overlayBtn.setOnClickListener(v -> {
            if (!GamepadOverlay.canDraw(this)) {
                openOverlaySettings();
                Toast.makeText(this, "ກະລຸນາອະນຸຍາດ Display over other apps ກ່ອນ", Toast.LENGTH_LONG).show();
                return;
            }
            if (GamepadOverlay.isShowing()) {
                GamepadOverlay.hide();
            } else {
                GamepadOverlay.show(this, true);
                Toast.makeText(this, "ເປີດ Overlay ແລ້ວ — ເຂົ້າເກມແລ້ວລາກປຸ່ມໃຫ້ຕົງຈຸດ!", Toast.LENGTH_LONG).show();
            }
        });
        ctrlCard.addView(overlayBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button playGpBtn = UiKit.actionButton(this, "▶  ເປີດເກມພ້ອມ Gamepad",
                UiTheme.BLUE, UiTheme.TEXT_PRIMARY, 0);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = UiTheme.dp(this, 10);
        playGpBtn.setOnClickListener(v -> {
            GamepadConfig.setMapperEnabled(this, true);
            syncGamepadStream();
            if (GamepadOverlay.canDraw(this) && !GamepadOverlay.isShowing()) {
                GamepadOverlay.show(this, false);
            }
            onGameLaunchClicked();
        });
        ctrlCard.addView(playGpBtn, plp);

        Button resetPresetBtn = UiKit.actionButton(this, "↺  ຄືນຄ່າ Preset Truckers of Europe 3",
                UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = UiTheme.dp(this, 10);
        resetPresetBtn.setOnClickListener(v -> {
            GamepadConfig.resetToDefault(this);
            refreshGamepadMappingsList();
            if (GamepadOverlay.isShowing()) GamepadOverlay.show(this, true);
            Toast.makeText(this, "ຄືນຄ່າປຸ່ມສຳລັບ Truckers of Europe 3 ແລ້ວ ✓", Toast.LENGTH_SHORT).show();
        });
        ctrlCard.addView(resetPresetBtn, rlp);

        col.addView(ctrlCard);
        col.addView(space(14));

        // 4. Button Mapping List card
        LinearLayout listCard = UiKit.card(this, 16);
        TextView mTitle = UiKit.sectionLabel(this, "ລາຍການປຸ່ມທີ່ຕັ້ງຄ່າໄວ້");
        mTitle.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        listCard.addView(mTitle);

        gpMappingsContainer = new LinearLayout(this);
        gpMappingsContainer.setOrientation(LinearLayout.VERTICAL);
        listCard.addView(gpMappingsContainer);
        refreshGamepadMappingsList();
        col.addView(listCard);

        GamepadEngine.setTesterListener((btn, lx, ly, rx, ry) -> runOnUiThread(() -> {
            if (gpTesterText != null) {
                gpTesterText.setText(String.format(java.util.Locale.US,
                        "ປຸ່ມ: %s  •  LS: (%.2f, %.2f)  •  RS: (%.2f, %.2f)", btn, lx, ly, rx, ry));
            }
        }));

        return col;
    }

    private void refreshGamepadMappingsList() {
        if (gpMappingsContainer == null) return;
        gpMappingsContainer.removeAllViews();
        for (final GamepadConfig.ControlMapping m : GamepadConfig.getAll(this)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6));

            TextView badge = UiKit.pill(this, m.label,
                    m.type != GamepadConfig.TYPE_TAP_HOLD ? UiTheme.GOLD_DIM : UiTheme.EMERALD_DIM,
                    m.type != GamepadConfig.TYPE_TAP_HOLD ? UiTheme.GOLD : UiTheme.EMERALD_LIGHT);
            badge.setMinWidth(UiTheme.dp(this, 56));
            badge.setGravity(Gravity.CENTER);

            LinearLayout infoCol = new LinearLayout(this);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            infoCol.addView(UiKit.text(this, m.desc, 13f, UiTheme.TEXT_PRIMARY, true));
            infoCol.addView(UiKit.text(this, String.format(java.util.Locale.US,
                    "X: %.0f%%  Y: %.0f%%", m.xNorm * 100f, m.yNorm * 100f),
                    11f, UiTheme.TEXT_MUTED, false));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ilp.leftMargin = UiTheme.dp(this, 10);

            Switch sw = new Switch(this);
            UiKit.styleSwitch(this, sw);
            sw.setChecked(m.enabled);
            sw.setOnCheckedChangeListener((b, checked) -> {
                GamepadConfig.setMappingEnabled(this, m.id, checked);
                if (GamepadOverlay.isShowing()) GamepadOverlay.show(this, true);
            });

            row.addView(badge);
            row.addView(infoCol, ilp);
            row.addView(sw);
            gpMappingsContainer.addView(row);
        }
    }

    private void updateGamepadUi() {
        if (gpDeviceText == null) return;
        String foundName = null;
        try {
            int[] ids = android.view.InputDevice.getDeviceIds();
            for (int id : ids) {
                android.view.InputDevice dev = android.view.InputDevice.getDevice(id);
                if (dev == null || dev.isVirtual()) continue;
                String dname = dev.getName();
                if (dname != null && dname.startsWith("TOE3K")) continue;
                int src = dev.getSources();
                boolean hasJoy = (src & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK;
                boolean hasPad = (src & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD;
                if (hasJoy) {
                    foundName = dname;
                    break;
                }
                if (hasPad && foundName == null) {
                    foundName = dname;
                }
            }
        } catch (Throwable ignored) {}

        if (!ShizukuBridge.getActiveDeviceName().isEmpty()) {
            gpDeviceText.setText("✓ ເຊື່ອມຕໍ່ແລ້ວ: " + ShizukuBridge.getActiveDeviceName());
            gpDeviceText.setTextColor(UiTheme.EMERALD_LIGHT);
        } else if (foundName != null) {
            gpDeviceText.setText("✓ ເຊື່ອມຕໍ່ແລ້ວ: " + foundName);
            gpDeviceText.setTextColor(UiTheme.EMERALD_LIGHT);
        } else {
            gpDeviceText.setText("○ ຍັງບໍ່ພົບຈອຍເກມ — ກະລຸນາເຊື່ອມຕໍ່ Bluetooth ຫຼື USB");
            gpDeviceText.setTextColor(UiTheme.TEXT_SECONDARY);
        }

        boolean a11yOk = Toe3kGamepadService.isEnabledInSettings(this);
        stylePill(gpA11yPill, a11yOk ? "ເປີດແລ້ວ ✓" : "ຕັ້ງຄ່າ",
                a11yOk ? UiTheme.SUCCESS_DIM : UiTheme.AMBER_DIM,
                a11yOk ? UiTheme.SUCCESS : UiTheme.AMBER);

        boolean ovOk = GamepadOverlay.canDraw(this);
        stylePill(gpOverlayPill, ovOk ? "ອະນຸຍາດແລ້ວ ✓" : "ອະນຸຍາດ",
                ovOk ? UiTheme.SUCCESS_DIM : UiTheme.AMBER_DIM,
                ovOk ? UiTheme.SUCCESS : UiTheme.AMBER);

        boolean imeEn = Toe3kGamepadIme.isImeEnabled(this);
        boolean imeSel = Toe3kGamepadIme.isImeSelected(this);
        if (imeSel) {
            stylePill(gpImePill, "ກຳລັງໃຊ້ ✓", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
        } else if (imeEn) {
            stylePill(gpImePill, "ເລືອກ IME", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
        } else {
            stylePill(gpImePill, "ເປີດ IME", UiTheme.AMBER_DIM, UiTheme.AMBER);
        }

        if (!ShizukuBridge.isShizukuInstalled(this)) {
            stylePill(gpShizukuPill, "ບໍ່ພົບແອັບ", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_MUTED);
        } else if (!ShizukuBridge.isBinderAlive()) {
            stylePill(gpShizukuPill, "ເປີດ Shizuku", UiTheme.AMBER_DIM, UiTheme.AMBER);
        } else if (!ShizukuBridge.hasPermission()) {
            stylePill(gpShizukuPill, "ຂໍອະນຸຍາດ", UiTheme.GOLD_DIM, UiTheme.GOLD);
        } else if (ShizukuBridge.isStreaming() && ShizukuBridge.isTouchInjectorActive()) {
            stylePill(gpShizukuPill, "MultiTouch ✓", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
        } else if (ShizukuBridge.isStreaming()) {
            stylePill(gpShizukuPill, "Streaming ✓", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
        } else {
            stylePill(gpShizukuPill, "ພ້ອມໃຊ້ ✓", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        }

        if (gpGrabPill != null) {
            if (ShizukuBridge.isExclusiveGrabbed() && ShizukuBridge.isVirtualSteerActive()) {
                stylePill(gpGrabPill, "🔒 Hybrid ★", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
            } else if (ShizukuBridge.isExclusiveGrabbed()) {
                stylePill(gpGrabPill, "🔒 ລັອກແລ້ວ ✓", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
            } else if (!GamepadConfig.isHideFromGame(this)) {
                stylePill(gpGrabPill, "ປິດໄວ້", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_MUTED);
            } else if (!GamepadConfig.isMapperEnabled(this)) {
                stylePill(gpGrabPill, "ພ້ອມເຊື່ອງ", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
            } else if (!ShizukuBridge.getLastError().isEmpty()) {
                stylePill(gpGrabPill, "ຕ້ອງການ Root", UiTheme.AMBER_DIM, UiTheme.AMBER);
            } else {
                stylePill(gpGrabPill, "ກຳລັງເຊື່ອມ...", UiTheme.GOLD_DIM, UiTheme.GOLD);
            }
        }

        int sm = GamepadConfig.getSteerMode(this);
        for (int i = 0; i < 3; i++) {
            TextView p = gpSteerModePills[i];
            if (p == null) continue;
            if (i == sm) {
                p.setBackground(UiKit.roundedRect(this, UiTheme.EMERALD_DIM, UiTheme.EMERALD, 1.5f, 999));
                p.setTextColor(UiTheme.EMERALD_LIGHT);
            } else {
                p.setBackground(UiKit.roundedRect(this, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 999));
                p.setTextColor(UiTheme.TEXT_SECONDARY);
            }
        }
        if (gpSteerModeHint != null) {
            if (sm == GamepadConfig.STEER_MODE_NATIVE_HYBRID) {
                gpSteerModeHint.setText("ສົ່ງພວງມາໄລ (LS) ເຂົ້າເກມໂດຍກົງແບບລື່ນ 900° + ປຸ່ມອື່ນທັງໝົດຜ່ານ TOE3K");
            } else if (sm == GamepadConfig.STEER_MODE_WHEEL_360) {
                gpSteerModeHint.setText("ລາກຂອບວົງມົນພວງມາໄລ 360° ເທິງໜ້າຈໍ (ຕັ້ງຄ່າພວງມາໄລໃນເກມເປັນ Steering Wheel)");
            } else {
                gpSteerModeHint.setText("ກົດປຸ່ມ ◀ ▶ ເທິງໜ້າຈໍແທນການລ້ຽວ (ຕັ້ງຄ່າພວງມາໄລໃນເກມເປັນ Buttons)");
            }
        }

        ignoreGpSwitches = true;
        if (gpMapperSwitch != null) gpMapperSwitch.setChecked(GamepadConfig.isMapperEnabled(this));
        if (gpShizukuSwitch != null) gpShizukuSwitch.setChecked(GamepadConfig.isShizukuAnalogEnabled(this));
        if (gpHideSwitch != null) gpHideSwitch.setChecked(GamepadConfig.isHideFromGame(this));
        ignoreGpSwitches = false;
    }

    private void syncGamepadStream() {
        if (GamepadConfig.isMapperEnabled(this)) {
            ShizukuBridge.startTouchInjector(this);
            if (GamepadConfig.isShizukuAnalogEnabled(this) || GamepadConfig.isHideFromGame(this)) {
                ShizukuBridge.startAnalogStream(this);
            } else {
                ShizukuBridge.stopAnalogStream();
            }
        } else {
            ShizukuBridge.stopAnalogStream();
            ShizukuBridge.stopTouchInjector();
            GamepadEngine.releaseAllInputs();
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Throwable t) {
            Toast.makeText(this, "ໄປ Settings > Accessibility > TOE3K Gamepad", Toast.LENGTH_LONG).show();
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            Toast.makeText(this, "ກະລຸນາເປີດ Display over other apps ໃຫ້ TOE3K", Toast.LENGTH_LONG).show();
        }
    }

    private void openImeChooser() {
        if (!Toe3kGamepadIme.isImeEnabled(this)) {
            if (ShizukuBridge.hasPermission() || ShizukuBridge.isExclusiveGrabbed()) {
                new Thread(() -> {
                    boolean ok = ShizukuBridge.enableGamepadImePrivileged(this);
                    runOnUiThread(() -> {
                        updateGamepadUi();
                        if (ok) {
                            Toast.makeText(this, "ເປີດ TOE3K Gamepad IME ສຳເລັດ ✓ — ເລືອກໃຊ້ໄດ້ເລີຍ", Toast.LENGTH_SHORT).show();
                            showImePickerSafe();
                        } else {
                            openSystemImeSettings();
                        }
                    });
                }).start();
                return;
            }
            openSystemImeSettings();
            return;
        }
        showImePickerSafe();
    }

    private void openSystemImeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            Toast.makeText(this, "ເປີດສະວິດ TOE3K Gamepad IME ແລ້ວກັບມາເລືອກ", Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {}
    }

    private void showImePickerSafe() {
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        } catch (Throwable ignored) {}
    }

    private void onShizukuRowClicked() {
        if (!ShizukuBridge.isShizukuInstalled(this)) {
            Toast.makeText(this, "ບໍ່ພົບແອັບ Shizuku ໃນເຄື່ອງ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ShizukuBridge.isBinderAlive()) {
            ShizukuBridge.openShizukuApp(this);
            Toast.makeText(this, "ກະລຸນາກົດ Start ໃນແອັບ Shizuku ແລ້ວກັບມາ", Toast.LENGTH_LONG).show();
            return;
        }
        if (!ShizukuBridge.hasPermission()) {
            ShizukuBridge.requestPermission(this);
            handler.postDelayed(() -> {
                ShizukuBridge.refreshPermissionStatus();
                syncGamepadStream();
                updateGamepadUi();
            }, 1500);
        } else {
            syncGamepadStream();
            updateGamepadUi();
            Toast.makeText(this, "Shizuku ພ້ອມໃຊ້ງານແລ້ວ (UID " + ShizukuBridge.getServerUid() + ") ✓",
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (!ShizukuBridge.isStreaming()
                && event.getRepeatCount() == 0
                && GamepadEngine.mapKeyCode(event.getKeyCode()) != null) {
            boolean down = event.getAction() == android.view.KeyEvent.ACTION_DOWN;
            GamepadEngine.onDigitalInput(GamepadEngine.mapKeyCode(event.getKeyCode()), down, false);
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent ev) {
        if (!ShizukuBridge.isStreaming()
                && (ev.getSource() & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
                && ev.getAction() == android.view.MotionEvent.ACTION_MOVE) {
            float lx = ev.getAxisValue(android.view.MotionEvent.AXIS_X);
            float ly = ev.getAxisValue(android.view.MotionEvent.AXIS_Y);
            float rx = ev.getAxisValue(android.view.MotionEvent.AXIS_Z);
            float ry = ev.getAxisValue(android.view.MotionEvent.AXIS_RZ);
            GamepadEngine.onStickInput("STICK_LEFT", lx, ly);
            GamepadEngine.onStickInput("STICK_RIGHT", rx, ry);
        }
        return super.dispatchGenericMotionEvent(ev);
    }

    // =========================================================================
    // TAB 4: SETTINGS
    // =========================================================================

    private View buildSettingsPage() {
        LinearLayout col = pageContainer();
        col.addView(buildProSettingsCard());
        col.addView(space(14));
        col.addView(buildGameTargetCard());
        col.addView(space(14));
        col.addView(buildDnsSettingsCard());
        col.addView(space(14));
        col.addView(buildGithubUpdateCard());
        col.addView(space(14));
        col.addView(buildSystemSettingsCard());
        return col;
    }

    private View buildProSettingsCard() {
        LinearLayout card = UiKit.card(this, 16);
        card.setBackground(UiKit.gradientCard(this,
                Color.parseColor("#18213B"), UiTheme.SURFACE, UiTheme.BORDER_ACTIVE, 20));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(UiKit.text(this, "TOE3K PRO", 17f, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        proSettingsBadge = UiKit.pill(this, "FREE", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        top.addView(proSettingsBadge);
        card.addView(top);

        TextView desc = UiKit.text(this,
                "Quick Settings Tile, Auto-Shield, ກົດ Wildcard/Whitelist, ວັດ Ping DNS ແລະ ສະຖິຕິສະສົມ",
                12f, UiTheme.TEXT_SECONDARY, false);
        desc.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6));
        card.addView(desc);

        proSettingsDetail = UiKit.text(this, "", 12f, UiTheme.EMERALD_LIGHT, true);
        proSettingsDetail.setPadding(0, 0, 0, UiTheme.dp(this, 10));
        card.addView(proSettingsDetail);

        proUnlockBtn = UiKit.actionButton(this, "🔑  ໃສ່ License Key ເພື່ອເປີດ PRO",
                UiTheme.GOLD, UiTheme.BG_BASE, 0);
        proUnlockBtn.setOnClickListener(v -> showProSheet());
        card.addView(proUnlockBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View div = UiKit.divider(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiTheme.dp(this, 1)));
        dlp.topMargin = UiTheme.dp(this, 14);
        dlp.bottomMargin = UiTheme.dp(this, 6);
        card.addView(div, dlp);

        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        autoRow.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6));

        LinearLayout acol = new LinearLayout(this);
        acol.setOrientation(LinearLayout.VERTICAL);
        acol.addView(UiKit.text(this, "Auto-Shield ເມື່ອເປີດເກມ", 14f, UiTheme.TEXT_PRIMARY, true));
        acol.addView(UiKit.text(this, "ກົດເປີດເກມແລ້ວເປີດ VPN ໃຫ້ອັດຕະໂນມັດ", 11.5f, UiTheme.TEXT_SECONDARY, false));

        autoShieldSwitch = new Switch(this);
        UiKit.styleSwitch(this, autoShieldSwitch);
        autoShieldSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (ignoreAutoShield) return;
            if (!ProConfig.isPro(this)) {
                ignoreAutoShield = true;
                autoShieldSwitch.setChecked(false);
                ignoreAutoShield = false;
                showProSheet();
                return;
            }
            ProConfig.setAutoShield(this, checked);
            updateUi();
        });

        autoRow.addView(acol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        autoRow.addView(autoShieldSwitch);
        card.addView(autoRow);

        TextView tileTip = UiKit.text(this,
                "💡 ປຸ່ມລັດ: ລາກແຖບ Quick Settings ດ້ານເທິງລົງແລ້ວເພີ່ມໄອຄອນ \"TOE3K\" ເພື່ອເປີດ-ປິດໄດ້ທັນທີ.",
                11.5f, UiTheme.EMERALD_LIGHT, false);
        tileTip.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        card.addView(tileTip);

        return card;
    }

    private View buildGameTargetCard() {
        LinearLayout card = UiKit.card(this, 16);
        TextView label = UiKit.sectionLabel(this, "ແອັບເປົ້າໝາຍ (ປົກກະຕິ & GBox)");
        label.setPadding(0, 0, 0, UiTheme.dp(this, 8));
        card.addView(label);

        gameStatusPill = UiKit.pill(this, "ກຳລັງກວດ...", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        card.addView(UiKit.settingRow(this, "Truckers of Europe 3", AdBlockVpnService.GAME, gameStatusPill));

        gboxStatusPill = UiKit.pill(this, "ກຳລັງກວດ...", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        card.addView(UiKit.settingRow(this, "GBox (Virtual Space)", AdBlockVpnService.GBOX, gboxStatusPill));

        LinearLayout gboxRow = new LinearLayout(this);
        gboxRow.setOrientation(LinearLayout.HORIZONTAL);
        gboxRow.setGravity(Gravity.CENTER_VERTICAL);
        gboxRow.setPadding(0, UiTheme.dp(this, 8), 0, UiTheme.dp(this, 6));

        LinearLayout gcol = new LinearLayout(this);
        gcol.setOrientation(LinearLayout.VERTICAL);
        gcol.addView(UiKit.text(this, "ຮອງຮັບເກມໃນ GBox", 14f, UiTheme.TEXT_PRIMARY, true));
        gcol.addView(UiKit.text(this, "ບລັອກໂຄສະນາໃນ GBox (ສຳລັບ Huawei / ເຄື່ອງບໍ່ມີ GMS)",
                11.5f, UiTheme.TEXT_SECONDARY, false));

        gboxSwitch = new Switch(this);
        UiKit.styleSwitch(this, gboxSwitch);
        gboxSwitch.setChecked(AdBlockVpnService.isGboxEnabled(this));
        gboxSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (ignoreGboxSwitch) return;
            AdBlockVpnService.setGboxEnabled(this, checked);
            if (AdBlockVpnService.active) {
                stopBlocking();
                handler.postDelayed(this::requestVpnAndStart, 650);
                Toast.makeText(this, checked ? "ເປີດ GBox Mode — ກຳລັງເຊື່ອມຕໍ່ VPN ໃໝ່"
                        : "ປິດ GBox Mode — ກຳລັງເຊື່ອມຕໍ່ VPN ໃໝ່", Toast.LENGTH_SHORT).show();
            } else {
                updateUi();
            }
        });
        gboxRow.addView(gcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        gboxRow.addView(gboxSwitch);
        card.addView(gboxRow);

        Button openBtn = UiKit.actionButton(this, "▶  ເປີດເກມ / GBox", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT, UiTheme.BLUE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = UiTheme.dp(this, 10);
        openBtn.setOnClickListener(v -> onGameLaunchClicked());
        card.addView(openBtn, blp);
        return card;
    }

    private View buildDnsSettingsCard() {
        LinearLayout card = UiKit.card(this, 16);
        TextView label = UiKit.sectionLabel(this, "ການຕັ້ງຄ່າ DNS & ເຄືອຂ່າຍ");
        label.setPadding(0, 0, 0, UiTheme.dp(this, 10));
        card.addView(label);

        privateDnsStatusPill = UiKit.pill(this, "-", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        LinearLayout pdnsRow = UiKit.settingRow(this, "Private DNS ຂອງລະບົບ",
                "ຕ້ອງເປັນ Off ຫຼື Automatic ເພື່ອບໍ່ໃຫ້ຂັດຂວາງ VPN", privateDnsStatusPill);
        pdnsRow.setOnClickListener(v -> openNetworkSettings());
        card.addView(pdnsRow);

        Button netBtn = UiKit.actionButton(this, "ເປີດຕັ້ງຄ່າ Private DNS",
                UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = UiTheme.dp(this, 6);
        nlp.bottomMargin = UiTheme.dp(this, 14);
        netBtn.setOnClickListener(v -> openNetworkSettings());
        card.addView(netBtn, nlp);

        card.addView(UiKit.divider(this));

        TextView upLabel = UiKit.text(this, "Upstream DNS (ສຳລັບອອນລາຍ/Multiplayer)",
                14f, UiTheme.TEXT_PRIMARY, true);
        upLabel.setPadding(0, UiTheme.dp(this, 14), 0, UiTheme.dp(this, 8));
        card.addView(upLabel);

        for (int i = 0; i < DNS_MODES.length; i++) {
            final int idx = i;
            TextView opt = UiKit.pill(this, DNS_LABELS[i], UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            opt.setPadding(UiTheme.dp(this, 14), UiTheme.dp(this, 10), UiTheme.dp(this, 14), UiTheme.dp(this, 10));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = UiTheme.dp(this, 6);
            opt.setOnClickListener(v -> {
                AdBlockVpnService.setUpstreamMode(this, DNS_MODES[idx]);
                refreshDnsModePills();
                refreshVpnRules();
                Toast.makeText(this, "ປ່ຽນ DNS ເປັນ " + DNS_LABELS[idx], Toast.LENGTH_SHORT).show();
            });
            dnsOptionPills[i] = opt;
            card.addView(opt, olp);
        }
        refreshDnsModePills();

        final Button benchBtn = UiKit.actionButton(this, "★  ວັດຄວາມໄວ DNS ທັງໝົດ (Ping ms)",
                UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT, UiTheme.BLUE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = UiTheme.dp(this, 12);
        card.addView(benchBtn, blp);

        dnsBenchResult = UiKit.text(this, "", 12.5f, UiTheme.TEXT_SECONDARY, false);
        dnsBenchResult.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        dnsBenchResult.setVisibility(View.GONE);
        card.addView(dnsBenchResult);

        benchBtn.setOnClickListener(v -> runDnsBenchmark(benchBtn));
        return card;
    }

    private void refreshDnsModePills() {
        String current = AdBlockVpnService.getUpstreamMode(this);
        for (int i = 0; i < DNS_MODES.length; i++) {
            boolean selected = DNS_MODES[i].equals(current);
            if (selected) {
                stylePill(dnsOptionPills[i], "✓  " + DNS_LABELS[i], UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            } else {
                stylePill(dnsOptionPills[i], DNS_LABELS[i], UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            }
        }
    }

    private View buildGithubUpdateCard() {
        LinearLayout card = UiKit.card(this, 16);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(UiKit.text(this, "ອັບເດດເວີຊັນ (Real-time)", 15.5f, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        updateStatusPill = UiKit.pill(this, "v" + GitHubUpdater.getCurrentVersionName(this),
                UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
        top.addView(updateStatusPill);
        card.addView(top);

        LinearLayout verBox = new LinearLayout(this);
        verBox.setOrientation(LinearLayout.VERTICAL);
        verBox.setBackground(UiKit.roundedRect(this, UiTheme.BG_BASE, UiTheme.BORDER, 1f, 12));
        verBox.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = UiTheme.dp(this, 10);

        updateVersionMain = UiKit.text(this, "", 17f, UiTheme.TEXT_PRIMARY, true);
        updateVersionOld = UiKit.text(this, "", 12.5f, UiTheme.TEXT_SECONDARY, false);
        updateVersionOld.setPadding(0, UiTheme.dp(this, 2), 0, 0);
        verBox.addView(updateVersionMain);
        verBox.addView(updateVersionOld);
        card.addView(verBox, vlp);

        updateChangelogBox = new LinearLayout(this);
        updateChangelogBox.setOrientation(LinearLayout.VERTICAL);
        updateChangelogBox.setBackground(UiKit.roundedRect(this, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 12));
        updateChangelogBox.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = UiTheme.dp(this, 8);
        updateChangelogBox.addView(UiKit.text(this, "📋 ສິ່ງໃໝ່ໃນເວີຊັນນີ້ (Changelog)", 12f, UiTheme.EMERALD_LIGHT, true));
        updateChangelogBody = UiKit.text(this, "", 12f, UiTheme.TEXT_SECONDARY, false);
        updateChangelogBody.setLineSpacing(UiTheme.dp(this, 3), 1f);
        updateChangelogBody.setPadding(0, UiTheme.dp(this, 4), 0, 0);
        updateChangelogBox.addView(updateChangelogBody);
        updateChangelogBox.setVisibility(View.GONE);
        card.addView(updateChangelogBox, clp);

        checkUpdateBtn = UiKit.actionButton(this, "🔄 ກວດສອບອັບເດດ",
                UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT, UiTheme.EMERALD);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = UiTheme.dp(this, 10);
        card.addView(checkUpdateBtn, blp);

        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        autoRow.setPadding(0, UiTheme.dp(this, 12), 0, UiTheme.dp(this, 2));
        LinearLayout acol = new LinearLayout(this);
        acol.setOrientation(LinearLayout.VERTICAL);
        acol.addView(UiKit.text(this, "ແຈ້ງເຕືອນອັບເດດອັດຕະໂນມັດ", 13.5f, UiTheme.TEXT_PRIMARY, true));
        acol.addView(UiKit.text(this, "ກວດສອບ ແລະ ແຈ້ງເຕືອນທັນທີເມື່ອມີເວີຊັນໃໝ່", 11f, UiTheme.TEXT_SECONDARY, false));
        Switch autoCheckSwitch = new Switch(this);
        UiKit.styleSwitch(this, autoCheckSwitch);
        autoCheckSwitch.setChecked(GitHubUpdater.isAutoCheckEnabled(this));
        autoCheckSwitch.setOnCheckedChangeListener((b, isChecked) -> GitHubUpdater.setAutoCheckEnabled(this, isChecked));
        autoRow.addView(acol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        autoRow.addView(autoCheckSwitch);
        card.addView(autoRow);

        refreshUpdateVersionCard();

        checkUpdateBtn.setOnClickListener(v -> onUpdateActionClicked());
        return card;
    }

    private void onUpdateActionClicked() {
        if (GitHubUpdater.downloadInFlight) return;
        GitHubUpdater.ReleaseInfo rel = GitHubUpdater.latestCached;
        if (rel != null && rel.updateAvailable) {
            if (GitHubUpdater.isApkDownloadedFor(this, rel)) {
                if (!GitHubUpdater.installDownloadedApk(this)) {
                    Toast.makeText(this, "ກະລຸນາອະນຸຍາດ 'Install unknown apps' ໃຫ້ TOE3K ແລ້ວກົດຕິດຕັ້ງອີກເທື່ອ",
                            Toast.LENGTH_LONG).show();
                }
            } else {
                GitHubUpdater.startInAppDownload(this, rel, this::updateUi);
            }
            return;
        }
        triggerManualUpdateCheck();
    }

    private void refreshUpdateVersionCard() {
        if (updateVersionMain == null || updateVersionOld == null) return;
        String curVer = "v" + GitHubUpdater.getCurrentVersionName(this);
        long curBuild = GitHubUpdater.getCurrentVersionCode(this);
        GitHubUpdater.ReleaseInfo rel = GitHubUpdater.latestCached;

        if (rel != null && rel.updateAvailable) {
            updateVersionMain.setText("⬆️ ເວີຊັນໃໝ່: " + rel.tagName);
            updateVersionMain.setTextColor(UiTheme.EMERALD_LIGHT);
            updateVersionOld.setText("(ເວີຊັນເກົ່າ: " + curVer + ")");
            updateVersionOld.setVisibility(View.VISIBLE);
            if (updateChangelogBox != null && updateChangelogBody != null) {
                String notes = rel.notes == null ? "" : rel.notes.trim();
                if (!notes.isEmpty()) {
                    updateChangelogBody.setText(notes);
                    updateChangelogBox.setVisibility(View.VISIBLE);
                } else {
                    updateChangelogBox.setVisibility(View.GONE);
                }
            }

            if (checkUpdateBtn != null) {
                if (GitHubUpdater.downloadInFlight) {
                    checkUpdateBtn.setEnabled(false);
                    String pctTxt = GitHubUpdater.downloadPercent >= 0
                            ? GitHubUpdater.downloadPercent + "%"
                            : String.format(java.util.Locale.US, "%.1f MB", GitHubUpdater.downloadedBytes / 1048576f);
                    checkUpdateBtn.setText("⬇ ກຳລັງດາວໂຫຼດ " + rel.tagName + " (" + pctTxt + ")");
                } else if (GitHubUpdater.isApkDownloadedFor(this, rel)) {
                    checkUpdateBtn.setEnabled(true);
                    checkUpdateBtn.setText("📲  ຕິດຕັ້ງ " + rel.tagName + " ດຽວນີ້");
                    checkUpdateBtn.setBackground(UiKit.rippleSurface(this, UiTheme.GOLD,
                            UiTheme.adjustAlpha(UiTheme.TEXT_PRIMARY, 0.15f), UiTheme.GOLD, 0f, 14));
                    checkUpdateBtn.setTextColor(UiTheme.BG_BASE);
                } else if (GitHubUpdater.downloadError != null) {
                    checkUpdateBtn.setEnabled(true);
                    checkUpdateBtn.setText("🔄  ດາວໂຫຼດ " + rel.tagName + " ໃໝ່");
                    checkUpdateBtn.setBackground(UiKit.rippleSurface(this, UiTheme.AMBER_DIM,
                            UiTheme.adjustAlpha(UiTheme.AMBER, 0.2f), UiTheme.AMBER, 1f, 14));
                    checkUpdateBtn.setTextColor(UiTheme.AMBER);
                } else {
                    checkUpdateBtn.setEnabled(true);
                    checkUpdateBtn.setText("⬇  ດາວໂຫຼດ " + rel.tagName);
                }
            }
        } else {
            updateVersionMain.setText("ເວີຊັນປັດຈຸບັນ: " + curVer);
            updateVersionMain.setTextColor(UiTheme.TEXT_PRIMARY);
            updateVersionOld.setText("Build " + curBuild + " • ບໍ່ມີຟາຍ APK ຄ້າງໃນເຄື່ອງ");
            updateVersionOld.setVisibility(View.VISIBLE);
            if (updateChangelogBox != null) updateChangelogBox.setVisibility(View.GONE);
            if (checkUpdateBtn != null && !GitHubUpdater.checkInFlight) {
                checkUpdateBtn.setEnabled(true);
                checkUpdateBtn.setText("🔄  ກວດສອບອັບເດດ");
                checkUpdateBtn.setBackground(UiKit.rippleSurface(this, UiTheme.EMERALD_DIM,
                        UiTheme.adjustAlpha(UiTheme.EMERALD, 0.2f), UiTheme.EMERALD, 1f, 14));
                checkUpdateBtn.setTextColor(UiTheme.EMERALD_LIGHT);
            }
        }
    }

    private void triggerManualUpdateCheck() {
        checkUpdateBtn.setEnabled(false);
        checkUpdateBtn.setText("ກຳລັງກວດສອບ...");
        GitHubUpdater.checkLatest(this, true, info -> {
            updateUi();
            if (info.error != null) {
                stylePill(updateStatusPill, "Error", UiTheme.AMBER_DIM, UiTheme.AMBER);
                Toast.makeText(this, info.error, Toast.LENGTH_LONG).show();
                return;
            }
            if (info.updateAvailable) {
                notifyNewVersion(info);
                Toast.makeText(this, "ພົບເວີຊັນໃໝ່ " + info.tagName + " — ກຳລັງດາວໂຫຼດ...", Toast.LENGTH_SHORT).show();
            } else {
                stylePill(updateStatusPill, "✓ ລ່າສຸດ", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
                Toast.makeText(this, "ແອັບເປັນເວີຊັນລ່າສຸດແລ້ວ (v"
                        + GitHubUpdater.getCurrentVersionName(this) + ")", Toast.LENGTH_SHORT).show();
            }
        }, this::updateUi);
    }

    private void notifyNewVersion(GitHubUpdater.ReleaseInfo rel) {
        if (rel == null || !rel.updateAvailable) return;
        String curVer = "v" + GitHubUpdater.getCurrentVersionName(this);
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            String chId = "toe3k_updates";
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        chId, "TOE3K Updates", android.app.NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            Intent tapIntent = new Intent(this, MainActivity.class);
            tapIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                    this, 77, tapIntent,
                    Build.VERSION.SDK_INT >= 23
                            ? android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE
                            : android.app.PendingIntent.FLAG_UPDATE_CURRENT);

            android.app.Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(this, chId)
                    : new android.app.Notification.Builder(this);
            nb.setSmallIcon(R.drawable.ic_shield_notif)
                    .setContentTitle("TOE3K ມີເວີຊັນໃໝ່ " + rel.tagName)
                    .setContentText(rel.tagName + " (ເວີຊັນເກົ່າ: " + curVer + ") • ແຕະເພື່ອອັບເດດ")
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(7701, nb.build());
        } catch (Throwable ignored) {}
    }

    private View buildSystemSettingsCard() {
        LinearLayout card = UiKit.card(this, 16);
        TextView label = UiKit.sectionLabel(this, "ລະບົບ & ຂໍ້ມູນແອັບ");
        label.setPadding(0, 0, 0, UiTheme.dp(this, 10));
        card.addView(label);

        Button resetStatsBtn = UiKit.actionButton(this, "ລ້າງສະຖິຕິ & ບັນທຶກ DNS",
                UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_PRIMARY, UiTheme.BORDER);
        resetStatsBtn.setOnClickListener(v -> {
            AdBlockVpnService.resetStats(this);
            lastLogSignature = "";
            lastTopSignature = "";
            updateUi();
            Toast.makeText(this, "ລ້າງສະຖິຕິທັງໝົດແລ້ວ", Toast.LENGTH_SHORT).show();
        });
        card.addView(resetStatsBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button resetNetBtn = UiKit.actionButton(this, "🔧  ຣີເຊັດການເຊື່ອມຕໍ່ VPN / DNS",
                UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT, UiTheme.BLUE);
        LinearLayout.LayoutParams rnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rnlp.topMargin = UiTheme.dp(this, 10);
        resetNetBtn.setOnClickListener(v -> resetVpnAndDns());
        card.addView(resetNetBtn, rnlp);

        Button clearCustomBtn = UiKit.actionButton(this, "ລ້າງກົດ Block/Whitelist ທີ່ເພີ່ມເອງ",
                UiTheme.RED_DIM, UiTheme.RED, UiTheme.adjustAlpha(UiTheme.RED, 0.35f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = UiTheme.dp(this, 10);
        clearCustomBtn.setOnClickListener(v -> {
            Blocklist.clearCustomDomains(this);
            Blocklist.clearWhitelistDomains(this);
            refreshCustomDomains();
            refreshVpnRules();
            updateUi();
            Toast.makeText(this, "ລ້າງກົດທີ່ເພີ່ມເອງແລ້ວ", Toast.LENGTH_SHORT).show();
        });
        card.addView(clearCustomBtn, clp);

        View div = UiKit.divider(this);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, UiTheme.dp(this, 1)));
        dlp.topMargin = UiTheme.dp(this, 14);
        dlp.bottomMargin = UiTheme.dp(this, 12);
        card.addView(div, dlp);

        ImageView banner = new ImageView(this);
        banner.setImageResource(R.drawable.toe3k_banner);
        banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
        banner.setBackground(UiKit.roundedRect(this, UiTheme.BG_BASE, UiTheme.BORDER, 1f, 14));
        banner.setClipToOutline(true);
        LinearLayout.LayoutParams bnrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 160));
        bnrLp.bottomMargin = UiTheme.dp(this, 10);
        card.addView(banner, bnrLp);

        TextView about = UiKit.text(this, "TOE3K (Truckers of Europe 3 Kang) • v"
                        + GitHubUpdater.getCurrentVersionName(this),
                13.5f, UiTheme.TEXT_PRIMARY, true);
        card.addView(about);
        TextView credit = UiKit.text(this, "Split-DNS Ad Blocker ສ້າງສຳລັບ Kang",
                12f, UiTheme.TEXT_SECONDARY, false);
        credit.setPadding(0, UiTheme.dp(this, 3), 0, 0);
        card.addView(credit);
        return card;
    }

    // =========================================================================
    // ACTIONS & PRO DIALOGS
    // =========================================================================

    private LinearLayout pageContainer() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = UiTheme.dp(this, 18);
        col.setPadding(p, UiTheme.dp(this, 6), p, UiTheme.dp(this, 22));
        return col;
    }

    private void refreshVpnRules() {
        if (AdBlockVpnService.active) {
            try {
                Intent ref = new Intent(this, AdBlockVpnService.class);
                ref.setAction(AdBlockVpnService.ACTION_REFRESH);
                startService(ref);
            } catch (Throwable ignored) {}
        }
    }

    private void showProSheet() {
        final LicenseManager.LicenseInfo info = LicenseManager.getLicenseInfo(this);
        final String devCode = LicenseManager.getDeviceCode(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiTheme.dp(this, 20), UiTheme.dp(this, 14), UiTheme.dp(this, 20), UiTheme.dp(this, 8));

        // Device Code card
        LinearLayout devRow = new LinearLayout(this);
        devRow.setOrientation(LinearLayout.HORIZONTAL);
        devRow.setGravity(Gravity.CENTER_VERTICAL);
        devRow.setBackground(UiKit.roundedRect(this, UiTheme.SURFACE_ELEVATED, UiTheme.BORDER, 1f, 12));
        devRow.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));

        LinearLayout dcol = new LinearLayout(this);
        dcol.setOrientation(LinearLayout.VERTICAL);
        dcol.addView(UiKit.text(this, "Device Code ຂອງເຄື່ອງນີ້", 11f, UiTheme.TEXT_SECONDARY, false));
        dcol.addView(UiKit.text(this, devCode, 16f, UiTheme.EMERALD_LIGHT, true));

        TextView copyBtn = UiKit.pill(this, "ສຳເນົາ", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
        copyBtn.setOnClickListener(v -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TOE3K Device Code", devCode));
                Toast.makeText(this, "ສຳເນົາ " + devCode + " ແລ້ວ", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
        });
        devRow.addView(dcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        devRow.addView(copyBtn);
        box.addView(devRow);

        LinearLayout reqRow = new LinearLayout(this);
        reqRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rqlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rqlp.topMargin = UiTheme.dp(this, 8);

        Button copyReqBtn = UiKit.actionButton(this, "📋 ສຳເນົາຂໍ້ຄວາມຂໍ Key",
                UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT, UiTheme.EMERALD);
        copyReqBtn.setMinimumHeight(UiTheme.dp(this, 42));
        copyReqBtn.setTextSize(12.5f);
        copyReqBtn.setOnClickListener(v -> copyKeyRequest(devCode));

        Button discordBtn = UiKit.actionButton(this, "💬 ເປີດ Discord",
                UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT, UiTheme.BLUE);
        discordBtn.setMinimumHeight(UiTheme.dp(this, 42));
        discordBtn.setTextSize(12.5f);
        discordBtn.setOnClickListener(v -> {
            copyKeyRequest(devCode);
            openDiscordApp();
        });

        LinearLayout.LayoutParams lq1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lq1.rightMargin = UiTheme.dp(this, 5);
        LinearLayout.LayoutParams lq2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lq2.leftMargin = UiTheme.dp(this, 5);
        reqRow.addView(copyReqBtn, lq1);
        reqRow.addView(discordBtn, lq2);
        box.addView(reqRow, rqlp);

        final TextView activeStatusTv;
        if (info.active) {
            String activeText = "✓ ສະຖານະ: PRO ເປີດໃຊ້ງານຢູ່\n"
                    + "• Key ID: #" + info.keyIdHex() + "\n"
                    + "• ໝົດອາຍຸ: " + info.formattedExpiry() + "\n"
                    + (info.isLifetime() ? "• ໄລຍະ: ຕະຫຼອດຊີບ" : "⏳ ນັບຖອຍຫຼັງ: " + info.formattedCountdown());
            activeStatusTv = UiKit.text(this, activeText, 13f, UiTheme.TEXT_PRIMARY, false);
            activeStatusTv.setLineSpacing(UiTheme.dp(this, 4), 1f);
            activeStatusTv.setPadding(0, UiTheme.dp(this, 12), 0, UiTheme.dp(this, 10));
            box.addView(activeStatusTv);
        } else {
            activeStatusTv = null;
            if (info.clockTampered) {
                TextView warn = UiKit.text(this,
                        "⚠ ກວດພົບການປ່ຽນເວລາເຄື່ອງຍ້ອນຫຼັງ — ກະລຸນາຕັ້ງໂມງໂທລະສັບໃຫ້ຖືກຕ້ອງເພື່ອໃຊ້ PRO ຕໍ່.",
                        12.5f, UiTheme.RED, true);
                warn.setPadding(0, UiTheme.dp(this, 12), 0, UiTheme.dp(this, 6));
                box.addView(warn);
            } else if (info.lockoutSeconds > 0) {
                TextView lockTv = UiKit.text(this,
                        "🔒 ປ້ອນ Key ຜິດຫຼາຍຄັ້ງ — ກະລຸນາລໍຖ້າ " + info.lockoutSeconds + " ວິນາທີ.",
                        12.5f, UiTheme.AMBER, true);
                lockTv.setPadding(0, UiTheme.dp(this, 12), 0, UiTheme.dp(this, 6));
                box.addView(lockTv);
            } else {
                TextView tip = UiKit.text(this,
                        "ສົ່ງ Device Code ຂ້າງເທິງໃຫ້ Kang ເພື່ອຮັບ License Key (ລາຍວັນ / ລາຍເດືອນ / ລາຍປີ).",
                        12f, UiTheme.TEXT_SECONDARY, false);
                tip.setPadding(0, UiTheme.dp(this, 10), 0, UiTheme.dp(this, 8));
                box.addView(tip);
            }
        }

        final EditText keyInput = UiKit.inputField(this, "ວາງ License Key (TOE3K-...)");
        keyInput.setSingleLine(false);
        keyInput.setMinLines(3);
        keyInput.setMaxLines(5);
        keyInput.setTextSize(12.5f);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        klp.topMargin = UiTheme.dp(this, 8);
        box.addView(keyInput, klp);

        final TextView errTv = UiKit.text(this, "", 12f, UiTheme.RED, true);
        errTv.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        errTv.setVisibility(View.GONE);
        box.addView(errTv);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(info.active ? "TOE3K PRO License ★" : "ເປີດໃຊ້ງານ TOE3K PRO ★")
                .setView(box)
                .setPositiveButton(info.active ? "ຕໍ່ອາຍຸ / ປ່ຽນ Key" : "ເປີດໃຊ້ງານ Key", null)
                .setNegativeButton("ປິດ", null)
                .create();

        final Runnable dialogTicker = (activeStatusTv == null || info.isLifetime()) ? null : new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                LicenseManager.LicenseInfo cur = LicenseManager.getLicenseInfo(MainActivity.this);
                if (cur.active) {
                    activeStatusTv.setText("✓ ສະຖານະ: PRO ເປີດໃຊ້ງານຢູ່\n"
                            + "• Key ID: #" + cur.keyIdHex() + "\n"
                            + "• ໝົດອາຍຸ: " + cur.formattedExpiry() + "\n"
                            + "⏳ ນັບຖອຍຫຼັງ: " + cur.formattedCountdown());
                } else {
                    activeStatusTv.setText("✗ License Key ໝົດອາຍຸແລ້ວ");
                }
                handler.postDelayed(this, 1000);
            }
        };

        dlg.setOnShowListener(d -> {
            if (dialogTicker != null) handler.post(dialogTicker);
            Button okBtn = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            okBtn.setOnClickListener(v -> {
                String raw = keyInput.getText() == null ? "" : keyInput.getText().toString();
                LicenseManager.ActivationResult res = LicenseManager.activate(this, raw);
                if (res.status == LicenseManager.Status.OK) {
                    dlg.dismiss();
                    updateUi();
                    Toast.makeText(this, "ເປີດໃຊ້ງານ TOE3K PRO ສຳເລັດ ★", Toast.LENGTH_LONG).show();
                } else {
                    errTv.setVisibility(View.VISIBLE);
                    errTv.setText(formatActivationError(res));
                    updateUi();
                }
            });
        });
        dlg.setOnDismissListener(d -> {
            if (dialogTicker != null) handler.removeCallbacks(dialogTicker);
        });
        dlg.show();
    }

    private String formatActivationError(LicenseManager.ActivationResult res) {
        switch (res.status) {
            case LOCKED_OUT:
                return "🔒 ປ້ອນຜິດຫຼາຍຄັ້ງ — ລໍຖ້າ " + res.lockoutSeconds + " ວິນາທີ";
            case WRONG_DEVICE:
                return "✗ Key ນີ້ອອກໃຫ້ເຄື່ອງອື່ນ (Device Code ບໍ່ກົງກັນ)";
            case EXPIRED:
                return "✗ License Key ນີ້ໝົດອາຍຸແລ້ວ";
            case ALREADY_USED:
                return "✗ Key ນີ້ໝົດອາຍຸໄປແລ້ວ ແລະ ບໍ່ສາມາດໃຊ້ຊ້ຳໄດ້";
            case CLOCK_INVALID:
                return "✗ ເວລາໃນເຄື່ອງບໍ່ຖືກຕ້ອງ — ກວດສອບວັນທີໂທລະສັບ";
            case INVALID_SIGNATURE:
                return "✗ ລາຍເຊັນ Key ບໍ່ຖືກຕ້ອງ (Key ປອມ ຫຼື ຕົກຕົວອັກສອນ)";
            default:
                return "✗ ຮູບແບບ Key ບໍ່ຖືກຕ້ອງ"
                        + (res.lockoutSeconds > 0 ? " (ຖືກລັອກ " + res.lockoutSeconds + "s)" : "");
        }
    }

    private void onGameLaunchClicked() {
        if (ProConfig.isPro(this) && ProConfig.isAutoShield(this) && !AdBlockVpnService.active) {
            pendingGameLaunch = true;
            requestVpnAndStart();
            return;
        }
        launchGame();
    }

    private void openNetworkSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        } catch (Throwable t) {
            Toast.makeText(this, "ກະລຸນາໄປ Settings > Network > Private DNS", Toast.LENGTH_LONG).show();
        }
    }

    private void launchGame() {
        String targetPkg = AdBlockVpnService.resolveLaunchPackage(this);
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(targetPkg);
            if (i == null && AdBlockVpnService.GAME.equals(targetPkg)) {
                i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(AdBlockVpnService.GAME, "com.wandasoftware.toe3.ToE3PlayerActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            if (i == null) throw new IllegalStateException("No launch intent");
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "ບໍ່ພົບເກມ Truckers of Europe 3 ຫຼື GBox ໃນເຄື່ອງ", Toast.LENGTH_SHORT).show();
        }
    }

    private void exportRules() {
        if (!ProConfig.isPro(this)) {
            showProSheet();
            return;
        }
        try {
            String json = Blocklist.exportRulesJson(this);
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TOE3K Rules", json));
            Toast.makeText(this, "ສຳເນົາ JSON ໄປທີ່ Clipboard ແລ້ວ", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "Export ບໍ່ສຳເລັດ", Toast.LENGTH_SHORT).show();
        }
    }

    private void showImportDialog() {
        if (!ProConfig.isPro(this)) {
            showProSheet();
            return;
        }
        final EditText input = UiKit.inputField(this, "{\"block\":[...],\"allow\":[...]}");
        input.setSingleLine(false);
        input.setMinLines(4);
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (clip != null && clip.toString().trim().startsWith("{")) {
                    input.setText(clip.toString().trim());
                }
            }
        } catch (Throwable ignored) {}

        new AlertDialog.Builder(this)
                .setTitle("Import ກົດ JSON")
                .setView(input)
                .setPositiveButton("Import", (d, w) -> {
                    int n = Blocklist.importRulesJson(this, input.getText().toString());
                    if (n >= 0) {
                        refreshCustomDomains();
                        refreshVpnRules();
                        updateUi();
                        Toast.makeText(this, "ນຳເຂົ້າ " + n + " ລາຍການແລ້ວ", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "ຮູບແບບ JSON ບໍ່ຖືກຕ້ອງ", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("ຍົກເລີກ", null)
                .show();
    }

    private void runDnsBenchmark(final Button btn) {
        if (!ProConfig.isPro(this)) {
            showProSheet();
            return;
        }
        btn.setEnabled(false);
        btn.setText("ກຳລັງວັດ Ping DNS...");
        dnsBenchResult.setVisibility(View.VISIBLE);
        dnsBenchResult.setText("ກຳລັງທົດສອບ 1.1.1.1, 8.8.8.8, 94.140.14.14...");
        new Thread(() -> {
            final long cf = AdBlockVpnService.measureDnsPingMs("1.1.1.1");
            final long gg = AdBlockVpnService.measureDnsPingMs("8.8.8.8");
            final long ag = AdBlockVpnService.measureDnsPingMs("94.140.14.14");
            runOnUiThread(() -> {
                String msg = "Cloudflare (1.1.1.1): " + (cf > 0 ? cf + " ms" : "Timeout")
                        + "\nGoogle (8.8.8.8): " + (gg > 0 ? gg + " ms" : "Timeout")
                        + "\nAdGuard (94.140.14.14): " + (ag > 0 ? ag + " ms" : "Timeout");
                dnsBenchResult.setText(msg);
                btn.setText("★  ວັດຄວາມໄວ DNS ທັງໝົດ (Ping ms)");
                btn.setEnabled(true);
            });
        }).start();
    }

    private void showHelpSheet() {
        String body = "1. ເປີດສະວິດ \"ເປີດການບລັອກໂຄສະນາ\" ໃນໜ້າ Dashboard ແລ້ວກົດ OK ເມື່ອ Android ຂໍອະນຸຍາດ VPN.\n\n"
                + "2. TOE3K (Truckers of Europe 3 Kang) ໃຊ້ລະບົບ Split-DNS VPN ດັກສະເພາະຄຳຂໍ DNS ຂອງເກມ Truckers of Europe 3 ເທົ່ານັ້ນ.\n\n"
                + "3. ໃນໜ້າ Ads ສາມາດເປີດ-ປິດໝວດໂຄສະນາ, ເພີ່ມກົດ Wildcard/Whitelist ແລະ Export JSON ໄດ້.\n\n"
                + "4. ໃນໜ້າ Settings ສາມາດປົດລັອກ TOE3K PRO, ເປີດ Auto-Shield ແລະ ວັດ Ping DNS ໄດ້.";
        UiKit.showInfoSheet(this, "ວິທີໃຊ້ TOE3K", "Truckers of Europe 3 Kang • Split-DNS", body, "ເຂົ້າໃຈແລ້ວ");
    }

    private void showBlocklistSheet() {
        StringBuilder sb = new StringBuilder();
        sb.append("TOE3K ບລັອກໂດເມນໂຄສະນາພື້ນຖານ ").append(Blocklist.builtInCount())
                .append(" ລາຍການ + ເພີ່ມເອງ ").append(Blocklist.getCustomDomains(this).size())
                .append(" ລາຍການ (Whitelist ").append(Blocklist.getWhitelistDomains(this).size()).append("):\n\n");
        int limit = Math.min(Blocklist.DOMAINS.length, 45);
        for (int i = 0; i < limit; i++) {
            sb.append("• ").append(Blocklist.DOMAINS[i]).append('\n');
        }
        if (Blocklist.DOMAINS.length > limit) {
            sb.append("... ແລະ ອີກ ").append(Blocklist.DOMAINS.length - limit).append(" ໂດເມນ");
        }
        UiKit.showInfoSheet(this, "ໂດເມນໂຄສະນາທີ່ບລັອກ",
                Blocklist.count() + " ໂດເມນໃນຖານຂໍ້ມູນ", sb.toString(), "ປິດ");
    }

    private void applyHeroTheme(boolean active) {
        if (active) {
            heroCard.setBackground(UiKit.gradientCard(this,
                    Color.parseColor("#092B48"), UiTheme.SURFACE, UiTheme.BORDER_ACTIVE, 22));
            stylePill(heroStatusBadge, "● ກຳລັງປ້ອງກັນ", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            heroStatusTitle.setText("ກຳລັງບລັອກໂຄສະນາ");
        } else {
            heroCard.setBackground(UiKit.gradientCard(this,
                    Color.parseColor("#0F1D38"), UiTheme.SURFACE, UiTheme.BORDER, 22));
            stylePill(heroStatusBadge, "○ ປິດຢູ່", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            heroStatusTitle.setText("ການບລັອກໂຄສະນາປິດຢູ່");
        }
        shieldView.setActive(active);
    }

    private void requestVpnAndStart() {
        try {
            Intent prep = VpnService.prepare(this);
            if (prep != null) {
                startActivityForResult(prep, REQ_VPN);
            } else {
                doStart();
            }
        } catch (Throwable t) {
            pendingGameLaunch = false;
            setToggleSilently(false);
        }
    }

    private void doStart() {
        try {
            Intent i = new Intent(this, AdBlockVpnService.class);
            i.setAction(AdBlockVpnService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable t) {
            pendingGameLaunch = false;
            setToggleSilently(false);
            return;
        }
        handler.postDelayed(() -> {
            updateUi();
            if (pendingGameLaunch) {
                pendingGameLaunch = false;
                launchGame();
            }
        }, 550);
    }

    private void stopBlocking() {
        pendingGameLaunch = false;
        try {
            Intent i = new Intent(this, AdBlockVpnService.class);
            i.setAction(AdBlockVpnService.ACTION_STOP);
            startService(i);
        } catch (Throwable ignored) {}
        handler.postDelayed(this::updateUi, 350);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) doStart();
            else {
                pendingGameLaunch = false;
                setToggleSilently(false);
            }
        }
    }

    private void runTest(final Button testBtn) {
        testBtn.setEnabled(false);
        testBtn.setText("ກຳລັງທົດສອບ...");
        testResultBox.setVisibility(View.VISIBLE);
        stylePill(testAdPill, "ໂຄສະນາ: ກຳລັງກວດ...", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
        stylePill(testNetPill, "ອິນເຕີເນັດ: ກຳລັງກວດ...", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);

        final String adHost = "x" + System.currentTimeMillis() + ".supersonicads.com";
        new Thread(() -> {
            final boolean adBlocked;
            boolean blockedTemp;
            try {
                java.net.InetAddress.getByName(adHost);
                blockedTemp = false;
            } catch (Throwable e) {
                blockedTemp = true;
            }
            adBlocked = blockedTemp;

            final boolean netOnline;
            boolean onlineTemp;
            long t0 = System.nanoTime();
            try {
                java.net.InetAddress.getByName("www.google.com");
                onlineTemp = true;
            } catch (Throwable e) {
                onlineTemp = false;
            }
            final long pingMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
            netOnline = onlineTemp;

            runOnUiThread(() -> {
                if (adBlocked) {
                    stylePill(testAdPill, "ໂຄສະນາ: ຖືກບລັອກ ✓", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
                } else {
                    stylePill(testAdPill, "ໂຄສະນາ: ຍັງຜ່ານ ✗", UiTheme.RED_DIM, UiTheme.RED);
                }
                if (netOnline) {
                    stylePill(testNetPill, "ອອນລາຍ ✓ (" + pingMs + "ms)", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
                } else {
                    stylePill(testNetPill, "ອິນເຕີເນັດ: ອອບລາຍ ✗", UiTheme.AMBER_DIM, UiTheme.AMBER);
                }
                testBtn.setText("ທົດສອບການບລັອກ & ວັດ Ping");
                testBtn.setEnabled(true);
                updateUi();
            });
        }).start();
    }

    private void stylePill(TextView pill, String text, int bg, int fg) {
        pill.setText(text);
        pill.setTextColor(fg);
        pill.setBackground(UiKit.roundedRect(this, bg, UiTheme.adjustAlpha(fg, 0.28f), 1f, 999));
    }

    private void setToggleSilently(boolean value) {
        ignoreToggle = true;
        toggle.setChecked(value);
        ignoreToggle = false;
    }

    private void updateUi() {
        boolean on = AdBlockVpnService.active;
        LicenseManager.LicenseInfo lic = LicenseManager.getLicenseInfo(this);
        boolean pro = lic.active;

        if (toggle.isChecked() != on) setToggleSilently(on);
        if (on != lastActiveState) {
            lastActiveState = on;
            applyHeroTheme(on);
        }

        if (pro) {
            stylePill(headerProBadge, "PRO ★", UiTheme.GOLD_DIM, UiTheme.GOLD);
            stylePill(proSettingsBadge, lic.formattedShortCountdown(), UiTheme.GOLD_DIM, UiTheme.GOLD);
            if (lic.isLifetime()) {
                proSettingsDetail.setText("Key #" + lic.keyIdHex() + " • ຕະຫຼອດຊີບ (Lifetime)");
                proCountdownBanner.setText("★ TOE3K PRO • ຕະຫຼອດຊີບ (Lifetime)");
            } else {
                proSettingsDetail.setText("Key #" + lic.keyIdHex() + " • ໝົດ: " + lic.formattedExpiry()
                        + "\n⏳ ນັບຖອຍຫຼັງ: " + lic.formattedCountdown());
                proCountdownBanner.setText("⏳ PRO ເຫຼືອ: " + lic.formattedCountdown() + " • ໝົດ " + lic.formattedExpiry());
            }
            proCountdownBanner.setVisibility(View.VISIBLE);
            proUnlockBtn.setText("🔑  ຈັດການ / ຕໍ່ອາຍຸ License Key");
            proUnlockBtn.setVisibility(View.VISIBLE);
            proMetricsRow.setVisibility(View.VISIBLE);
            proTeaserCard.setVisibility(View.GONE);
            topBlockedCard.setVisibility(View.VISIBLE);
            ignoreAutoShield = true;
            autoShieldSwitch.setChecked(ProConfig.isAutoShield(this));
            ignoreAutoShield = false;
        } else {
            stylePill(headerProBadge, "v" + GitHubUpdater.getCurrentVersionName(this),
                    UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            stylePill(proSettingsBadge, lic.clockTampered ? "CLOCK ⚠" : "FREE",
                    lic.clockTampered ? UiTheme.RED_DIM : UiTheme.SURFACE_ELEVATED,
                    lic.clockTampered ? UiTheme.RED : UiTheme.TEXT_SECONDARY);
            proSettingsDetail.setText("Device Code: " + LicenseManager.getDeviceCode(this));
            proCountdownBanner.setVisibility(View.GONE);
            proUnlockBtn.setText("🔑  ໃສ່ License Key ເພື່ອເປີດ PRO");
            proUnlockBtn.setVisibility(View.VISIBLE);
            proMetricsRow.setVisibility(View.GONE);
            proTeaserCard.setVisibility(View.VISIBLE);
            topBlockedCard.setVisibility(View.GONE);
            ignoreAutoShield = true;
            autoShieldSwitch.setChecked(false);
            ignoreAutoShield = false;
        }

        if (pro && on && AdBlockVpnService.lastPingMs > 0) {
            stylePill(pingPill, "Ping " + AdBlockVpnService.lastPingMs + " ms", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        } else {
            stylePill(pingPill, "Split-DNS VPN", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
        }

        boolean gameInstalled = AdBlockVpnService.isPackageInstalled(this, AdBlockVpnService.GAME);
        boolean gboxInstalled = AdBlockVpnService.isPackageInstalled(this, AdBlockVpnService.GBOX);
        boolean gboxOn = AdBlockVpnService.isGboxEnabled(this);

        String targetPkg = AdBlockVpnService.resolveLaunchPackage(this);
        boolean usingGbox = AdBlockVpnService.GBOX.equals(targetPkg);
        if (pro && ProConfig.isAutoShield(this)) {
            gameBtn.setText(usingGbox ? "▶  ເປີດ GBox (Auto-Shield ★)" : "▶  ເປີດເກມ (Auto-Shield ★)");
        } else {
            gameBtn.setText(usingGbox ? "▶  ເປີດ GBox" : "▶  ເປີດເກມ Truckers of Europe 3");
        }

        boolean strictPdns = AdBlockVpnService.isPrivateDnsStrict(this);
        if (strictPdns) {
            String host = AdBlockVpnService.getPrivateDnsHost(this);
            String hostLabel = host.isEmpty() ? "Private DNS" : host;
            privateDnsBody.setText("ເຄື່ອງເປີດ Private DNS (" + hostLabel + ") ແບບບັງຄັບຢູ່ — "
                    + "ເມື່ອເປີດ VPN ບລັອກໂຄສະນາ Android ຈະບລັອກ DNS ທັງໝົດ ເຮັດໃຫ້ເຂົ້າ Multiplayer ບໍ່ໄດ້. "
                    + "ກະລຸນາປ່ຽນ Private DNS ເປັນ Off ຫຼື Automatic.");
            privateDnsCard.setVisibility(View.VISIBLE);
            stylePill(privateDnsStatusPill, "Strict ⚠", UiTheme.AMBER_DIM, UiTheme.AMBER);
            if (mpStatusPill != null) stylePill(mpStatusPill, "MP ⚠", UiTheme.AMBER_DIM, UiTheme.AMBER);
        } else {
            privateDnsCard.setVisibility(View.GONE);
            stylePill(privateDnsStatusPill, "ປົກກະຕິ ✓", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            if (mpStatusPill != null) stylePill(mpStatusPill, "MP ✓", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        }

        if (pro) checkProExpiryAlert(lic);

        if (gameInstalled) {
            stylePill(gameStatusPill, "ພົບເກມ ✓", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
        } else {
            stylePill(gameStatusPill, "ບໍ່ພົບ", UiTheme.RED_DIM, UiTheme.RED);
        }
        if (gboxStatusPill != null) {
            if (gboxInstalled) {
                stylePill(gboxStatusPill, gboxOn ? "ພົບ GBox ✓" : "ປິດໄວ້",
                        gboxOn ? UiTheme.EMERALD_DIM : UiTheme.SURFACE_ELEVATED,
                        gboxOn ? UiTheme.EMERALD_LIGHT : UiTheme.TEXT_SECONDARY);
            } else {
                stylePill(gboxStatusPill, "ບໍ່ພົບ", UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_MUTED);
            }
        }
        if (gboxSwitch != null && gboxSwitch.isChecked() != gboxOn) {
            ignoreGboxSwitch = true;
            gboxSwitch.setChecked(gboxOn);
            ignoreGboxSwitch = false;
        }

        blockedValue.setText(String.valueOf(AdBlockVpnService.blockedCount));
        totalValue.setText(String.valueOf(AdBlockVpnService.totalCount));

        long lifeBlk = Blocklist.getLifetimeBlocked(this);
        long lifeTot = Blocklist.getLifetimeTotal(this);
        lifetimeValue.setText(String.valueOf(lifeBlk));
        int pct = lifeTot > 0 ? Math.round((lifeBlk * 100f) / lifeTot) : 0;
        blockRateValue.setText(pct + "%");

        GitHubUpdater.ReleaseInfo rel = GitHubUpdater.latestCached;
        String curVer = "v" + GitHubUpdater.getCurrentVersionName(this);
        if (rel != null && rel.updateAvailable) {
            updateBannerTitle.setText("⬆️ ເວີຊັນໃໝ່ " + rel.tagName);
            boolean ready = GitHubUpdater.isApkDownloadedFor(this, rel);
            if (GitHubUpdater.downloadInFlight) {
                int p = GitHubUpdater.downloadPercent;
                updateBannerSub.setText("(ເວີຊັນເກົ່າ: " + curVer + ") • ກຳລັງດາວໂຫຼດ " + (p >= 0 ? p + "%" : "..."));
                stylePill(updateBannerPill, p >= 0 ? p + "%" : "...", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
                if (updateStatusPill != null) {
                    stylePill(updateStatusPill, p >= 0 ? "⬇ " + p + "%" : "⬇ ...", UiTheme.BLUE_DIM, UiTheme.BLUE_LIGHT);
                }
            } else if (ready) {
                updateBannerSub.setText("(ເວີຊັນເກົ່າ: " + curVer + ") • ດາວໂຫຼດແລ້ວ ກົດເພື່ອຕິດຕັ້ງ");
                stylePill(updateBannerPill, "📲 ຕິດຕັ້ງ", UiTheme.GOLD, UiTheme.BG_BASE);
                if (updateStatusPill != null) {
                    stylePill(updateStatusPill, "ພ້ອມຕິດຕັ້ງ", UiTheme.GOLD_DIM, UiTheme.GOLD);
                }
            } else {
                updateBannerSub.setText("(ເວີຊັນເກົ່າ: " + curVer + ") • ແຕະເພື່ອດາວໂຫຼດ");
                stylePill(updateBannerPill, "⬇ ດາວໂຫຼດ", UiTheme.EMERALD, UiTheme.BG_BASE);
                if (updateStatusPill != null) {
                    stylePill(updateStatusPill, "ໃໝ່: " + rel.tagName, UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
                }
            }
            updateBannerCard.setVisibility(View.VISIBLE);
        } else {
            updateBannerCard.setVisibility(View.GONE);
            if (updateStatusPill != null && rel != null && rel.error == null) {
                stylePill(updateStatusPill, "✓ ລ່າສຸດ", UiTheme.SUCCESS_DIM, UiTheme.SUCCESS);
            }
        }
        refreshUpdateVersionCard();

        String last = AdBlockVpnService.lastBlocked;
        if (last != null && !last.isEmpty()) {
            lastBlockedBanner.setText("ບລັອກລ່າສຸດ: " + last);
            lastBlockedBanner.setVisibility(View.VISIBLE);
        } else {
            lastBlockedBanner.setVisibility(View.GONE);
        }

        if (adsCountPill != null) {
            adsCountPill.setText(Blocklist.count() + " ໂດເມນ");
        }
        updateGamepadUi();

        // Top 5 blocked domains
        if (pro) {
            List<Map.Entry<String, Integer>> tops = Blocklist.getTopBlocked(5);
            StringBuilder tsig = new StringBuilder();
            for (Map.Entry<String, Integer> e : tops) {
                tsig.append(e.getKey()).append('=').append(e.getValue()).append(';');
            }
            String newTsig = tsig.toString();
            if (!newTsig.equals(lastTopSignature)) {
                lastTopSignature = newTsig;
                topBlockedContainer.removeAllViews();
                if (tops.isEmpty()) {
                    topBlockedEmpty.setVisibility(View.VISIBLE);
                } else {
                    topBlockedEmpty.setVisibility(View.GONE);
                    for (Map.Entry<String, Integer> e : tops) {
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(0, UiTheme.dp(this, 5), 0, UiTheme.dp(this, 5));

                        TextView host = UiKit.text(this, e.getKey(), 13f, UiTheme.TEXT_PRIMARY, false);
                        host.setSingleLine(true);
                        host.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                        TextView cnt = UiKit.pill(this, e.getValue() + "×", UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
                        row.addView(host, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        row.addView(cnt);
                        topBlockedContainer.addView(row);
                    }
                }
            }
        }

        // Recent DNS activity log (with search + filter)
        List<String> snapshot = new ArrayList<String>();
        synchronized (AdBlockVpnService.recent) {
            for (String raw : AdBlockVpnService.recent) {
                boolean isBlk = raw.startsWith("✓ ");
                if (logFilterMode == 1 && !isBlk) continue;
                if (logFilterMode == 2 && isBlk) continue;
                if (!logSearchQuery.isEmpty() && !raw.toLowerCase(java.util.Locale.US).contains(logSearchQuery)) continue;
                snapshot.add(raw);
            }
        }

        StringBuilder sig = new StringBuilder();
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            sig.append(snapshot.get(i)).append('|');
        }
        String newSig = sig.toString();
        if (!newSig.equals(lastLogSignature)) {
            lastLogSignature = newSig;
            logContainer.removeAllViews();
            if (snapshot.isEmpty()) {
                logEmpty.setVisibility(View.VISIBLE);
            } else {
                logEmpty.setVisibility(View.GONE);
                for (int i = snapshot.size() - 1; i >= 0; i--) {
                    final String entry = snapshot.get(i);
                    LinearLayout row = UiKit.logRow(this, entry);
                    if (entry.length() > 2 && (entry.startsWith("· ") || entry.startsWith("✓ ") || entry.startsWith("☆ "))) {
                        String rest = entry.substring(2);
                        int sep = rest.indexOf('|');
                        final String domain = (sep > 0 && sep + 1 < rest.length()) ? rest.substring(sep + 1) : rest;
                        row.setOnClickListener(v -> promptRuleForDomain(domain));
                    }
                    logContainer.addView(row);
                }
            }
        }
    }

    private void refreshLogFilterPills() {
        for (int i = 0; i < logFilterPills.length; i++) {
            if (logFilterPills[i] == null) continue;
            if (i == logFilterMode) {
                stylePill(logFilterPills[i], logFilterPills[i].getText().toString(),
                        UiTheme.EMERALD_DIM, UiTheme.EMERALD_LIGHT);
            } else {
                stylePill(logFilterPills[i], logFilterPills[i].getText().toString(),
                        UiTheme.SURFACE_ELEVATED, UiTheme.TEXT_SECONDARY);
            }
        }
    }

    private void copyKeyRequest(String devCode) {
        String msg = "ສະບາຍດີແອັດມິນ! ຂໍຮັບ TOE3K PRO (ທົດລອງຟຣີ 3 ວັນ / ຕໍ່ອາຍຸ)\nDevice Code: " + devCode;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("TOE3K Key Request", msg));
            Toast.makeText(this, "ສຳເນົາຂໍ້ຄວາມ + Device Code ແລ້ວ ✓", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    private void openDiscordApp() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("com.discord");
            if (launch != null) {
                startActivity(launch);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://discord.com/app")));
        } catch (Throwable t) {
            Toast.makeText(this, "ບໍ່ພົບແອັບ Discord", Toast.LENGTH_SHORT).show();
        }
    }

    private void resetVpnAndDns() {
        boolean wasActive = AdBlockVpnService.active;
        AdBlockVpnService.setUpstreamMode(this, "auto");
        refreshDnsModePills();
        AdBlockVpnService.clearRecent();
        lastLogSignature = "";
        if (wasActive) {
            stopBlocking();
            handler.postDelayed(() -> requestVpnAndStart(), 650);
            Toast.makeText(this, "ກຳລັງຣີເຊັດ VPN & DNS ໃໝ່...", Toast.LENGTH_SHORT).show();
        } else {
            refreshVpnRules();
            updateUi();
            Toast.makeText(this, "ຣີເຊັດ DNS ເປັນ Auto ແລ້ວ ✓", Toast.LENGTH_SHORT).show();
        }
    }

    private void checkProExpiryAlert(LicenseManager.LicenseInfo lic) {
        if (!lic.active || lic.isLifetime() || lic.millisRemaining() > 6 * 3600_000L) return;
        try {
            android.content.SharedPreferences sp = getSharedPreferences("toe3k_prefs", MODE_PRIVATE);
            long alertedId = sp.getLong("expiry_alert_key_id", 0L);
            if (alertedId == lic.keyId) return;
            sp.edit().putLong("expiry_alert_key_id", lic.keyId).apply();

            android.app.NotificationManager nm = (android.app.NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            String chId = "toe3k_updates";
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new android.app.NotificationChannel(
                        chId, "TOE3K Alerts", android.app.NotificationManager.IMPORTANCE_HIGH));
            }
            PendingIntent pi = PendingIntent.getActivity(this, 88,
                    new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(this, chId)
                    : new android.app.Notification.Builder(this);
            nb.setSmallIcon(R.drawable.ic_shield_notif)
                    .setContentTitle("⏳ TOE3K PRO ໃກ້ໝົດອາຍຸ")
                    .setContentText("ເຫຼືອເວລາ " + lic.formattedCountdown() + " • ແຕະເພື່ອຕໍ່ອາຍຸ")
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(7702, nb.build());
        } catch (Throwable ignored) {}
    }

    private void maybeShowOnboarding() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("toe3k_prefs", MODE_PRIVATE);
            if (sp.getBoolean("onboarded_v1", false)) return;
            sp.edit().putBoolean("onboarded_v1", true).apply();
            String body = "ຍິນດີຕ້ອນຮັບສູ່ TOE3K (Truckers of Europe 3 Kang)!\n\n"
                    + "1. ເປີດປ້ອງກັນໂຄສະນາ: ກົດສະວິດໃນໜ້າ Dashboard ແລ້ວກົດ OK ເພື່ອເປີດ Split-DNS VPN (ບລັອກສະເພາະເກມ, ບໍ່ເຮັດໃຫ້ແອັບອື່ນຊ້າ).\n\n"
                    + "2. ຫຼິ້ນ Multiplayer ລື່ນໄຫຼ: ກວດສອບໃຫ້ປ້າຍ MP ✓ ເປັນສີຂຽວ (ຖ້າ Private DNS ເປັນ Strict ໃຫ້ປ່ຽນເປັນ Off ຫຼື Auto).\n\n"
                    + "3. ຮັບ PRO ຟຣີ 3 ວັນ: ໄປທີ່ Settings > ກົດ 'ໃສ່ License Key' > ກົດ 'ສຳເນົາຂໍ້ຄວາມຂໍ Key' ແລ້ວສົ່ງໃນ Discord #toe3k-app.";
            UiKit.showInfoSheet(this, "ແນະນຳການໃຊ້ງານ TOE3K", "3 ຂັ້ນຕອນງ່າຍໆກ່ອນເລີ່ມຂັບ", body, "ເລີ່ມໃຊ້ງານເລີຍ");
        } catch (Throwable ignored) {}
    }

    private void promptRuleForDomain(final String domain) {
        new AlertDialog.Builder(this)
                .setTitle("ຈັດການໂດເມນ")
                .setMessage(domain)
                .setPositiveButton("ບລັອກໂດເມນນີ້", (d, w) -> {
                    if (Blocklist.addCustomDomain(this, domain)) {
                        refreshCustomDomains();
                        refreshVpnRules();
                        updateUi();
                        Toast.makeText(this, "ເພີ່ມ " + domain + " ແລ້ວ", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Whitelist (ຍົກເວັ້ນ)", (d, w) -> {
                    if (!ProConfig.isPro(this)) {
                        showProSheet();
                        return;
                    }
                    if (Blocklist.addWhitelistDomain(this, domain)) {
                        refreshCustomDomains();
                        refreshVpnRules();
                        updateUi();
                        Toast.makeText(this, "ເພີ່ມ Whitelist: " + domain, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("ຍົກເລີກ", null)
                .show();
    }

    private View space(int dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this, dp)));
        return v;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Blocklist.load(this);
        applyHeroTheme(AdBlockVpnService.active);
        lastActiveState = AdBlockVpnService.active;
        syncCategorySwitches();
        refreshCustomDomains();
        refreshDnsModePills();
        GitHubUpdater.cleanupStaleApk(this);
        refreshUpdateVersionCard();
        updateGamepadUi();
        refreshGamepadMappingsList();
        syncGamepadStream();
        updateUi();
        GitHubUpdater.autoCheckIfDue(this, info -> {
            updateUi();
            if (info != null && info.updateAvailable && !info.tagName.equals(lastAlertedUpdateTag)) {
                lastAlertedUpdateTag = info.tagName;
                notifyNewVersion(info);
            }
        }, this::updateUi);
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }
}
