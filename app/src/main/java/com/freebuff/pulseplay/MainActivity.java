package com.freebuff.pulseplay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MainActivity extends Activity {

    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_SOFT = 0xFFB9C2E6;
    private static final int COLOR_MUTED = 0xFF8E98C6;
    private static final int COLOR_LABEL = 0xFFAEB7DC;
    private static final int COLOR_DARK = 0xFF0B1026;
    private static final int COLOR_PANEL = 0x14FFFFFF;
    private static final int COLOR_STROKE = 0x24FFFFFF;
    private static final int REQUEST_PICK_AUDIO = 4107;
    private static final int AUDIO_ACCENT_1 = 0xFF5EEAD4;
    private static final int AUDIO_ACCENT_2 = 0xFF38BDF8;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final List<Song> songs = new ArrayList<>();
    private final List<TextView> chipViews = new ArrayList<>();

    /** A picked audio file and the beats found in it. */
    private static final class AudioTrackData {
        final Uri uri;
        final String name;
        final List<Beat> beats;
        final long durationMs;
        final int[] envelope;

        AudioTrackData(Uri uri, String name, List<Beat> beats, long durationMs, int[] envelope) {
            this.uri = uri;
            this.name = name;
            this.beats = beats;
            this.durationMs = durationMs;
            this.envelope = envelope == null ? new int[0] : envelope;
        }
    }

    private FrameLayout root;
    private ScrollView scrollView;
    private AuroraBackgroundView aurora;
    private VibeOrbView orb;
    private ProgressBarView progressBar;
    private IconButtonView prevBtn;
    private IconButtonView playBtn;
    private IconButtonView nextBtn;
    private IconButtonView stopBtn;
    private TextView titleView;
    private TextView composerView;
    private TextView timeView;
    private TextView speedValue;
    private TextView strengthValue;
    private TextView taglineView;
    private TextView badgeText;
    private View badgeDot;
    private TextView hintView;
    private SeekBar speedBar;
    private SeekBar strengthBar;
    private HorizontalScrollView chipScroll;
    private LinearLayout chipRow;
    private TextView trackCountView;
    private TextView audioNameView;
    private TextView audioInfoView;
    private TextView audioPickBtn;
    private View vibeRow;
    private TextView vibeBeatsChip;
    private TextView vibeMusicChip;

    private SongPlayer player;
    private AudioTrackData audioTrack;
    private Thread analysisThread;
    private AtomicBoolean analysisCancel;
    private int analysisToken = 0;
    private int songIndex = 0;
    private boolean finished = false;
    private boolean uiInitialized = false;
    private boolean resumed = false;
    private float speed = 1.0f;
    private float strength = 0.85f;
    private int audioVibeMode = SongPlayer.VIBE_MUSIC;

    private final SongPlayer.Listener playerListener = new SongPlayer.Listener() {
        @Override
        public void onStateChanged(SongPlayer.State state) {
            handleStateChanged(state);
        }

        @Override
        public void onNote(Song.NoteEvent note, int visualAmplitude) {
            if (note.rest) {
                orb.rest();
            } else {
                orb.pulse(visualAmplitude, note.name);
            }
        }

        @Override
        public void onBeat(float strength, int visualAmplitude) {
            String label = player != null && player.getAudioVibeMode() == SongPlayer.VIBE_MUSIC
                    ? "MUSIC" : "BEAT";
            orb.pulse(visualAmplitude, label);
        }

        @Override
        public void onFinished() {
            handleFinished();
        }

        @Override
        public void onError(String message) {
            Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (player == null || !player.isPlaying()) {
                return;
            }
            float p = player.getProgress();
            progressBar.setProgress(p);
            orb.setProgress(p);
            updateTimeLabel(p);
            uiHandler.postDelayed(this, 33L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setupWindow();
        songs.addAll(Songs.all());
        buildUi();
        player = new SongPlayer(this, playerListener);
        player.setSpeed(speed);
        configureAvailability();
        selectTrack(0, false);
    }

    // ---------------------------------------------------------------- window

    @SuppressWarnings("deprecation")
    private void setupWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Force decor creation first: getInsetsController() needs an installed decor view.
            window.getDecorView();
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
    }

    // ------------------------------------------------------------------- UI

    private void buildUi() {
        root = new FrameLayout(this);
        aurora = new AuroraBackgroundView(this);
        root.addView(aurora, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scrollView.setClipToPadding(false);
        root.addView(scrollView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        content.addView(buildHeader(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        orb = new VibeOrbView(this);
        orb.setOnClickListener(v -> onPlayPauseClicked());
        LinearLayout.LayoutParams orbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(252));
        orbLp.topMargin = dp(2);
        content.addView(orb, orbLp);

        content.addView(buildSongInfo(), wrapLp(dp(2)));
        content.addView(buildTransport(), wrapLp(dp(0)));
        content.addView(buildSliderPanel(), wrapLp(dp(8)));
        content.addView(buildAudioCard(), wrapLp(dp(10)));
        content.addView(buildTrackSection(), wrapLp(dp(14)));

        hintView = makeText("", 11f, COLOR_MUTED, Typeface.create("sans-serif", Typeface.NORMAL));
        hintView.setGravity(Gravity.CENTER);
        hintView.setLineSpacing(dp(2), 1f);
        content.addView(hintView, wrapLp(dp(12)));

        setContentView(root);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            applyInsets(top, bottom, left, right);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return WindowInsets.CONSUMED;
            }
            return insets.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);

        TextView appTitle = makeText("PulsePlay", 26f, COLOR_WHITE,
                Typeface.create("sans-serif", Typeface.BOLD));
        appTitle.setLetterSpacing(0.02f);
        appTitle.setSingleLine(true);
        titles.addView(appTitle);

        taglineView = makeText("FEEL THE MUSIC", 9.5f, 0xFFFFC857,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        taglineView.setLetterSpacing(0.30f);
        taglineView.setSingleLine(true);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = dp(1);
        titles.addView(taglineView, tagLp);

        header.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout badge = new LinearLayout(this);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(11), dp(7), dp(12), dp(7));
        badge.setBackground(rounded(0x14FFFFFF, 30f, 0x26FFFFFF, 1f));

        badgeDot = new View(this);
        badgeDot.setBackground(rounded(0xFF5EEAD4, 50f, 0, 0));
        badge.addView(badgeDot, new LinearLayout.LayoutParams(dp(7), dp(7)));

        badgeText = makeText("VIBRATOR READY", 9f, 0xFFE8ECFF,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badgeText.setLetterSpacing(0.10f);
        badgeText.setSingleLine(true);
        LinearLayout.LayoutParams badgeTextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeTextLp.leftMargin = dp(7);
        badge.addView(badgeText, badgeTextLp);

        header.addView(badge);
        return header;
    }

    private View buildSongInfo() {
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        titleView = makeText("", 23f, COLOR_WHITE, Typeface.create("sans-serif", Typeface.BOLD));
        titleView.setLetterSpacing(0.01f);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(titleView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        timeView = makeText("0:00 / 0:00", 12f, COLOR_SOFT,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        timeView.setFontFeatureSettings("tnum");
        timeView.setSingleLine(true);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        timeLp.leftMargin = dp(10);
        titleRow.addView(timeView, timeLp);
        info.addView(titleRow);

        composerView = makeText("", 10f, 0xFF9AA5D1,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        composerView.setLetterSpacing(0.18f);
        composerView.setSingleLine(true);
        composerView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams composerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        composerLp.topMargin = dp(1);
        info.addView(composerView, composerLp);

        progressBar = new ProgressBarView(this);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(24));
        progressLp.topMargin = dp(3);
        info.addView(progressBar, progressLp);
        return info;
    }

    private View buildTransport() {
        LinearLayout transport = new LinearLayout(this);
        transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.setGravity(Gravity.CENTER);

        prevBtn = new IconButtonView(this, IconButtonView.PREV, dp(48), false);
        playBtn = new IconButtonView(this, IconButtonView.PLAY, dp(82), true);
        nextBtn = new IconButtonView(this, IconButtonView.NEXT, dp(48), false);
        stopBtn = new IconButtonView(this, IconButtonView.STOP, dp(44), false);

        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        prevLp.rightMargin = dp(14);
        transport.addView(prevBtn, prevLp);

        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(82), dp(82));
        playLp.rightMargin = dp(14);
        transport.addView(playBtn, playLp);

        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        nextLp.rightMargin = dp(10);
        transport.addView(nextBtn, nextLp);

        transport.addView(stopBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        prevBtn.setOnClickListener(v -> skipSong(-1));
        playBtn.setOnClickListener(v -> onPlayPauseClicked());
        nextBtn.setOnClickListener(v -> skipSong(1));
        stopBtn.setOnClickListener(v -> onStopClicked());
        return transport;
    }

    private View buildSliderPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(10), dp(16), dp(8));
        panel.setBackground(rounded(COLOR_PANEL, 24f, COLOR_STROKE, 1f));

        LinearLayout speedHeader = new LinearLayout(this);
        speedHeader.setOrientation(LinearLayout.HORIZONTAL);
        speedHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView speedLabel = makeText("TEMPO", 9.5f, COLOR_LABEL,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        speedLabel.setLetterSpacing(0.20f);
        speedHeader.addView(speedLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        speedValue = makeText("1.0×", 13f, 0xFFFFC857, Typeface.create("sans-serif", Typeface.BOLD));
        speedValue.setFontFeatureSettings("tnum");
        speedHeader.addView(speedValue);
        panel.addView(speedHeader);

        speedBar = makeSeekBar(10);
        speedBar.setProgress(5);
        speedBar.setOnSeekBarChangeListener(new SeekAdapter() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                applySpeed(progress);
            }
        });
        panel.addView(speedBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34)));

        LinearLayout strengthHeader = new LinearLayout(this);
        strengthHeader.setOrientation(LinearLayout.HORIZONTAL);
        strengthHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView strengthLabel = makeText("STRENGTH", 9.5f, COLOR_LABEL,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        strengthLabel.setLetterSpacing(0.20f);
        strengthHeader.addView(strengthLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        strengthValue = makeText("85%", 13f, 0xFFFFC857, Typeface.create("sans-serif", Typeface.BOLD));
        strengthValue.setFontFeatureSettings("tnum");
        strengthHeader.addView(strengthValue);
        LinearLayout.LayoutParams strengthHeaderLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        strengthHeaderLp.topMargin = dp(2);
        panel.addView(strengthHeader, strengthHeaderLp);

        strengthBar = makeSeekBar(100);
        strengthBar.setProgress(85);
        strengthBar.setOnSeekBarChangeListener(new SeekAdapter() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                applyStrength(progress);
            }
        });
        panel.addView(strengthBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34)));
        panel.addView(buildVibeRow());
        return panel;
    }

    private View buildVibeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setVisibility(View.GONE);

        TextView label = makeText("VIBRATION", 9.5f, COLOR_LABEL,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setLetterSpacing(0.20f);
        row.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        vibeBeatsChip = makeText("BEATS", 10f, 0xFFE8ECFF, medium);
        vibeBeatsChip.setLetterSpacing(0.08f);
        vibeBeatsChip.setGravity(Gravity.CENTER);
        vibeBeatsChip.setSingleLine(true);
        vibeBeatsChip.setPadding(dp(14), 0, dp(14), 0);
        vibeBeatsChip.setClickable(true);
        vibeBeatsChip.setFocusable(true);
        vibeBeatsChip.setHapticFeedbackEnabled(false);
        vibeBeatsChip.setOnClickListener(v -> onVibeModeClicked(SongPlayer.VIBE_BEATS));
        LinearLayout.LayoutParams beatsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        beatsLp.leftMargin = dp(8);
        row.addView(vibeBeatsChip, beatsLp);

        vibeMusicChip = makeText("MUSIC", 10f, 0xFFE8ECFF, medium);
        vibeMusicChip.setLetterSpacing(0.08f);
        vibeMusicChip.setGravity(Gravity.CENTER);
        vibeMusicChip.setSingleLine(true);
        vibeMusicChip.setPadding(dp(14), 0, dp(14), 0);
        vibeMusicChip.setClickable(true);
        vibeMusicChip.setFocusable(true);
        vibeMusicChip.setHapticFeedbackEnabled(false);
        vibeMusicChip.setOnClickListener(v -> onVibeModeClicked(SongPlayer.VIBE_MUSIC));
        LinearLayout.LayoutParams musicLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        musicLp.leftMargin = dp(6);
        row.addView(vibeMusicChip, musicLp);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(2);
        row.setLayoutParams(rowLp);
        vibeRow = row;
        return row;
    }

    private View buildTrackSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = makeText("TRACKS", 9.5f, COLOR_LABEL,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setLetterSpacing(0.20f);
        header.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        trackCountView = makeText(songs.size() + " SONGS", 9.5f, 0xFF7F8BB5,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        trackCountView.setLetterSpacing(0.14f);
        header.addView(trackCountView);
        section.addView(header);

        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        chipScroll.setClipToPadding(false);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scrollLp.topMargin = dp(8);
        section.addView(chipScroll, scrollLp);

        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(0, 0, dp(10), 0);
        chipScroll.addView(chipRow, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));

        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        for (int i = 0; i < songs.size(); i++) {
            Song song = songs.get(i);
            TextView chip = makeText(song.title, 13f, 0xFFE8ECFF, medium);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(17), 0, dp(17), 0);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setHapticFeedbackEnabled(false);
            final int index = i;
            chip.setOnClickListener(v -> onChipClicked(index));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(42));
            lp.rightMargin = dp(10);
            chipRow.addView(chip, lp);
            chipViews.add(chip);
        }
        return section;
    }

    private View buildAudioCard() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(16), dp(11), dp(14), dp(11));
        panel.setBackground(rounded(COLOR_PANEL, 24f, COLOR_STROKE, 1f));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView label = makeText("YOUR MUSIC", 9.5f, COLOR_LABEL,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setLetterSpacing(0.20f);
        texts.addView(label);

        audioNameView = makeText("Turn your music into vibration", 13f, COLOR_WHITE,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        audioNameView.setSingleLine(true);
        audioNameView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(3);
        texts.addView(audioNameView, nameLp);

        audioInfoView = makeText("Pick an audio file. We follow its sound.", 10.5f, COLOR_MUTED,
                Typeface.create("sans-serif", Typeface.NORMAL));
        audioInfoView.setSingleLine(true);
        audioInfoView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = dp(2);
        texts.addView(audioInfoView, infoLp);

        panel.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        audioPickBtn = makeText("PICK FILE", 10f, COLOR_DARK,
                Typeface.create("sans-serif", Typeface.BOLD));
        audioPickBtn.setLetterSpacing(0.10f);
        audioPickBtn.setGravity(Gravity.CENTER);
        audioPickBtn.setSingleLine(true);
        audioPickBtn.setPadding(dp(13), 0, dp(13), 0);
        audioPickBtn.setBackground(roundedGradient(0xFFFFC857, 0xFFFF6B6B, 40f));
        audioPickBtn.setClickable(true);
        audioPickBtn.setFocusable(true);
        audioPickBtn.setHapticFeedbackEnabled(false);
        audioPickBtn.setOnClickListener(v -> onPickAudioClicked());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        btnLp.leftMargin = dp(10);
        panel.addView(audioPickBtn, btnLp);
        return panel;
    }

    private SeekBar makeSeekBar(int max) {
        SeekBar bar = new SeekBar(this);
        bar.setProgressDrawable(getResources().getDrawable(R.drawable.seek_track, getTheme()));
        bar.setThumb(getResources().getDrawable(R.drawable.seek_thumb, getTheme()));
        bar.setSplitTrack(false);
        bar.setMax(max);
        bar.setPadding(dp(10), 0, dp(10), 0);
        bar.setMinimumHeight(dp(34));
        bar.setProgressTintList(ColorStateList.valueOf(0xFFFFC857));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x40FFFFFF));
        bar.setThumbTintList(ColorStateList.valueOf(COLOR_WHITE));
        bar.setHapticFeedbackEnabled(false);
        return bar;
    }

    private TextView makeText(String text, float sizeSp, int color, Typeface typeface) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
        return view;
    }

    private LinearLayout.LayoutParams wrapLp(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        return lp;
    }

    private GradientDrawable rounded(int fill, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0f) {
            drawable.setStroke(Math.max(1, dp(strokeDp)), stroke);
        }
        return drawable;
    }

    private GradientDrawable roundedGradient(int color1, int color2, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{color1, color2});
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private void applyInsets(int top, int bottom, int left, int right) {
        // Keep the header clear of the status bar even if the first inset pass arrives before
        // the system bars are ready.
        int statusBarRes = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int statusBarHeight = statusBarRes > 0
                ? getResources().getDimensionPixelSize(statusBarRes)
                : dp(24);
        int safeTop = Math.max(top, statusBarHeight);
        scrollView.setPadding(
                left + dp(22),
                safeTop + dp(6),
                right + dp(22),
                bottom + dp(18));
    }

    // ----------------------------------------------------------- audio picker

    private void onPickAudioClicked() {
        if (audioPickBtn != null && !audioPickBtn.isEnabled()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        try {
            startActivityForResult(intent, REQUEST_PICK_AUDIO);
        } catch (Throwable t) {
            audioInfoView.setText("No file picker is available on this phone.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_AUDIO || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        try {
            int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (flags != 0) {
                getContentResolver().takePersistableUriPermission(uri, flags);
            }
        } catch (Throwable ignored) {
            // Some file providers do not offer a persistable grant. The grant still works now.
        }
        startAnalysis(uri, queryDisplayName(uri));
    }

    private String queryDisplayName(Uri uri) {
        String name = null;
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    name = cursor.getString(column);
                }
            }
        } catch (Throwable ignored) {
        }
        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment();
            if (name == null) {
                name = "Audio file";
            }
            int slash = name.lastIndexOf('/');
            if (slash >= 0) {
                name = name.substring(slash + 1);
            }
        }
        return name;
    }

    private void startAnalysis(final Uri uri, final String name) {
        cancelAnalysis();
        final AtomicBoolean cancel = new AtomicBoolean(false);
        analysisCancel = cancel;
        final int token = ++analysisToken;
        final Context appContext = getApplicationContext();

        audioNameView.setText("Listening for beats…");
        audioInfoView.setText("Reading audio");
        setAnalyzingUi(true);

        analysisThread = new Thread(() -> {
            BeatAnalyzer.Result result = BeatAnalyzer.analyze(appContext, uri, percent -> {
                runOnUiThread(() -> {
                    if (token != analysisToken || isFinishing()) {
                        return;
                    }
                    audioInfoView.setText("Finding beats… " + percent + "%");
                });
            }, cancel);
            runOnUiThread(() -> {
                if (token != analysisToken) {
                    return;
                }
                analysisThread = null;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                handleAnalysisResult(uri, name, result);
            });
        }, "pulseplay-beat-analysis");
        analysisThread.start();
    }

    private void cancelAnalysis() {
        if (analysisCancel != null) {
            analysisCancel.set(true);
        }
        if (analysisThread != null) {
            analysisThread.interrupt();
            analysisThread = null;
        }
        analysisToken++;
    }

    private void handleAnalysisResult(Uri uri, String name, BeatAnalyzer.Result result) {
        if (result.cancelled) {
            return;
        }
        if (result.error != null) {
            setAnalyzingUi(false);
            audioNameView.setText("Could not use this file");
            audioInfoView.setText(result.error);
            Toast.makeText(this, result.error, Toast.LENGTH_LONG).show();
            return;
        }
        int[] envelope = result.envelope == null ? new int[0] : result.envelope;
        boolean hasSound = false;
        for (int value : envelope) {
            if (value > 0) {
                hasSound = true;
                break;
            }
        }
        if (result.beats.size() < 4 && !hasSound) {
            setAnalyzingUi(false);
            audioNameView.setText("Could not use this file");
            audioInfoView.setText("This file has no sound to vibrate.");
            Toast.makeText(this, "This file has no sound to vibrate.", Toast.LENGTH_LONG).show();
            return;
        }
        AudioTrackData data = new AudioTrackData(uri, name, result.beats, result.durationMs,
                envelope);
        loadAudioTrack(data);
    }

    private void loadAudioTrack(AudioTrackData data) {
        audioTrack = data;
        if (chipViews.size() <= songs.size()) {
            addAudioChip();
        }
        if (trackCountView != null) {
            trackCountView.setText((songs.size() + 1) + " TRACKS");
        }
        audioNameView.setText(data.name);
        setAnalyzingUi(false);
        selectTrack(songs.size(), true);
    }

    private void addAudioChip() {
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        TextView chip = makeText("Your audio", 13f, 0xFFE8ECFF, medium);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(17), 0, dp(17), 0);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setHapticFeedbackEnabled(false);
        final int index = songs.size();
        chip.setOnClickListener(v -> onChipClicked(index));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(42));
        lp.rightMargin = dp(10);
        chipRow.addView(chip, lp);
        chipViews.add(chip);
    }

    private void setAnalyzingUi(boolean analyzing) {
        if (audioPickBtn == null) {
            return;
        }
        audioPickBtn.setEnabled(!analyzing);
        audioPickBtn.setAlpha(analyzing ? 0.55f : 1f);
        audioPickBtn.setText(analyzing ? "WORKING" : (audioTrack == null ? "PICK FILE" : "CHANGE"));
    }

    private boolean isAudioSelected() {
        return audioTrack != null && songIndex == songs.size();
    }

    private void setTempoEnabled(boolean enabled) {
        if (speedBar == null || speedValue == null) {
            return;
        }
        speedBar.setEnabled(enabled);
        speedBar.setAlpha(enabled ? 1f : 0.4f);
        if (enabled) {
            applySpeed(speedBar.getProgress());
        } else {
            speedValue.setText("FIXED");
            speedValue.setTextColor(COLOR_MUTED);
        }
    }

    private void updateHint() {
        if (hintView == null || player == null) {
            return;
        }
        if (!player.hasVibrator()) {
            hintView.setText("This phone has no vibration motor, so tracks cannot be played.");
        } else if (isAudioSelected()) {
            if (audioVibeMode == SongPlayer.VIBE_MUSIC) {
                hintView.setText("The vibration follows the whole song, not just the beat. Put the phone on a table to make it louder.");
            } else {
                hintView.setText("Each beat of your audio makes one pulse. Tempo is fixed so the pulses stay on the beat.");
            }
        } else {
            hintView.setText("Tap the orb to play or pause. If nothing vibrates, check that vibration is on in your phone settings.");
        }
    }

    // ------------------------------------------------------------- behavior

    private void configureAvailability() {
        boolean hasVibrator = player.hasVibrator();
        if (hasVibrator) {
            badgeText.setText("VIBRATOR READY");
            badgeText.setTextColor(0xFFE8ECFF);
            badgeDot.setBackground(rounded(0xFF5EEAD4, 50f, 0, 0));
            hintView.setText("Tap the orb to play or pause. If nothing vibrates, check that vibration is on in your phone settings.");
        } else {
            badgeText.setText("NO VIBRATOR");
            badgeText.setTextColor(0xFFFFD7DE);
            badgeDot.setBackground(rounded(0xFFFF6B81, 50f, 0, 0));
            playBtn.setEnabled(false);
            playBtn.setAlpha(0.4f);
            stopBtn.setEnabled(false);
            stopBtn.setAlpha(0.4f);
            orb.setEnabled(false);
            orb.setAlpha(0.8f);
            hintView.setText("This phone has no vibration motor, so tracks cannot be played.");
        }

        boolean adjustable = hasVibrator && player.hasAmplitudeControl();
        strengthBar.setEnabled(adjustable);
        if (adjustable) {
            strengthBar.setAlpha(1f);
            applyStrength(strengthBar.getProgress());
        } else {
            strengthBar.setAlpha(0.4f);
            strengthValue.setText("FIXED");
            strengthValue.setTextColor(COLOR_MUTED);
            player.setStrength(Math.max(0.03f, strength));
        }
        updateHint();
    }

    private void applyAccentUi(boolean snap) {
        int color1;
        int color2;
        if (isAudioSelected()) {
            color1 = AUDIO_ACCENT_1;
            color2 = AUDIO_ACCENT_2;
        } else {
            Song song = songs.get(Math.min(songIndex, songs.size() - 1));
            color1 = song.accent1;
            color2 = song.accent2;
        }
        orb.setAccentColors(color1, color2, snap);
        aurora.setAccentColors(color1, color2, snap);
        progressBar.setColors(color1, color2);
        playBtn.setAccentColors(color1, color2);
        taglineView.setTextColor(color1);
        if (speedBar.isEnabled()) {
            speedValue.setTextColor(color1);
        } else {
            speedValue.setTextColor(COLOR_MUTED);
        }
        if (strengthBar.isEnabled()) {
            strengthValue.setTextColor(color1);
        }
        speedBar.setProgressTintList(ColorStateList.valueOf(color1));
        strengthBar.setProgressTintList(ColorStateList.valueOf(color1));
        if (audioPickBtn != null) {
            audioPickBtn.setBackground(roundedGradient(color1, color2, 40f));
        }
        refreshChips();
    }

    private void refreshChips() {
        Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        for (int i = 0; i < chipViews.size(); i++) {
            TextView chip = chipViews.get(i);
            boolean selected = i == songIndex;
            int c1;
            int c2;
            if (i < songs.size()) {
                Song song = songs.get(i);
                c1 = song.accent1;
                c2 = song.accent2;
            } else {
                c1 = AUDIO_ACCENT_1;
                c2 = AUDIO_ACCENT_2;
            }
            if (selected) {
                chip.setBackground(roundedGradient(c1, c2, 40f));
                chip.setTextColor(COLOR_DARK);
                chip.setTypeface(bold);
                chip.setSelected(true);
            } else {
                chip.setBackground(rounded(0x14FFFFFF, 40f, COLOR_STROKE, 1f));
                chip.setTextColor(0xFFE8ECFF);
                chip.setTypeface(medium);
                chip.setSelected(false);
            }
        }
    }

    private void selectTrack(int index, boolean autoPlay) {
        player.stop();
        int total = songs.size() + (audioTrack != null ? 1 : 0);
        if (total <= 0) {
            return;
        }
        int target = ((index % total) + total) % total;
        if (audioTrack != null && target >= songs.size()) {
            selectAudioTrack(autoPlay);
            return;
        }
        songIndex = target;
        Song song = songs.get(songIndex);
        player.setSong(song);
        finished = false;

        titleView.setText(song.title);
        composerView.setText(song.composer.toUpperCase(Locale.getDefault()));
        progressBar.setProgress(0f);
        orb.setProgress(0f);
        orb.setState(VibeOrbView.State.READY);
        playBtn.setIcon(IconButtonView.PLAY);
        setTempoEnabled(true);
        updateVibeModeUi();
        applyAccentUi(!uiInitialized);
        uiInitialized = true;
        updateHint();
        updateTimeLabel(0f);
        scrollChipIntoView(songIndex);

        if (autoPlay && resumed && player.hasVibrator()) {
            player.play();
        }
    }

    private void selectAudioTrack(boolean autoPlay) {
        if (audioTrack == null) {
            return;
        }
        songIndex = songs.size();
        boolean canBeats = audioTrack.beats.size() >= 4;
        if (!canBeats) {
            audioVibeMode = SongPlayer.VIBE_MUSIC;
        }
        player.setAudioVibeMode(audioVibeMode);
        player.setAudioTrack(audioTrack.uri, audioTrack.beats, audioTrack.durationMs,
                audioTrack.envelope);
        finished = false;

        titleView.setText(audioTrack.name);
        progressBar.setProgress(0f);
        orb.setProgress(0f);
        orb.setState(VibeOrbView.State.READY);
        playBtn.setIcon(IconButtonView.PLAY);
        setTempoEnabled(false);
        applyAccentUi(!uiInitialized);
        uiInitialized = true;
        updateAudioLabels();
        updateTimeLabel(0f);
        scrollChipIntoView(songIndex);

        if (autoPlay && resumed && player.hasVibrator()) {
            player.play();
        }
    }

    private void scrollChipIntoView(final int index) {
        if (index < 0 || index >= chipViews.size()) {
            return;
        }
        final TextView chip = chipViews.get(index);
        chipScroll.post(() -> {
            int max = Math.max(0, chipRow.getWidth() - chipScroll.getWidth());
            int target = chip.getLeft() - dp(6);
            if (index == 0) {
                target = 0;
            } else if (index == chipViews.size() - 1) {
                target = max;
            }
            chipScroll.smoothScrollTo(Math.max(0, Math.min(max, target)), 0);
        });
    }

    private void updateAudioLabels() {
        if (audioTrack == null) {
            return;
        }
        boolean music = audioVibeMode == SongPlayer.VIBE_MUSIC;
        String time = formatTime(audioTrack.durationMs / 1000.0);
        composerView.setText(music
                ? "YOUR AUDIO · FULL MUSIC"
                : "YOUR AUDIO · " + audioTrack.beats.size() + " BEATS");
        audioInfoView.setText(music
                ? "Full music · " + time
                : audioTrack.beats.size() + " beats · " + time);
        orb.setMainText(music ? "MUSIC" : "BEAT");
        updateVibeModeUi();
        updateHint();
    }

    private void updateVibeModeUi() {
        if (vibeRow == null) {
            return;
        }
        boolean audio = isAudioSelected();
        vibeRow.setVisibility(audio ? View.VISIBLE : View.GONE);
        if (!audio) {
            return;
        }
        boolean canBeats = audioTrack != null && audioTrack.beats.size() >= 4;
        if (!canBeats) {
            audioVibeMode = SongPlayer.VIBE_MUSIC;
        }
        styleVibeChip(vibeBeatsChip, audioVibeMode == SongPlayer.VIBE_BEATS, canBeats);
        styleVibeChip(vibeMusicChip, audioVibeMode == SongPlayer.VIBE_MUSIC, true);
    }

    private void styleVibeChip(TextView chip, boolean selected, boolean enabled) {
        if (chip == null) {
            return;
        }
        chip.setEnabled(enabled);
        chip.setAlpha(enabled ? 1f : 0.35f);
        if (selected) {
            chip.setBackground(roundedGradient(AUDIO_ACCENT_1, AUDIO_ACCENT_2, 40f));
            chip.setTextColor(COLOR_DARK);
            chip.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        } else {
            chip.setBackground(rounded(0x14FFFFFF, 40f, COLOR_STROKE, 1f));
            chip.setTextColor(0xFFE8ECFF);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
    }

    private void onVibeModeClicked(int mode) {
        if (!isAudioSelected()) {
            return;
        }
        if (mode == SongPlayer.VIBE_BEATS
                && (audioTrack == null || audioTrack.beats.size() < 4)) {
            Toast.makeText(this, "No clear beat found in this file.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (audioVibeMode == mode) {
            return;
        }
        audioVibeMode = mode;
        if (player != null) {
            player.setAudioVibeMode(mode);
        }
        updateAudioLabels();
    }

    private void applySpeed(int progress) {
        speed = 0.5f + 0.1f * progress;
        speedValue.setText(String.format(Locale.US, "%.1f×", speed));
        if (player == null) {
            return;
        }
        player.setSpeed(speed);
        if (finished) {
            updateTimeLabel(1f);
        } else {
            updateTimeLabel(player.getProgress());
        }
    }

    private void applyStrength(int progress) {
        strength = progress / 100f;
        strengthValue.setText(progress + "%");
        if (player != null) {
            player.setStrength(Math.max(0.03f, strength));
        }
    }

    private void onChipClicked(int index) {
        if (index == songIndex) {
            if (!player.hasVibrator()) {
                return;
            }
            if (player.isPlaying()) {
                player.pause();
            } else {
                finished = false;
                player.play();
            }
            return;
        }
        selectTrack(index, true);
    }

    private void onPlayPauseClicked() {
        if (!player.hasVibrator()) {
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            return;
        }
        if (finished) {
            finished = false;
            progressBar.setProgress(0f);
            orb.setProgress(0f);
        }
        player.play();
    }

    private void onStopClicked() {
        if (!player.hasVibrator()) {
            return;
        }
        if (player.getState() == SongPlayer.State.STOPPED) {
            finished = false;
            playBtn.setIcon(IconButtonView.PLAY);
            orb.setState(VibeOrbView.State.READY);
            orb.setProgress(0f);
            progressBar.setProgress(0f);
            updateTimeLabel(0f);
        } else {
            player.stop();
        }
    }

    private void skipSong(int delta) {
        boolean wasPlaying = player.isPlaying();
        selectTrack(songIndex + delta, wasPlaying);
    }

    private void handleStateChanged(SongPlayer.State state) {
        float progress = player.getProgress();
        switch (state) {
            case PLAYING:
                finished = false;
                playBtn.setIcon(IconButtonView.PAUSE);
                orb.setState(VibeOrbView.State.PLAYING);
                if (isAudioSelected()) {
                    orb.setMainText(audioVibeMode == SongPlayer.VIBE_MUSIC ? "MUSIC" : "BEAT");
                }
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                progressBar.setProgress(progress);
                orb.setProgress(progress);
                updateTimeLabel(progress);
                startTicker();
                break;
            case PAUSED:
                playBtn.setIcon(IconButtonView.PLAY);
                orb.setState(VibeOrbView.State.PAUSED);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                stopTicker();
                progressBar.setProgress(progress);
                orb.setProgress(progress);
                updateTimeLabel(progress);
                break;
            case STOPPED:
            default:
                finished = false;
                playBtn.setIcon(IconButtonView.PLAY);
                orb.setState(VibeOrbView.State.READY);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                stopTicker();
                progressBar.setProgress(0f);
                orb.setProgress(0f);
                updateTimeLabel(0f);
                break;
        }
    }

    private void handleFinished() {
        finished = true;
        stopTicker();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        playBtn.setIcon(IconButtonView.PLAY);
        orb.setState(VibeOrbView.State.FINISHED);
        orb.setProgress(1f);
        progressBar.setProgress(1f);
        updateTimeLabel(1f);
    }

    private void updateTimeLabel(float fraction) {
        double total = player == null ? 0.0 : player.getTotalSeconds();
        double clamped = finished ? 1.0 : Math.max(0.0, Math.min(1.0, fraction));
        timeView.setText(formatTime(total * clamped) + " / " + formatTime(total));
    }

    private static String formatTime(double seconds) {
        int total = (int) Math.max(0, Math.round(seconds));
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60);
    }

    private void startTicker() {
        uiHandler.removeCallbacks(ticker);
        uiHandler.post(ticker);
    }

    private void stopTicker() {
        uiHandler.removeCallbacks(ticker);
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        orb.setAnimating(true);
        aurora.setAnimating(true);
        if (root != null) {
            root.requestApplyInsets();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && root != null) {
            root.requestApplyInsets();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (player != null && player.isPlaying()) {
            player.pause();
        }
        stopTicker();
        orb.setAnimating(false);
        aurora.setAnimating(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelAnalysis();
        uiHandler.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
        }
    }

    private abstract static class SeekAdapter implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}
