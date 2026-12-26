/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import sh.usaid.weather.data.RadarFetcher;
import sh.usaid.weather.data.RadarFetcher.RadarFrame;
import sh.usaid.weather.data.RadarFetcher.RadarManifest;
import sh.usaid.weather.data.WeatherRepository;
import sh.usaid.weather.haptics.WeatherHaptics;
import sh.usaid.weather.ui.RadarMapView;
import sh.usaid.weather.ui.UiIcons;

/**
 * Full-screen interactive animated precipitation radar (RainViewer past 2h + nowcast)
 * with zero-key Esri basemap + city labels, Material vector controls, and haptic scrubber ticks.
 */
public final class RadarActivity extends Activity {

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    private WeatherRepository repo;
    private WeatherHaptics haptics;
    private RadarMapView mapView;
    private TextView timeBadge;
    private ImageView playBtn;
    private SeekBar seekBar;

    private RadarManifest manifest;
    private int frameIndex = 0;
    private boolean playing = true;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!playing || manifest == null || manifest.frames.isEmpty()) return;
            frameIndex = (frameIndex + 1) % manifest.frames.size();
            applyFrame(frameIndex, false);
            long delay = (frameIndex == manifest.frames.size() - 1) ? 1500L : 850L;
            handler.postDelayed(this, delay);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new WeatherRepository(this);
        haptics = new WeatherHaptics(this);
        haptics.setEnabled(repo.isHapticsEnabled());

        String city = getIntent().getStringExtra(CityDetailActivity.EXTRA_NAME);
        double lat = getIntent().getDoubleExtra(CityDetailActivity.EXTRA_LAT, 47.6062);
        double lon = getIntent().getDoubleExtra(CityDetailActivity.EXTRA_LON, -122.3321);
        boolean dark = getIntent().getBooleanExtra("dark", true);

        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(0x00000000);
        w.setNavigationBarColor(0x00000000);

        FrameLayout root = new FrameLayout(this);

        mapView = new RadarMapView(this);
        mapView.configure(lat, lon, 7, dark, true, 0f);
        root.addView(mapView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Top floating header pill
        LinearLayout topPill = new LinearLayout(this);
        topPill.setOrientation(LinearLayout.HORIZONTAL);
        topPill.setGravity(Gravity.CENTER_VERTICAL);
        topPill.setPadding(dp(6), dp(4), dp(18), dp(4));
        GradientDrawable topBg = new GradientDrawable();
        topBg.setColor(0xDD11141A);
        topBg.setCornerRadius(dp(28));
        topPill.setBackground(topBg);

        ImageView back = UiIcons.iconButton(this, R.drawable.ic_arrow_back, 22, 40, 0xFFFFFFFF, "Back");
        back.setOnClickListener(v -> {
            haptics.playTick();
            finish();
        });
        topPill.addView(back);

        TextView title = new TextView(this);
        title.setText((city != null ? city : "Radar") + " \u00B7 Live Radar");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16));
        title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        title.setPadding(dp(4), 0, 0, 0);
        topPill.addView(title);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP | Gravity.START;
        topLp.setMargins(dp(16), dp(42), dp(16), 0);
        root.addView(topPill, topLp);

        // Zoom +/- buttons on right
        LinearLayout zoomCol = new LinearLayout(this);
        zoomCol.setOrientation(LinearLayout.VERTICAL);
        zoomCol.addView(makeRoundBtn(R.drawable.ic_add, "Zoom in", () -> {
            haptics.playTick();
            mapView.zoomIn();
        }));
        TextView spacer = new TextView(this);
        zoomCol.addView(spacer, new LinearLayout.LayoutParams(dp(1), dp(8)));
        zoomCol.addView(makeRoundBtn(R.drawable.ic_remove, "Zoom out", () -> {
            haptics.playTick();
            mapView.zoomOut();
        }));

        FrameLayout.LayoutParams zoomLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        zoomLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        zoomLp.rightMargin = dp(16);
        root.addView(zoomCol, zoomLp);

        // Bottom timeline scrubber card
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable ctrlBg = new GradientDrawable();
        ctrlBg.setColor(0xE611141A);
        ctrlBg.setCornerRadius(dp(26));
        controls.setBackground(ctrlBg);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        playBtn = UiIcons.iconButton(this, R.drawable.ic_pause, 22, 42, 0xFFFFFFFF, "Play or pause");
        GradientDrawable pBg = new GradientDrawable();
        pBg.setShape(GradientDrawable.OVAL);
        pBg.setColor(0xFF2B67F6);
        playBtn.setBackground(pBg);
        playBtn.setOnClickListener(v -> {
            haptics.playTick();
            playing = !playing;
            playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
            if (playing) handler.post(ticker);
            else handler.removeCallbacks(ticker);
        });
        row.addView(playBtn);

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && manifest != null && progress < manifest.frames.size()) {
                    frameIndex = progress;
                    applyFrame(progress, true);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                playing = false;
                playBtn.setImageResource(R.drawable.ic_play_arrow);
                handler.removeCallbacks(ticker);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.leftMargin = dp(10);
        row.addView(seekBar, sbLp);
        controls.addView(row);

        timeBadge = new TextView(this);
        timeBadge.setText("Loading radar frames...");
        timeBadge.setTextColor(0xFFD0D9E8);
        timeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        timeBadge.setGravity(Gravity.CENTER_HORIZONTAL);
        timeBadge.setPadding(0, dp(6), 0, 0);
        controls.addView(timeBadge);

        FrameLayout.LayoutParams ctrlLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        ctrlLp.gravity = Gravity.BOTTOM;
        ctrlLp.setMargins(dp(16), 0, dp(16), dp(26));
        root.addView(controls, ctrlLp);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(WindowInsets.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            topLp.topMargin = top + dp(10);
            topPill.setLayoutParams(topLp);
            ctrlLp.bottomMargin = bottom + dp(16);
            controls.setLayoutParams(ctrlLp);
            return insets;
        });

        setContentView(root);

        POOL.execute(() -> {
            RadarManifest m = RadarFetcher.fetchManifest();
            handler.post(() -> {
                manifest = m;
                List<RadarFrame> frames = m.frames;
                if (frames.isEmpty()) {
                    timeBadge.setText("Radar temporarily unavailable");
                    return;
                }
                seekBar.setMax(frames.size() - 1);
                frameIndex = frames.size() - 1;
                for (int i = frames.size() - 1; i >= 0; i--) {
                    if (!frames.get(i).isForecast) {
                        frameIndex = i;
                        break;
                    }
                }
                applyFrame(frameIndex, false);
                if (playing) handler.postDelayed(ticker, 1200);
            });
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (playing && manifest != null && !manifest.frames.isEmpty()) {
            handler.postDelayed(ticker, 650);
        }
    }

    private void applyFrame(int idx, boolean fromUser) {
        if (manifest == null || idx < 0 || idx >= manifest.frames.size()) return;
        RadarFrame f = manifest.frames.get(idx);
        mapView.setRadarFrame(manifest.host, f.path);
        seekBar.setProgress(idx);
        SimpleDateFormat fmt = new SimpleDateFormat("h:mm a", Locale.US);
        String tag = f.isForecast ? "Forecast" : "Radar";
        timeBadge.setText(tag + "  \u00B7  " + fmt.format(new Date(f.timeEpochSec * 1000L)));
        if (fromUser) haptics.playTick();
    }

    private ImageView makeRoundBtn(int iconRes, String desc, Runnable onClick) {
        ImageView iv = UiIcons.iconButton(this, iconRes, 22, 46, 0xFFFFFFFF, desc);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xDD11141A);
        iv.setBackground(bg);
        iv.setOnClickListener(v -> onClick.run());
        return iv;
    }

    private float sp(float baseSp) {
        return baseSp * repo.getTextScale();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
