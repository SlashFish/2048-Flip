package com.aurora.game2048;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 单 View 自绘的 2048 界面：所有布局、配色、动效都在 Canvas 上完成，
 * 这样内外屏任意窗口尺寸都能保持同一套视觉语言，并且动画时序完全可控。
 */
public class GameView extends View {

    // ---------------------------------------------------------------- 动效时长
    private static final long SLIDE_MS = 88;
    private static final long POP_MS = 104;
    private static final long SPAWN_MS = 112;
    /** 位移 + 新牌弹出都基本落定，此时允许下一步立刻接上（大跳只会差 1%，看不出来） */
    private static final long INPUT_READY_MS = SLIDE_MS + (long) (SPAWN_MS * 0.72f);
    private static final long MOVE_MS = SLIDE_MS + Math.max(POP_MS, SPAWN_MS);
    /** 预输入的有效时长：手指抬起后超过这个时间就不再补发，避免“迟到的”滑动 */
    private static final long PENDING_TTL_MS = 520;
    private static final long INTRO_MS = 520;
    private static final long OVERLAY_IN_MS = 260;
    private static final long SCORE_POP_MS = 280;
    private static final long SCORE_ROLL_MS = 380;
    private static final long TOAST_MS = 1100;

    // ---------------------------------------------------------------- 主题 / 背景
    private static final int THEME_SYSTEM = 0, THEME_LIGHT = 1, THEME_DARK = 2;
    private static final int BG_STARS = 0, BG_SOLID = 1;

    private static final int ACCENT_A = 0xFF6C8CFF;
    private static final int ACCENT_B = 0xFFA06BFF;

    /**
     * [顶部渐变, 底部渐变, 数字颜色]
     * 2 与 4 特意拉开色相：2 是中性石板灰，4 是青绿，不会看混。
     */
    private static final int[][] TILES_DARK = {
            {0xFF59647F, 0xFF4A546E, 0xFFE8EDFF}, // 2
            {0xFF2E7F88, 0xFF24686F, 0xFFEAFDFF}, // 4
            {0xFF3E86DE, 0xFF2F72C6, 0xFFFFFFFF}, // 8
            {0xFF4E6FE4, 0xFF3F5FD2, 0xFFFFFFFF}, // 16
            {0xFF6F62E9, 0xFF5D51D6, 0xFFFFFFFF}, // 32
            {0xFF8F5AE2, 0xFF7C4ACE, 0xFFFFFFFF}, // 64
            {0xFFA257DD, 0xFF8E49C9, 0xFFFFFFFF}, // 128
            {0xFFC44CCC, 0xFFAF40B4, 0xFFFFFFFF}, // 256
            {0xFFE0529C, 0xFFCA4586, 0xFFFFFFFF}, // 512
            {0xFFF26D74, 0xFFDB5A61, 0xFFFFFFFF}, // 1024
            {0xFFFFB34A, 0xFFF49E2C, 0xFF4A2A00}, // 2048
            {0xFFFFD46B, 0xFFFFC247, 0xFF4A2A00}, // 4096
            {0xFF8DEBC8, 0xFF6ED8B2, 0xFF0E3A2E}, // 8192
    };

    private static final int[][] TILES_LIGHT = {
            {0xFFF5EDE4, 0xFFE7DBD0, 0xFF6B6157}, // 2    灰米
            {0xFFEFDAB0, 0xFFDCC59A, 0xFF6B6157}, // 4    黄米（明显更暖，和 2 拉得开）
            {0xFFF7BE8B, 0xFFE9A163, 0xFFFCF8F2}, // 8
            {0xFFF7A577, 0xFFE8864F, 0xFFFCF8F2}, // 16
            {0xFFF88E74, 0xFFE96C4C, 0xFFFCF8F2}, // 32
            {0xFFF87355, 0xFFE84D2A, 0xFFFCF8F2}, // 64
            {0xFFF2DA88, 0xFFE4C25A, 0xFF5A4410}, // 128
            {0xFFF2D778, 0xFFE4BE48, 0xFF5A4410}, // 256
            {0xFFF2D368, 0xFFE4BA38, 0xFF5A4410}, // 512
            {0xFFF2D058, 0xFFE4B627, 0xFF5A4410}, // 1024
            {0xFFF3CD46, 0xFFE4B217, 0xFF5A3A00}, // 2048
            {0xFF5E574B, 0xFF474037, 0xFFFBF7EE}, // 4096
            {0xFF403B34, 0xFF2F2B25, 0xFFFBF7EE}, // 8192
    };

    // ---------------------------------------------------------------- 核心对象
    private final GameLogic logic = new GameLogic();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint tileText = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface tfBold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface tfMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface tfLight = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final RectF rect = new RectF();
    private final RectF boardRect = new RectF();
    private final RectF scoreRect = new RectF();
    private final RectF bestRect = new RectF();
    private final RectF undoRect = new RectF();
    private final RectF newRect = new RectF();
    private final RectF overlayCard = new RectF();
    private final RectF overlayPrimary = new RectF();
    private final RectF overlaySecondary = new RectF();
    private final Path path = new Path();
    private final Path clipPath = new Path();
    private final Path occluder = new Path();

    private final Map<Integer, LinearGradient> shaderCache = new HashMap<>();
    private final Map<Integer, Shader> highlightCache = new HashMap<>();
    private final Map<Integer, Shader> glossCache = new HashMap<>();
    private final Map<Integer, Shader> bottomCache = new HashMap<>();
    private float shaderSize = -1f;
    private Shader bgShader;
    private Shader glowA;
    private Shader glowB;
    private Shader overlayCardShader;
    private Shader titleShader;
    private Shader panelShader;
    private Shader boardGlow;
    private Shader auroraA;
    private Shader auroraB;
    private Shader auroraC;
    private Shader rimShader;
    private Shader glossShader;
    private Shader sweepShader;
    private float auroraRadius;

    // 背景点阵与星点（尺寸变化时重建）
    private float[] dotPoints = new float[0];
    private final float[] starX = new float[64];
    private final float[] starY = new float[64];
    private final float[] starPhase = new float[64];
    private final float[] starR = new float[64];

    // 抖动噪点：8bit 屏幕上渐变必然量化出横向色带，叠一层静态微噪点把台阶打散
    private Bitmap ditherBmp;
    private final Paint ditherPaint = new Paint();
    private final PorterDuffColorFilter ditherWhite =
            new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
    private final PorterDuffColorFilter ditherBlack =
            new PorterDuffColorFilter(0xFF000000, PorterDuff.Mode.SRC_IN);

    // 得分滚动
    private int scoreFrom;
    private long scoreRollStart;

    private SharedPreferences prefs;
    private int best;
    private float density = 3f;
    private float scaledDensity = 3f;
    private int insetTop, insetBottom;
    /**
     * 底部系统手势区高度（px）：从这一条带内起手的触摸属于「上滑回桌面 / 切换任务」，
     * 游戏一律不参与，避免系统手势被当成一步上滑。
     */
    private int gestureBottom, gestureLeft, gestureRight;
    private float sysGuardTop = Float.MAX_VALUE;
    private float sysGuardLeft = -1f, sysGuardRight = Float.MAX_VALUE;
    private boolean compact;
    private boolean hideFooter;
    private boolean hideTitle;

    // ---------------------------------------------------------------- 主题状态
    private int themeMode = THEME_SYSTEM;
    private int bgMode = BG_STARS;
    private boolean haptics = true;
    private boolean night = true;
    private Runnable themeListener;
    private int[][] tileStyle = TILES_DARK;
    private int bgTop, bgMid, bgBottom, bgSolid;
    private int txtPrimary, txtSecondary, txtTertiary;
    private int boardPanel, cellSlot, slotLineTop, slotLineBottom;
    private int hintColor, linkColor;
    private int overlayTop, overlayBottom;
    private int sheetFill, sheetLine, sheetTitle, sheetLabel;
    private int segTrack, segLine, segText, segTextOn;
    private int secondaryFill, secondaryLine, secondaryText, secondaryTextOff;
    private int toastBg, toastTextColor;
    private float glowScale = 1f;

    // ---------------------------------------------------------------- 设置面板
    private boolean settingsOpen;
    private long settingsStart;
    private final RectF sheetRect = new RectF();
    private final RectF sheetClose = new RectF();
    private final RectF[] bgSeg = {new RectF(), new RectF()};
    private final RectF[] themeSeg = {new RectF(), new RectF(), new RectF()};
    private final RectF[] hapticSeg = {new RectF(), new RectF()};
    private int pressedSeg; // 1=背景左 2=背景右 3..5=主题
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable longPressRunnable;
    private boolean longPressFired;
    private float downRawX, downRawY;

    // ---------------------------------------------------------------- 布局尺寸
    private float contentLeft, contentRight, contentTop, contentBottom;
    private float headerTop, headerHeight, titleBaseline, titleSize, titleWidth;
    private float subtitleBaseline, subtitleSize;
    private float boardGap, cellGap, cellSize, boardPad, tileRadius;
    private float footerTop, footerHeight;
    private float btnHeight;
    private boolean layoutReady;

    // ---------------------------------------------------------------- 动画状态
    private int[] prevBoard = new int[GameLogic.CELLS];
    private final boolean[] prevMoving = new boolean[GameLogic.CELLS];
    private final boolean[] mergeMask = new boolean[GameLogic.CELLS];
    private final boolean[] spawnMask = new boolean[GameLogic.CELLS];
    private List<GameLogic.Slide> slides = new ArrayList<>();
    private boolean animating;
    private long animStart;
    private long introStart;
    private long scorePopStart;
    private long overlayStart;
    private int overlayMode; // 0 无 1 结束 2 胜利
    private boolean winShown;
    private boolean winPending;
    private String toastText;
    private long toastStart;
    private final ArrayDeque<Snapshot> undoStack = new ArrayDeque<>();

    // ---------------------------------------------------------------- 触控
    private float downX, downY, lastX, lastY;
    private boolean gestureConsumed;
    private boolean tracking;
    /** 预输入缓冲：动画进行中最多记住两步（约 400ms 的量），动画收尾立刻接上。
     *  只缓冲两步而不是无限队列，既跟手又不会“划一下就自动到底”。 */
    private final ArrayDeque<Integer> pendingDirs = new ArrayDeque<>();
    private long pendingAt;
    private float touchSlop;
    private int pressedButton; // 1=撤销 2=新局 3=弹窗主按钮 4=弹窗次按钮 5=胜利继续

    private static final class Snapshot {
        final int[] cells;
        final int score;

        Snapshot(int[] cells, int score) {
            this.cells = cells;
            this.score = score;
        }
    }

    public GameView(Context context) {
        this(context, null);
    }

    public GameView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        prefs = context.getSharedPreferences("aurora2048", Context.MODE_PRIVATE);
        best = prefs.getInt("best", 0);
        themeMode = prefs.getInt("themeMode", THEME_SYSTEM);
        bgMode = prefs.getInt("bgMode", BG_STARS);
        haptics = prefs.getBoolean("haptics", true);
        applyTheme(false);

        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1f));

        titlePaint.setTypeface(tfLight);
        label.setTypeface(tfMedium);
        tileText.setTypeface(tfBold);

        setFocusable(true);
        setOnApplyWindowInsetsListener(new OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                readInsets(insets);
                relayout();
                invalidate();
                return insets;
            }
        });

        logic.reset();
        restoreSession();
        introStart = now();
        buildDither();
    }

    /**
     * 静态抖动噪点。屏幕只有 8bit 色深，横跨整屏的线性渐变必然被量化成一圈圈色带；
     * 在背景层上叠一层幅度约 ±6/255 的随机噪声，相当于有序抖动，肉眼看不到颗粒，
     * 但色阶之间不再有硬台阶。纹理只生成一次，尺寸固定、不平铺缩放，不会闪烁。
     */
    private void buildDither() {
        if (ditherBmp != null) return;
        // 128 是 2 的幂：部分 GPU 对非 POT 纹理的 REPEAT 平铺支持不佳
        final int n = 128;
        int[] px = new int[n * n];
        java.util.Random rnd = new java.util.Random(0x2048BEEFL);
        for (int i = 0; i < px.length; i++) {
            // 纯白 + 随机 alpha，绘制时再用 paint alpha 压到很小的幅度
            px[i] = (rnd.nextInt(256) << 24) | 0x00FFFFFF;
        }
        ditherBmp = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        BitmapShader shader = new BitmapShader(ditherBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        ditherPaint.setShader(shader);
        ditherPaint.setStyle(Paint.Style.FILL);
        ditherPaint.setFilterBitmap(false);
        ditherPaint.setAntiAlias(false);
    }

    private void drawDither(Canvas canvas) {
        if (ditherBmp == null) return;
        // 深色背景叠一层白噪点（提亮），浅色背景叠黑噪点（压暗），
        // 两边都只动 ±7~9 级，肉眼是"细腻"而不是"颗粒"。
        ditherPaint.setColorFilter(night ? ditherWhite : ditherBlack);
        ditherPaint.setAlpha(night ? 12 : 10);
        canvas.drawRect(0, 0, getWidth(), getHeight(), ditherPaint);
    }

    // ---------------------------------------------------------------- 生命周期 / 存档

    /** 每次有效操作后落盘，进程被杀也能接着玩。 */
    public void persistSession() {
        persistSession(false);
    }

    public void persistSession(boolean commit) {
        StringBuilder sb = new StringBuilder(48);
        int[] cells = logic.copyCells();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(cells[i]);
        }
        SharedPreferences.Editor e = prefs.edit()
                .putString("cells", sb.toString())
                .putInt("score", logic.getScore())
                .putInt("best", best)
                .putBoolean("winShown", winShown);
        if (commit) e.commit(); else e.apply();
    }

    private void restoreSession() {
        String raw = prefs.getString("cells", null);
        if (raw == null) return;
        String[] parts = raw.split(",");
        if (parts.length != GameLogic.CELLS) return;
        int[] cells = new int[GameLogic.CELLS];
        int sum = 0;
        for (int i = 0; i < parts.length; i++) {
            try {
                cells[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ex) {
                return;
            }
            sum += cells[i];
        }
        if (sum == 0) return; // 新局尚未落盘，保持初始状态
        logic.restore(cells, prefs.getInt("score", 0));
        winShown = prefs.getBoolean("winShown", false);
    }

    // ---------------------------------------------------------------- 主题 / 背景 / 设置

    public void setThemeListener(Runnable listener) {
        themeListener = listener;
        if (listener != null) listener.run();
    }

    public boolean isNight() {
        return night;
    }

    public void setThemeMode(int mode) {
        themeMode = mode;
        prefs.edit().putInt("themeMode", mode).apply();
        applyTheme(true);
    }

    public void setBgMode(int mode) {
        bgMode = mode;
        prefs.edit().putInt("bgMode", mode).apply();
        invalidate();
    }

    public boolean isHapticsOn() {
        return haptics;
    }

    public void setHaptics(boolean on) {
        haptics = on;
        prefs.edit().putBoolean("haptics", on).apply();
        if (on) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        invalidate();
    }

    /** 所有触感反馈的统一入口：开关关掉后一次都不震动。 */
    private void haptic(int constant) {
        if (haptics) performHapticFeedback(constant);
    }

    private void applyTheme(boolean rebuild) {
        boolean systemNight = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        night = themeMode == THEME_DARK || (themeMode == THEME_SYSTEM && systemNight);
        tileStyle = night ? TILES_DARK : TILES_LIGHT;

        if (night) {
            // 夜空：从上到下单调变暗，没有“中间拱起”的亮带；层次交给极光
            bgTop = 0xFF0A1024;
            bgMid = 0xFF080C1A;
            bgBottom = 0xFF05070F;
            bgSolid = 0xFF000000; // 深色纯色 = 纯黑：夜间不发光、OLED 省电
            txtPrimary = 0xFFF2F5FF;
            txtSecondary = 0xFF8B9AC2;
            txtTertiary = 0xFF5C688E;
            boardPanel = 0xFF0F1626;
            cellSlot = 0xFF212C47;
            slotLineTop = 0x0DFFFFFF;
            slotLineBottom = 0x33000000;
            hintColor = 0xFF5B678C;
            linkColor = 0xFF8E9DC6;
            overlayTop = 0xFF212D50;
            overlayBottom = 0xFF151D33;
            sheetFill = 0xFF141C30;
            sheetLine = 0x2EFFFFFF;
            sheetTitle = 0xFFF2F5FF;
            sheetLabel = 0xFF8B9AC2;
            segTrack = 0x14FFFFFF;
            segLine = 0x22FFFFFF;
            segText = 0xFFA9B6D6;
            segTextOn = 0xFFFFFFFF;
            secondaryFill = 0x0EFFFFFF;
            secondaryLine = 0x26FFFFFF;
            secondaryText = 0xFFC2CDEC;
            secondaryTextOff = 0xFF5C688E;
            toastBg = 0xE61A2440;
            toastTextColor = 0xFFE9EEFF;
            glowScale = 1f;
        } else {
            // 经典 2048 的暖色底：接近纯米白，只留一丝由亮到柔的过渡，
            // 跨度压到 6 级以内，8bit 下几乎不会量化出可见色带
            bgTop = 0xFFFCFAF3;
            bgMid = 0xFFFAF6EC;
            bgBottom = 0xFFF7F1E3;
            bgSolid = 0xFFF7F2E6;
            txtPrimary = 0xFF4A3E33;
            txtSecondary = 0xFF7B6C5C;
            txtTertiary = 0xFF9A8A78;
            boardPanel = 0xFFBBADA0;
            cellSlot = 0xFFCCC0B3;
            slotLineTop = 0x40FFFFFF;
            slotLineBottom = 0x1A4A3E30;
            hintColor = 0xFF8C7B68;
            linkColor = 0xFF8A7359;
            overlayTop = 0xFFFFFDF7;
            overlayBottom = 0xFFFAF3E4;
            sheetFill = 0xFFFFFCF5;
            sheetLine = 0x1A4A3E30;
            sheetTitle = 0xFF4A3E33;
            sheetLabel = 0xFF7B6C5C;
            segTrack = 0xFFEFE3CE;
            segLine = 0x244A3E30;
            segText = 0xFF7B6C5C;
            segTextOn = 0xFFFFFFFF;
            secondaryFill = 0xFFFFFCF5;
            secondaryLine = 0x1A4A3E30;
            secondaryText = 0xFF5E5044;
            secondaryTextOff = 0xFFC6B9A8;
            toastBg = 0xF0423529;
            toastTextColor = 0xFFFFFDF5;
            glowScale = 0.30f;
        }

        shaderCache.clear();
        highlightCache.clear();
        glossCache.clear();
        bottomCache.clear();
        if (rebuild) {
            if (getWidth() > 0 && getHeight() > 0) relayout(); // 重算标题渐变、棋盘光晕等与主题相关的着色器
            invalidate();
        }
        if (themeListener != null) themeListener.run();
    }

    public void saveState(Bundle out) {
        out.putIntArray("cells", logic.copyCells());
        out.putInt("score", logic.getScore());
    }

    public void restoreState(Bundle in) {
        int[] cells = in.getIntArray("cells");
        if (cells != null && cells.length == GameLogic.CELLS) {
            logic.restore(cells, in.getInt("score", 0));
            introStart = now();
            invalidate();
        }
    }

    @Override
    protected void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        applyTheme(false);
        if (getWidth() > 0 && getHeight() > 0) buildShaders(getWidth(), getHeight());
        relayout();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        relayout();
    }

    // ---------------------------------------------------------------- 尺寸与布局

    /** 屏幕边缘的系统手势区（底边上滑、左右返回），游戏不参与这里的任何滑动。 */
    private boolean inSystemGestureZone(float x, float y) {
        if (y >= sysGuardTop) return true;
        return x <= sysGuardLeft || x >= sysGuardRight;
    }

    private void updateSysGuardTop() {
        int h = getHeight();
        // 系统手势条高度 + 4dp 余量；即使 ROM 不报告 inset，也留 16dp 兜底
        float guard = Math.max(gestureBottom + dp(4f), dp(16f));
        // 上限 40dp：避免个别 ROM 报过大的手势区，把底栏按钮挤成不可点
        if (guard > dp(40f)) guard = dp(40f);
        sysGuardTop = h - guard;

        // 左右边缘的返回手势同理：留出的条带内起手不参与游戏滑动
        float side = Math.max(Math.max(gestureLeft, gestureRight) + dp(2f), dp(10f));
        if (side > dp(28f)) side = dp(28f);
        sysGuardLeft = side;
        sysGuardRight = getWidth() - side;
    }

    private float dp(float v) {
        return v * density;
    }

    private float sp(float v) {
        return v * scaledDensity;
    }

    private void readInsets(WindowInsets insets) {
        if (insets == null) return;
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            insetTop = bars.top;
            insetBottom = bars.bottom;
            Insets ges = insets.getInsets(WindowInsets.Type.systemGestures());
            gestureBottom = ges.bottom;
            gestureLeft = ges.left;
            gestureRight = ges.right;
        } else {
            insetTop = insets.getSystemWindowInsetTop();
            insetBottom = insets.getSystemWindowInsetBottom();
            // 旧版本没有可靠的 gesture inset，交给兜底值（16dp）
        }
        updateSysGuardTop();
    }

    private void relayout() {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;

        updateSysGuardTop();
        float heightDp = (h - insetTop - insetBottom) / density;
        compact = heightDp < 520f;

        float sidePad = dp(compact ? 14f : 20f);
        float vertPad = dp(compact ? 8f : 20f);
        contentLeft = sidePad;
        contentRight = w - sidePad;
        contentTop = insetTop + vertPad;
        contentBottom = h - insetBottom - vertPad;

        float contentW = contentRight - contentLeft;
        float availH = contentBottom - contentTop;

        headerHeight = dp(compact ? 40f : 64f);
        boardGap = dp(compact ? 10f : 24f);
        // 小屏按钮移到顶栏后可以做得更矮，底部整块让给棋盘
        btnHeight = dp(compact ? 28f : 48f);

        float footerGap = dp(22f);
        footerHeight = compact ? 0f : btnHeight;

        float boardSize;
        if (compact) {
            boardSize = Math.min(contentW, availH - headerHeight - boardGap - dp(8f));
            hideFooter = true;
        } else {
            boardSize = Math.min(contentW, availH - headerHeight - boardGap - footerGap - footerHeight);
            hideFooter = boardSize < dp(180f);
            if (hideFooter) {
                footerHeight = 0f;
                boardSize = Math.min(contentW, availH - headerHeight - boardGap);
            }
        }
        boardSize = Math.max(dp(120f), boardSize);
        boardSize = Math.min(boardSize, contentW);

        boolean anchored = false; // 保持整块内容聚拢居中，避免大屏上元素被拉扯得过散
        float belowBoard = compact ? dp(8f) : (hideFooter ? 0f : footerGap + footerHeight);
        float totalH = headerHeight + boardGap + boardSize + belowBoard;
        float startY = contentTop + Math.max(0f, (availH - totalH) * 0.5f);
        headerTop = anchored ? contentTop : startY;
        float boardLeft = contentLeft + (contentW - boardSize) / 2f;
        float boardTop;
        if (anchored) {
            float topArea = headerTop + headerHeight;
            float bottomArea = contentBottom - footerHeight - footerGap;
            boardTop = topArea + Math.max(0f, (bottomArea - topArea - boardSize) / 2f);
        } else {
            boardTop = headerTop + headerHeight + boardGap;
        }
        boardRect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize);

        boardPad = dp(compact ? 7f : 9f);
        cellGap = dp(compact ? 7f : 8f);
        cellSize = (boardSize - boardPad * 2f - cellGap * 3f) / 4f;
        tileRadius = Math.min(dp(14f), cellSize * 0.17f);
        if (tileRadius < dp(6f)) tileRadius = dp(6f);

        footerTop = anchored ? contentBottom - footerHeight : boardRect.bottom + footerGap;

        // 头部
        titleSize = sp(compact ? 25f : 40f);
        titleBaseline = headerTop + (compact ? dp(28f) : dp(39f));
        subtitleSize = sp(12f);
        subtitleBaseline = titleBaseline + dp(21f);

        float cardH = dp(compact ? 36f : 58f);
        float cardW = dp(compact ? 68f : 86f);
        float cardTop = headerTop + dp(compact ? 0f : 2f);

        // 按钮：小屏塞进顶栏（标题与计分卡之间），大屏留在棋盘下方
        if (compact) {
            float bW = dp(46f);
            float bH = dp(28f);
            float bTop = headerTop + (headerHeight - bH) / 2f;
            float btnSpan = bW * 2f + dp(6f);

            // 计分卡先按剩余宽度收缩，优先保住「两个按钮 + 标题」
            float needTitle = btnSpan + dp(10f) + dp(8f) + dp(52f);
            float maxCw = (contentW - needTitle) / 2f;
            if (maxCw >= dp(52f)) {
                cardW = Math.min(cardW, maxCw);
                hideTitle = false;
                // 有空间时把标题字号限制在可用宽度内
                float titleRoom = contentW - cardW * 2f - dp(8f) - btnSpan - dp(18f);
                if (titleRoom < dp(52f)) hideTitle = true;
            } else {
                // 窄到放不下标题：只留按钮 + 卡片，卡片按无标题重算
                float needNoTitle = btnSpan + dp(10f) + dp(8f);
                cardW = Math.max(dp(44f), Math.min(cardW, (contentW - needNoTitle) / 2f));
                hideTitle = true;
            }

            bestRect.set(contentRight - cardW, cardTop, contentRight, cardTop + cardH);
            scoreRect.set(bestRect.left - dp(8f) - cardW, cardTop, bestRect.left - dp(8f), cardTop + cardH);

            float rightEdge = scoreRect.left - dp(10f);
            if (rightEdge - btnSpan >= contentLeft) {
                newRect.set(rightEdge - bW, bTop, rightEdge, bTop + bH);
                undoRect.set(newRect.left - dp(6f) - bW, bTop, newRect.left - dp(6f), bTop + bH);
            } else {
                // 极限窄：收起「撤回」，只保留「新局」
                undoRect.setEmpty();
                float nb = Math.max(dp(34f), Math.min(bW, rightEdge - contentLeft));
                newRect.set(rightEdge - nb, bTop, rightEdge, bTop + bH);
            }
        } else {
            hideTitle = false;
            bestRect.set(contentRight - cardW, cardTop, contentRight, cardTop + cardH);
            scoreRect.set(bestRect.left - dp(8f) - cardW, cardTop, bestRect.left - dp(8f), cardTop + cardH);
            if (!hideFooter) {
                float gap = dp(10f);
                float w2 = (contentRight - contentLeft - gap) / 2f;
                undoRect.set(contentLeft, footerTop, contentLeft + w2, footerTop + btnHeight);
                newRect.set(undoRect.right + gap, footerTop, contentRight, footerTop + btnHeight);
            }
        }

        // 极窄窗口下自适应缩小标题，避免与按钮 / 计分卡重叠
        float titleAvail = (compact ? (undoRect.isEmpty() ? newRect.left : undoRect.left) - dp(8f)
                : scoreRect.left - dp(18f)) - contentLeft;
        titlePaint.setTextSize(titleSize);
        titlePaint.setTypeface(tfLight);
        titlePaint.setLetterSpacing(0.02f);
        float titleWidth = titlePaint.measureText("2048");
        if (!hideTitle && titleWidth > titleAvail && titleAvail > 0) {
            titleSize = Math.max(sp(14f), titleSize * titleAvail / titleWidth);
            titleBaseline = headerTop + titleSize * 0.92f + dp(compact ? 4f : 8f);
        }
        titlePaint.setLetterSpacing(0f);
        titleWidth = titlePaint.measureText("2048");

        titleShader = new LinearGradient(contentLeft, titleBaseline - titleSize,
                contentLeft + titleSize * 2.4f, titleBaseline,
                night ? new int[]{0xFFFFFFFF, 0xFFB9C7FF, 0xFF7E8FC4}
                        : new int[]{0xFF3A2F24, 0xFF6B4E30, 0xFF9C7239},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);

        // 弹窗
        float cardWidth = Math.min(contentW - dp(16f), dp(318f));
        float cardHgt = dp(overlayMode == 2 ? 318f : 300f);
        float cx = w / 2f;
        float cy = boardRect.centerY();
        overlayCard.set(cx - cardWidth / 2f, cy - cardHgt / 2f, cx + cardWidth / 2f, cy + cardHgt / 2f);
        float innerPad = dp(24f);
        float primaryH = dp(48f);
        float primaryTop = overlayCard.bottom - dp(52f) - primaryH;
        overlayPrimary.set(overlayCard.left + innerPad, primaryTop, overlayCard.right - innerPad, primaryTop + primaryH);
        overlaySecondary.set(overlayCard.left + innerPad, overlayCard.bottom - dp(36f),
                overlayCard.right - innerPad, overlayCard.bottom - dp(8f));

        // 棋盘光晕同样是线性 alpha 渐变，避免外圈出现一圈亮环
        boardGlow = new RadialGradient(boardRect.centerX(), boardRect.centerY(),
                boardRect.width() * 0.95f,
                night ? new int[]{0x306C8CFF, 0x246C8CFF, 0x186C8CFF, 0x0C6C8CFF, 0x006C8CFF}
                        : new int[]{0x24E8A85C, 0x1BE8A85C, 0x12E8A85C, 0x09E8A85C, 0x00E8A85C},
                new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}, Shader.TileMode.CLAMP);

        // 设置面板（长按呼出）
        float sheetW = Math.min(contentW - dp(20f), dp(330f));
        float sheetH = dp(compact ? 274f : 306f);
        float scx = boardRect.centerX();
        float scy = boardRect.centerY();
        sheetRect.set(scx - sheetW / 2f, scy - sheetH / 2f, scx + sheetW / 2f, scy + sheetH / 2f);
        float sPad = dp(18f);
        float rowH = dp(compact ? 34f : 38f);
        float innerW = sheetW - sPad * 2f;
        float bgTopY = sheetRect.top + dp(compact ? 76f : 84f);
        float gap = dp(4f);
        float bw = (innerW - gap) / 2f;
        bgSeg[0].set(sheetRect.left + sPad, bgTopY, sheetRect.left + sPad + bw, bgTopY + rowH);
        bgSeg[1].set(bgSeg[0].right + gap, bgTopY, bgSeg[0].right + gap + bw, bgTopY + rowH);
        float thTopY = bgTopY + rowH + dp(compact ? 40f : 46f);
        float tw3 = (innerW - gap * 2f) / 3f;
        for (int i = 0; i < 3; i++) {
            float l = sheetRect.left + sPad + i * (tw3 + gap);
            themeSeg[i].set(l, thTopY, l + tw3, thTopY + rowH);
        }
        float haTopY = thTopY + rowH + dp(compact ? 40f : 46f);
        hapticSeg[0].set(sheetRect.left + sPad, haTopY, sheetRect.left + sPad + bw, haTopY + rowH);
        hapticSeg[1].set(hapticSeg[0].right + gap, haTopY, hapticSeg[0].right + gap + bw, haTopY + rowH);
        sheetClose.set(sheetRect.right - sPad - dp(48f), sheetRect.top + dp(12f),
                sheetRect.right - sPad, sheetRect.top + dp(40f));

        shaderSize = cellSize;
        shaderCache.clear();
        highlightCache.clear();
        glossCache.clear();
        bottomCache.clear();
        buildShaders(w, h);
        buildStarfield(w, h);
        layoutReady = true;
    }

    private void buildShaders(int w, int h) {
        bgShader = new LinearGradient(0, 0, w * 0.12f, h,
                new int[]{bgTop, bgMid, bgBottom}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        glowA = new RadialGradient(w * 0.12f, h * 0.06f, Math.max(w, h) * 0.62f,
                night ? new int[]{0x305B76FF, 0x0E5B76FF, 0x00000000}
                        : new int[]{0x2AE8B063, 0x0CE8B063, 0x00000000},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        glowB = new RadialGradient(w * 0.95f, h * 0.92f, Math.max(w, h) * 0.55f,
                night ? new int[]{0x22A06BFF, 0x08A06BFF, 0x00000000}
                        : new int[]{0x1EE08A5C, 0x08E08A5C, 0x00000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        overlayCardShader = new LinearGradient(0, 0, 0, dp(280f),
                new int[]{overlayTop, overlayBottom}, null, Shader.TileMode.CLAMP);
        panelShader = new LinearGradient(0, 0, 0, dp(420f),
                night ? new int[]{0x14FFFFFF, 0x00FFFFFF} : new int[]{0x12FFF8EC, 0x00FFF8EC},
                null, Shader.TileMode.CLAMP);

        // 三团极光，以 (0,0) 为中心，绘制时平移到漂移位置，避免每帧新建 Shader。
        // stop 按半径等距排布、alpha 严格线性衰减：梯度恒定不会在中途拐弯，
        // 8bit 量化后不会出现“中间亮一圈”的台阶（结合最上层的抖动噪点）。
        float base = Math.max(w, h);
        // 半径给得比屏幕对角线还大：每级 alpha 摊到更长的距离上，梯度更缓，
        // 8bit 量化后台阶间距被拉到几百 px 以上，视觉上就是连续渐变。
        auroraRadius = base * 1.05f;
        float[] even = {0f, 0.25f, 0.5f, 0.75f, 1f};
        auroraA = new RadialGradient(0, 0, auroraRadius,
                night ? new int[]{0x2E4F7BFF, 0x234F7BFF, 0x174F7BFF, 0x0C4F7BFF, 0x004F7BFF}
                        : new int[]{0x1EF0C070, 0x17F0C070, 0x0FF0C070, 0x08F0C070, 0x00F0C070},
                even, Shader.TileMode.CLAMP);
        auroraB = new RadialGradient(0, 0, auroraRadius * 0.9f,
                night ? new int[]{0x269B5CFF, 0x1D9B5CFF, 0x139B5CFF, 0x0A9B5CFF, 0x009B5CFF}
                        : new int[]{0x18E8A05C, 0x12E8A05C, 0x0CE8A05C, 0x06E8A05C, 0x00E8A05C},
                even, Shader.TileMode.CLAMP);
        auroraC = new RadialGradient(0, 0, auroraRadius * 0.64f,
                night ? new int[]{0x202FD8FF, 0x182FD8FF, 0x102FD8FF, 0x082FD8FF, 0x002FD8FF}
                        : new int[]{0x14F5B87A, 0x0FF5B87A, 0x0AF5B87A, 0x05F5B87A, 0x00F5B87A},
                even, Shader.TileMode.CLAMP);

        rimShader = new LinearGradient(0, 0, w, h,
                night ? new int[]{0x66A9C4FF, 0x336C8CFF, 0x66C08BFF}
                        : new int[]{0xB3D8C3A4, 0x8FCAB48F, 0xB3DCC9AE},
                null, Shader.TileMode.CLAMP);
        glossShader = new RadialGradient(0, 0, dp(30f),
                new int[]{0x3AFFFFFF, 0x0FFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
        sweepShader = new LinearGradient(0, 0, 0, dp(120f),
                night ? new int[]{0x00A9C4FF, 0x22A9C4FF, 0x00A9C4FF}
                        : new int[]{0x00C9A87C, 0x14C9A87C, 0x00C9A87C},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    private void buildStarfield(int w, int h) {
        java.util.Random rnd = new java.util.Random(20240917L);
        for (int i = 0; i < starX.length; i++) {
            starX[i] = rnd.nextFloat() * w;
            starY[i] = rnd.nextFloat() * h;
            starPhase[i] = rnd.nextFloat() * 6.2832f;
            starR[i] = dp(0.6f + rnd.nextFloat() * 1.1f);
        }

        float step = dp(26f);
        int cols = (int) Math.ceil(w / step) + 1;
        int rows = (int) Math.ceil(h / step) + 1;
        dotPoints = new float[cols * rows * 2];
        int k = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                dotPoints[k++] = c * step;
                dotPoints[k++] = r * step;
            }
        }
    }

    private float cellLeft(int col) {
        return boardRect.left + boardPad + col * (cellSize + cellGap);
    }

    private float cellTop(int row) {
        return boardRect.top + boardPad + row * (cellSize + cellGap);
    }

    // ---------------------------------------------------------------- 绘制

    @Override
    protected void onDraw(Canvas canvas) {
        if (!layoutReady) return;
        long now = now();

        if (animating) {
            long el = now - animStart;
            // 有预输入且牌已经基本到位时提前收尾，下一步在同一帧就起步，肉眼看不到空档
            boolean ready = el >= MOVE_MS
                    || (el >= INPUT_READY_MS && !pendingDirs.isEmpty() && !winPending);
            if (ready) finishMove(now);
        }
        if (introStart > 0 && now - introStart > INTRO_MS) {
            introStart = 0;
        }
        if (overlayMode != 0 && now - overlayStart > 900) {
            overlayStart = 0; // 动画完成，仅保留静态弹窗
        }

        if (settingsOpen && now - settingsStart > 320) {
            settingsStart = 0; // 面板动画完成
        }

        drawBackground(canvas, now);
        drawHeader(canvas, now);
        drawBoard(canvas, now);
        if (!hideFooter) drawFooter(canvas, now);
        drawOverlay(canvas, now);
        drawToast(canvas, now);
        drawSettings(canvas, now);

        boolean scoreBusy = scoreRollStart > 0 || scorePopStart > 0;
        if (animating || introStart > 0 || (overlayMode != 0 && overlayStart > 0)
                || (settingsOpen && settingsStart > 0) || scoreBusy || toastStart > 0) {
            postInvalidateOnAnimation();
        } else {
            // 空闲时用 20fps 维持极光的缓慢漂移，避免 60fps 常驻耗电
            postInvalidateDelayed(48);
        }
    }

    private void drawBackground(Canvas canvas, long now) {
        int w = getWidth();
        int h = getHeight();
        fill.setStyle(Paint.Style.FILL);

        if (bgMode == BG_SOLID) {
            fill.setShader(null);
            fill.setColor(bgSolid);
            canvas.drawRect(0, 0, w, h, fill);
            return;
        }

        fill.setShader(bgShader);
        canvas.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        // 极细点阵，给背景一点"设备感"
        fill.setColor(night ? 0x18FFFFFF : 0x0E2F2418);
        fill.setStrokeWidth(dp(1.1f));
        fill.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPoints(dotPoints, fill);
        fill.setStrokeCap(Paint.Cap.BUTT);

        float t = now / 1000f;

        // 三团缓慢漂移的极光
        drawAurora(canvas, auroraA,
                w * 0.08f + (float) Math.sin(t * 0.09f) * w * 0.11f,
                h * 0.08f + (float) Math.cos(t * 0.07f) * h * 0.06f,
                auroraRadius, 0.62f + 0.38f * (float) Math.sin(t * 0.31f));
        drawAurora(canvas, auroraB,
                w * 0.96f + (float) Math.sin(t * 0.065f + 1.7f) * w * 0.10f,
                h * 0.88f + (float) Math.cos(t * 0.08f + 0.9f) * h * 0.07f,
                auroraRadius * 0.86f, 0.58f + 0.42f * (float) Math.sin(t * 0.27f + 2.1f));
        drawAurora(canvas, auroraC,
                w * 0.54f + (float) Math.sin(t * 0.048f + 3.4f) * w * 0.24f,
                h * 0.5f + (float) Math.cos(t * 0.042f + 1.2f) * h * 0.14f,
                auroraRadius * 0.6f, 0.55f + 0.45f * (float) Math.sin(t * 0.23f + 4.2f));

        // 星点：亮度各自呼吸
        for (int i = 0; i < starX.length; i++) {
            float a = 0.30f + 0.70f * (0.5f + 0.5f * (float) Math.sin(t * 0.7f + starPhase[i]));
            fill.setColor(night ? 0xFFFFFF : 0xFFD8C4A4);
            fill.setAlpha((int) ((night ? 150 : 78) * a));
            canvas.drawCircle(starX[i], starY[i], starR[i], fill);
        }
        fill.setAlpha(255);

        // 最上层抖一次：把渐变与极光在 8bit 屏幕上量化出的横向色带打散
        drawDither(canvas);
    }

    private void drawAurora(Canvas canvas, Shader shader, float x, float y, float radius, float strength) {
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(shader);
        fill.setAlpha((int) (255 * Math.max(0f, Math.min(1f, strength)) * glowScale));
        canvas.save();
        canvas.translate(x, y);
        canvas.drawCircle(0, 0, radius, fill);
        canvas.restore();
        fill.setShader(null);
        fill.setAlpha(255);
    }

    private void drawHeader(Canvas canvas, long now) {
        // 标题渐变文字（极窄窗口下让位给按钮与计分卡）
        if (!hideTitle) {
            titlePaint.setTextSize(titleSize);
            titlePaint.setTypeface(tfLight);
            titlePaint.setLetterSpacing(0.02f);
            titlePaint.setShader(titleShader);
            canvas.drawText("2048", contentLeft, titleBaseline, titlePaint);
            titlePaint.setShader(null);
        }

        // 每 5 秒一次的金属扫光（已移除：标题保持静态渐变，不再有流星划过）

        if (!compact) {
            label.setTypeface(tfMedium);
            label.setTextSize(subtitleSize);
            label.setLetterSpacing(0.06f);
            label.setColor(txtTertiary);
            canvas.drawText("合并数字 · 抵达 2048", contentLeft + dp(1f), subtitleBaseline, label);
            label.setLetterSpacing(0f);
        }

        drawScoreCard(canvas, scoreRect, "得分", logic.getScore(), now, true);
        drawScoreCard(canvas, bestRect, "最高", Math.max(best, logic.getScore()), now, false);

        // 小屏：按钮放在顶栏，底部完全留给棋盘
        if (compact && layoutReady) {
            if (!undoRect.isEmpty()) {
                drawSecondaryPill(canvas, undoRect, "撤回", 9.5f, !undoStack.isEmpty(), pressedButton == 1);
            }
            drawPrimaryPill(canvas, newRect, "新局", 9.5f, pressedButton == 2);
        }
    }

    private void drawScoreCard(Canvas canvas, RectF r, String caption, int value, long now, boolean primary) {
        fill.setStyle(Paint.Style.FILL);
        if (night) {
            fill.setShader(panelShader);
            fill.setAlpha(primary ? 210 : 150);
            canvas.drawRoundRect(r, dp(16f), dp(16f), fill);
            fill.setShader(null);
            fill.setAlpha(255);
        } else {
            // 浅色下卡片和白底太接近，加一层极淡的暖阴影把它托起来
            rect.set(r);
            rect.offset(0, dp(1.6f));
            fill.setColor(0x168A7458);
            canvas.drawRoundRect(rect, dp(16f), dp(16f), fill);
            fill.setColor(primary ? 0xFFFFFDF8 : 0xF6FFFAF0);
            canvas.drawRoundRect(r, dp(16f), dp(16f), fill);
        }

        line.setColor(night ? (primary ? 0x30FFFFFF : 0x20FFFFFF)
                : (primary ? 0x1F4A3E30 : 0x144A3E30));
        line.setStrokeWidth(dp(1f));
        canvas.drawRoundRect(r, dp(16f), dp(16f), line);

        // 顶部一道细高光（浅色下改为一层很淡的冷灰，避免糊成一片）
        if (night) {
            line.setColor(primary ? 0x42FFFFFF : 0x26FFFFFF);
            line.setStrokeWidth(dp(1f));
            canvas.drawLine(r.left + dp(14f), r.top + dp(0.8f), r.right - dp(14f), r.top + dp(0.8f), line);
        }

        label.setTypeface(tfMedium);
        label.setTextSize(sp(compact ? 8f : 9.5f));
        label.setLetterSpacing(0.14f);
        label.setColor(night ? (primary ? 0xFF94A5D0 : 0xFF5C688E)
                : (primary ? 0xFF8C7A63 : 0xFFA89885));
        float lw = label.measureText(caption);
        canvas.drawText(caption, r.centerX() - lw / 2f, r.top + dp(compact ? 13f : 18f), label);
        label.setLetterSpacing(0f);

        // 数值：先等方块滑到位，再上下滚动 + 一次很轻的放大，避免数字先动造成的错位感
        float scale = 1f;
        if (primary && scorePopStart > 0) {
            float t = (now - scorePopStart) / (float) SCORE_POP_MS;
            if (t >= 0f && t < 1f) scale = 1f + 0.10f * (float) Math.sin(Math.PI * t);
            else scorePopStart = 0;
        }

        float roll = 0f;
        boolean holdOld = false;
        if (primary && scoreRollStart > 0) {
            long dt = now - scoreRollStart;
            if (dt < 0) {
                holdOld = true; // 方块还在滑，先保持旧分数，避免数字瞬间跳一次再回滚
            } else {
                roll = clamp(dt / (float) SCORE_ROLL_MS);
                if (roll >= 1f) scoreRollStart = 0;
            }
        }

        String text = Integer.toString(holdOld ? scoreFrom : value);
        label.setTypeface(tfBold);
        label.setTextSize(sp(compact ? 15f : 20f));
        label.setColor(txtPrimary);
        float vw = label.measureText(text);
        float maxW = r.width() - dp(compact ? 10f : 14f);
        if (vw > maxW) {
            label.setTextSize(label.getTextSize() * maxW / vw);
            vw = label.measureText(text);
        }
        float baseline = r.top + dp(compact ? 30f : 43f);
        float offset = sp(compact ? 7f : 9f);
        float travel = dp(4f); // 幅度小一点，数字不会被卡片底边切到

        canvas.save();
        canvas.clipRect(r.left + dp(3f), r.top + dp(compact ? 15f : 21f),
                r.right - dp(3f), r.bottom - dp(2f));

        if (roll > 0f && roll < 1f) {
            float e = easeOutCubic(roll);
            String oldText = Integer.toString(scoreFrom);
            float ow = label.measureText(oldText);

            // 旧值先退场、新值随后进场，缩短交叠时间，避免两个数字糊在一起
            float oldA = clamp(1f - roll * 3.1f);
            float newA = clamp((roll - 0.16f) * 3.1f);
            label.setAlpha((int) (255 * oldA));
            canvas.save();
            canvas.translate(r.centerX(), baseline - offset - travel * e);
            canvas.scale(scale, scale);
            canvas.drawText(oldText, -ow / 2f, offset, label);
            canvas.restore();

            label.setAlpha((int) (255 * newA));
            canvas.save();
            canvas.translate(r.centerX(), baseline - offset + travel * (1f - e));
            canvas.scale(scale, scale);
            canvas.drawText(text, -vw / 2f, offset, label);
            canvas.restore();
            label.setAlpha(255);
        } else {
            canvas.save();
            canvas.translate(r.centerX(), baseline - offset);
            canvas.scale(scale, scale);
            canvas.drawText(text, -vw / 2f, offset, label);
            canvas.restore();
        }
        canvas.restore();
    }

    private void drawBoard(Canvas canvas, long now) {
        float radius = dp(compact ? 18f : 22f);

        canvas.save();

        // 棋盘背后的柔光（随呼吸微微起伏）
        // 纯黑背景不画，保证“纯色”是真的纯黑；用圆形绘制而不是方框，
        // 径向渐变在半径处 alpha 已归零，四周不会切出一条硬边。
        if (bgMode != BG_SOLID) {
            float breathe = 0.82f + 0.18f * (float) Math.sin(now / 1400f);
            fill.setStyle(Paint.Style.FILL);
            fill.setShader(boardGlow);
            fill.setAlpha((int) (255 * breathe));
            canvas.drawCircle(boardRect.centerX(), boardRect.centerY(),
                    boardRect.width() * 0.92f, fill);
            fill.setShader(null);
            fill.setAlpha(255);
        }

        // 深色玻璃面板 + 顶部高光
        fill.setColor(boardPanel);
        canvas.drawRoundRect(boardRect, radius, radius, fill);
        fill.setShader(panelShader);
        canvas.drawRoundRect(boardRect, radius, radius, fill);
        fill.setShader(null);

        // 渐变描边
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1.3f));
        line.setShader(rimShader);
        line.setAlpha(150);
        rect.set(boardRect);
        rect.inset(dp(0.7f), dp(0.7f));
        canvas.drawRoundRect(rect, radius, radius, line);
        line.setAlpha(255);
        line.setShader(null);

        // 棋盘内的斜向扫描光（很淡，缓慢下移）
        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(boardRect, radius, radius, Path.Direction.CW);
        canvas.clipPath(clipPath);
        float cycle = 7600f;
        float prog = (now % (long) cycle) / cycle;
        float bandH = boardRect.height() * 0.30f;
        float bandTop = boardRect.top - bandH + prog * (boardRect.height() + bandH * 2f);
        fill.setShader(sweepShader);
        fill.setAlpha(46);
        canvas.drawRect(boardRect.left, bandTop, boardRect.right, bandTop + bandH, fill);
        fill.setShader(null);
        fill.setAlpha(255);
        canvas.restore();

        // 底格（略亮的凹槽 + 内描边）
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                rect.set(cellLeft(c), cellTop(r), cellLeft(c) + cellSize, cellTop(r) + cellSize);
                fill.setColor(cellSlot);
                canvas.drawRoundRect(rect, tileRadius, tileRadius, fill);
                line.setStyle(Paint.Style.STROKE);
                line.setStrokeWidth(dp(1f));
                line.setColor(slotLineTop);
                canvas.drawRoundRect(rect, tileRadius, tileRadius, line);
                line.setColor(slotLineBottom);
                rect.inset(0, dp(1f));
                canvas.drawRoundRect(rect, tileRadius, tileRadius, line);
            }
        }

        // 方块（含合并光晕）裁剪在棋盘内，边缘不会出现脏光
        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(boardRect, radius, radius, Path.Direction.CW);
        canvas.clipPath(clipPath);

        if (animating) {
            long elapsed = now - animStart;
            if (elapsed < SLIDE_MS) {
                drawSliding(canvas, elapsed / (float) SLIDE_MS);
            } else {
                float popT = clamp((elapsed - SLIDE_MS) / (float) POP_MS);
                float spawnT = clamp((elapsed - SLIDE_MS) / (float) SPAWN_MS);
                drawSettled(canvas, popT, spawnT);
            }
        } else if (introStart > 0) {
            drawIntro(canvas, now);
        } else {
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 4; c++) {
                    int v = logic.get(r, c);
                    if (v != 0) drawTile(canvas, cellLeft(c), cellTop(r), cellSize, v, 1f, 255);
                }
            }
        }

        canvas.restore();

        canvas.restore();
    }

    private void drawSliding(Canvas canvas, float t) {
        float e = easeOutQuad(clamp(t));

        // 不动的牌
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                int i = r * 4 + c;
                if (prevBoard[i] != 0 && !prevMoving[i]) {
                    drawTile(canvas, cellLeft(c), cellTop(r), cellSize, prevBoard[i], 1f, 255, true);
                }
            }
        }

        // 合并时行程更远的一张：一旦与前方那张接触，就退成半透明的“虚影”并隐藏数字，
        // 前方的牌始终完整可读，不会出现半张数字互相切割的脏边。
        for (GameLogic.Slide s : slides) {
            if (!isAbsorbed(s)) continue;
            float x = cellLeft(s.fromCol) + (cellLeft(s.toCol) - cellLeft(s.fromCol)) * e;
            float y = cellTop(s.fromRow) + (cellTop(s.toRow) - cellTop(s.fromRow)) * e;
            GameLogic.Slide front = partnerOf(s);
            boolean touched = false;
            if (front != null) {
                float fx = cellLeft(front.fromCol) + (cellLeft(front.toCol) - cellLeft(front.fromCol)) * e;
                float fy = cellTop(front.fromRow) + (cellTop(front.toRow) - cellTop(front.fromRow)) * e;
                float margin = dp(6f);
                touched = x < fx + cellSize - margin && x + cellSize > fx + margin
                        && y < fy + cellSize - margin && y + cellSize > fy + margin;
            }
            if (touched) {
                drawTile(canvas, x, y, cellSize, s.value, 1f, 130, false);
            } else {
                drawTile(canvas, x, y, cellSize, s.value, 1f, 255, true);
            }
        }

        // 其余（含每组合并中位于前方的一张）
        for (GameLogic.Slide s : slides) {
            if (isAbsorbed(s)) continue;
            float x = cellLeft(s.fromCol) + (cellLeft(s.toCol) - cellLeft(s.fromCol)) * e;
            float y = cellTop(s.fromRow) + (cellTop(s.toRow) - cellTop(s.fromRow)) * e;
            drawTile(canvas, x, y, cellSize, s.value, 1f, 255, true);
        }
    }

    /** 合并对中行程更远的一张（被吸收方）。 */
    private boolean isAbsorbed(GameLogic.Slide s) {
        if (!s.mergeInto) return false;
        int myDist = Math.abs(s.toRow - s.fromRow) + Math.abs(s.toCol - s.fromCol);
        for (GameLogic.Slide other : slides) {
            if (other == s) continue;
            if (other.toRow == s.toRow && other.toCol == s.toCol) {
                int otherDist = Math.abs(other.toRow - other.fromRow) + Math.abs(other.toCol - other.fromCol);
                if (myDist > otherDist) return true;
            }
        }
        return false;
    }

    private GameLogic.Slide partnerOf(GameLogic.Slide s) {
        for (GameLogic.Slide other : slides) {
            if (other != s && other.toRow == s.toRow && other.toCol == s.toCol) return other;
        }
        return null;
    }

    private void drawSettled(Canvas canvas, float popT, float spawnT) {
        // 先画普通牌，再画合并弹跳的牌，避免放大时被相邻格盖住出现割边
        for (int pass = 0; pass < 2; pass++) {
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 4; c++) {
                    int i = r * 4 + c;
                    int v = logic.get(r, c);
                    if (v == 0) continue;
                    boolean popping = mergeMask[i];
                    if ((pass == 1) != popping) continue;
                    float scale = 1f;
                    if (popping) scale = 1f + 0.17f * (float) Math.sin(Math.PI * popT);
                    else if (spawnMask[i]) scale = 0.55f + 0.45f * easeOutBack(spawnT);
                    drawTile(canvas, cellLeft(c), cellTop(r), cellSize, v, scale, 255);
                }
            }
        }
    }

    private void drawIntro(Canvas canvas, long now) {
        float base = clamp((now - introStart) / (float) INTRO_MS);
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                int v = logic.get(r, c);
                if (v == 0) continue;
                float delay = (r + c) * 0.055f;
                float t = clamp((base - delay) / 0.55f);
                if (t <= 0f) continue;
                float scale = 0.75f + 0.25f * easeOutBack(t);
                drawTile(canvas, cellLeft(c), cellTop(r), cellSize, v, scale, (int) (255 * Math.min(1f, t * 1.6f)));
            }
        }
    }

    private void drawTile(Canvas canvas, float left, float top, float size, int value, float scale, int alpha) {
        drawTile(canvas, left, top, size, value, scale, alpha, true);
    }

    private void drawTile(Canvas canvas, float left, float top, float size, int value, float scale, int alpha, boolean withText) {
        int[] style = styleFor(value);
        float radius = Math.max(tileRadius, size * 0.14f);
        if (radius > size * 0.28f) radius = size * 0.28f;

        float cx = left + size / 2f;
        float cy = top + size / 2f;

        canvas.save();
        if (scale != 1f) {
            canvas.translate(cx, cy);
            canvas.scale(scale, scale);
            canvas.translate(-cx, -cy);
        }
        // 统一用牌内局部坐标绘制，保证每张牌的渐变方向一致
        canvas.translate(left, top);

        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
        fill.setAlpha(255);

        // 投影：深色用轻下移的硬投影；浅色用四周均匀柔影
        if (night) {
            fill.setColor(0x3D000000);
            rect.set(0, dp(2f), size, size + dp(2f));
            canvas.drawRoundRect(rect, radius, radius, fill);
        } else {
            // 三层向外扩散模拟模糊，四周等距、不偏向底部，避免出现“脏边”
            int[] alphas = {10, 8, 7};
            float[] ext = {dp(1.2f), dp(2.1f), dp(3.0f)};
            fill.setShader(null);
            fill.setColor(0x8A7458);
            for (int i = 0; i < 3; i++) {
                float e = ext[i];
                fill.setAlpha(alphas[i] * alpha / 255);
                rect.set(-e, -e + dp(0.3f), size + e, size + e + dp(0.3f));
                float r2 = radius + e * 0.75f;
                canvas.drawRoundRect(rect, r2, r2, fill);
            }
            fill.setAlpha(255);
        }

        // 牌面渐变
        fill.setShader(tileShader(value, size));
        fill.setAlpha(alpha);
        rect.set(0, 0, size, size);
        canvas.drawRoundRect(rect, radius, radius, fill);
        fill.setShader(null);

        // 左上角光斑（浅色为纯平面，不叠加高光）
        if (night) {
            canvas.save();
            canvas.translate(size * 0.22f, size * 0.12f);
            fill.setShader(glossShaderFor(size));
            fill.setAlpha(alpha);
            canvas.drawRoundRect(-size * 0.22f, -size * 0.12f, size * 0.78f, size * 0.88f,
                    radius, radius, fill);
            fill.setShader(null);
            canvas.restore();

            // 顶部柔光
            fill.setShader(highlightShader(size));
            fill.setAlpha(alpha);
            rect.set(0, 0, size, size);
            canvas.drawRoundRect(rect, radius, radius, fill);
            fill.setShader(null);
        }

        // 底部内阴影，让牌面有一点厚度（仅深色；浅色平贴，不带任何阴影）
        if (night) {
            canvas.save();
            canvas.translate(0, size * 0.62f);
            fill.setShader(bottomShader(size));
            fill.setAlpha(alpha);
            canvas.drawRoundRect(0, -size * 0.62f, size, size * 0.38f, radius, radius, fill);
            fill.setShader(null);
            canvas.restore();
            fill.setAlpha(255);
        }

        if (value >= 512) {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(1.2f));
            line.setColor(night ? style[0] : style[1]);
            line.setAlpha((int) (alpha * 0.5f));
            rect.set(dp(0.6f), dp(0.6f), size - dp(0.6f), size - dp(0.6f));
            canvas.drawRoundRect(rect, radius, radius, line);
            line.setAlpha(255);
        }

        if (!withText) {
            canvas.restore();
            return;
        }
        String text = String.valueOf(value);
        int digits = text.length();
        float textSize;
        if (digits <= 2) textSize = size * 0.44f;
        else if (digits == 3) textSize = size * 0.35f;
        else if (digits == 4) textSize = size * 0.28f;
        else textSize = size * 0.23f;

        tileText.setTextSize(textSize);
        tileText.setColor(style[2]);
        tileText.setAlpha(alpha);
        if (night) tileText.setShadowLayer(dp(4f), 0f, dp(1.2f), 0x4D000000);
        else tileText.clearShadowLayer();
        tileText.setLetterSpacing(digits >= 4 ? -0.03f : 0f);
        float tw = tileText.measureText(text);
        Paint.FontMetrics fm = tileText.getFontMetrics();
        float baseline = size / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, size / 2f - tw / 2f, baseline, tileText);
        tileText.setAlpha(255);
        tileText.clearShadowLayer();

        canvas.restore();
    }

    private Shader glossShaderFor(float size) {
        Integer key = (int) (size * 10);
        Shader g = glossCache.get(key);
        if (g == null) {
            g = new RadialGradient(0, 0, size * 1.02f,
                    new int[]{0x2EFFFFFF, 0x0EFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            glossCache.put(key, g);
        }
        return g;
    }

    private Shader bottomShader(float size) {
        Integer key = (int) (size * 10);
        Shader g = bottomCache.get(key);
        if (g == null) {
            g = new LinearGradient(0, 0, 0, size * 0.38f,
                    new int[]{0x00000000, 0x26000000}, null, Shader.TileMode.CLAMP);
            bottomCache.put(key, g);
        }
        return g;
    }

    private Shader highlightShader(float size) {
        Integer key = (int) (size * 10);
        Shader g = highlightCache.get(key);
        if (g == null) {
            g = new LinearGradient(0, 0, 0, size * 0.55f,
                    new int[]{0x1FFFFFFF, 0x0AFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            highlightCache.put(key, g);
        }
        return g;
    }

    private int[] styleFor(int value) {
        int idx = 0;
        int v = value;
        while (v > 2 && idx < tileStyle.length - 1) {
            v >>= 1;
            idx++;
        }
        return tileStyle[idx];
    }

    private int tileTopColor(int value) {
        return styleFor(value)[0];
    }

    private LinearGradient tileShader(int value, float size) {
        Integer key = value;
        LinearGradient g = shaderCache.get(key);
        if (g == null || Math.abs(shaderSize - size) > 0.5f) {
            int[] style = styleFor(value);
            // 浅色模式用纯色平涂：经典 2048 的牌面是均匀的，底部不能压暗
            int bottom = night ? style[1] : style[0];
            g = new LinearGradient(0, 0, 0, size, style[0], bottom, Shader.TileMode.CLAMP);
            shaderCache.put(key, g);
        }
        return g;
    }

    private void drawFooter(Canvas canvas, long now) {
        boolean canUndo = !undoStack.isEmpty();
        drawSecondaryPill(canvas, undoRect, "撤销一步", 13f, canUndo, pressedButton == 1);
        drawPrimaryPill(canvas, newRect, "重新开始", 13f, pressedButton == 2);
    }

    private void drawPrimaryPill(Canvas canvas, RectF r, String text, float textSp, boolean pressed) {
        canvas.save();
        if (pressed) canvas.scale(0.982f, 0.982f, r.centerX(), r.centerY());
        float radius = r.height() / 2f;

        fill.setStyle(Paint.Style.FILL);
        fill.setAlpha(255);
        fill.setColor(night ? 0x336C8CFF : 0x36E89550);
        rect.set(r);
        rect.inset(-dp(3f), -dp(3f));
        canvas.drawRoundRect(rect, radius + dp(3f), radius + dp(3f), fill);

        fill.setShader(new LinearGradient(r.left, r.top, r.right, r.top,
                night ? new int[]{0xFF6C8CFF, 0xFF9A6BFF}
                        : new int[]{0xFFF0A054, 0xFFE57F30},
                null, Shader.TileMode.CLAMP));
        fill.setAlpha(255); // setColor 会把 alpha 一起改掉，画渐变前必须复位
        canvas.drawRoundRect(r, radius, radius, fill);
        fill.setShader(null);

        label.setTypeface(tfBold);
        label.setTextSize(sp(textSp));
        label.setColor(0xFFFFFFFF);
        float tw = label.measureText(text);
        Paint.FontMetrics fm = label.getFontMetrics();
        float baseline = r.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, r.centerX() - tw / 2f, baseline, label);
        canvas.restore();
    }

    private void drawSecondaryPill(Canvas canvas, RectF r, String text, float textSp, boolean enabled, boolean pressed) {
        canvas.save();
        if (pressed) canvas.scale(0.982f, 0.982f, r.centerX(), r.centerY());
        float radius = r.height() / 2f;

        fill.setStyle(Paint.Style.FILL);
        fill.setColor(enabled ? secondaryFill : (night ? 0x06FFFFFF : 0xFFF0F3F9));
        canvas.drawRoundRect(r, radius, radius, fill);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1f));
        line.setColor(enabled ? secondaryLine : (night ? 0x12FFFFFF : 0x144A3E30));
        canvas.drawRoundRect(r, radius, radius, line);

        label.setTypeface(tfMedium);
        label.setTextSize(sp(textSp));
        label.setColor(enabled ? secondaryText : secondaryTextOff);
        float tw = label.measureText(text);
        Paint.FontMetrics fm = label.getFontMetrics();
        float baseline = r.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, r.centerX() - tw / 2f, baseline, label);
        canvas.restore();
    }

    private void drawToast(Canvas canvas, long now) {
        if (toastText == null || toastStart <= 0) return;
        float t = (now - toastStart) / (float) TOAST_MS;
        if (t >= 1f) {
            toastText = null;
            toastStart = 0;
            return;
        }
        float alpha = t < 0.15f ? t / 0.15f : (t > 0.7f ? (1f - t) / 0.3f : 1f);
        float y = boardRect.centerY() - dp(36f) * t;
        label.setTypeface(tfMedium);
        label.setTextSize(sp(13f));
        label.setColor(toastTextColor);
        label.setAlpha((int) (200 * clamp(alpha)));
        float tw = label.measureText(toastText);
        float padH = dp(16f);
        float h = dp(34f);
        rect.set(boardRect.centerX() - tw / 2f - padH, y - h / 2f,
                boardRect.centerX() + tw / 2f + padH, y + h / 2f);
        fill.setColor(toastBg);
        fill.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(rect, h / 2f, h / 2f, fill);
        canvas.drawText(toastText, boardRect.centerX() - tw / 2f, y + sp(4.5f), label);
        label.setAlpha(255);
        postInvalidateOnAnimation();
    }

    // ---------------------------------------------------------------- 设置面板

    private void drawSettings(Canvas canvas, long now) {
        if (!settingsOpen) return;
        boolean animatingPanel = settingsStart > 0;
        float t = animatingPanel ? clamp((now - settingsStart) / 220f) : 1f;
        float appear = easeOutCubic(t);

        fill.setShader(null);
        fill.setColor(night ? 0xFF000000 : 0xFFF6EEDC);
        fill.setAlpha((int) (appear * (night ? 150 : 172)));
        canvas.drawRect(0, 0, getWidth(), getHeight(), fill);
        fill.setAlpha(255);

        canvas.save();
        float scale = 0.96f + 0.04f * appear;
        canvas.scale(scale, scale, sheetRect.centerX(), sheetRect.centerY());
        fill.setAlpha((int) (255 * appear));

        // 卡片阴影 + 本体
        fill.setColor(night ? 0x66000000 : 0x338A7458);
        rect.set(sheetRect);
        rect.inset(-dp(6f), -dp(2f));
        rect.offset(0, dp(6f));
        canvas.drawRoundRect(rect, dp(26f), dp(26f), fill);

        fill.setColor(sheetFill);
        canvas.drawRoundRect(sheetRect, dp(24f), dp(24f), fill);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1f));
        line.setColor(sheetLine);
        canvas.drawRoundRect(sheetRect, dp(24f), dp(24f), line);

        float pad = dp(18f);

        label.setTypeface(tfBold);
        label.setTextSize(sp(compact ? 15f : 17f));
        label.setColor(sheetTitle);
        label.setLetterSpacing(0.01f);
        canvas.drawText("设置", sheetRect.left + pad, sheetRect.top + dp(compact ? 34f : 38f), label);
        label.setLetterSpacing(0f);

        // 右上「完成」
        label.setTypeface(tfMedium);
        label.setTextSize(sp(compact ? 12f : 13f));
        label.setColor(linkColor);
        float dw = label.measureText("完成");
        canvas.drawText("完成", sheetClose.right - dw, sheetClose.centerY() + sp(4.5f), label);

        // 背景
        label.setTypeface(tfMedium);
        label.setTextSize(sp(compact ? 11f : 12f));
        label.setLetterSpacing(0.06f);
        label.setColor(sheetLabel);
        canvas.drawText("背景", sheetRect.left + pad, bgSeg[0].top - dp(10f), label);
        label.setLetterSpacing(0f);
        drawSegment(canvas, bgSeg[0], "星空", bgMode == BG_STARS);
        drawSegment(canvas, bgSeg[1], "纯色", bgMode == BG_SOLID);

        // 模式
        label.setTypeface(tfMedium);
        label.setTextSize(sp(compact ? 11f : 12f));
        label.setLetterSpacing(0.06f);
        label.setColor(sheetLabel);
        canvas.drawText("模式", sheetRect.left + pad, themeSeg[0].top - dp(10f), label);
        label.setLetterSpacing(0f);
        drawSegment(canvas, themeSeg[0], "跟随系统", themeMode == THEME_SYSTEM);
        drawSegment(canvas, themeSeg[1], "浅色", themeMode == THEME_LIGHT);
        drawSegment(canvas, themeSeg[2], "深色", themeMode == THEME_DARK);

        // 震动
        label.setTypeface(tfMedium);
        label.setTextSize(sp(compact ? 11f : 12f));
        label.setLetterSpacing(0.06f);
        label.setColor(sheetLabel);
        canvas.drawText("震动反馈", sheetRect.left + pad, hapticSeg[0].top - dp(10f), label);
        label.setLetterSpacing(0f);
        drawSegment(canvas, hapticSeg[0], "开启", haptics);
        drawSegment(canvas, hapticSeg[1], "关闭", !haptics);

        fill.setAlpha(255);
        canvas.restore();
    }

    private void drawSegment(Canvas canvas, RectF r, String text, boolean selected) {
        float rad = r.height() / 2f;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(segTrack);
        canvas.drawRoundRect(r, rad, rad, fill);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1f));
        line.setColor(segLine);
        canvas.drawRoundRect(r, rad, rad, line);

        if (selected) {
            rect.set(r);
            rect.inset(dp(3f), dp(3f));
            float r2 = rect.height() / 2f;
            fill.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.top,
                    night ? new int[]{0xFF6F8DFF, 0xFF9C6CFF}
                            : new int[]{0xFFF0A257, 0xFFE98A3C},
                    null, Shader.TileMode.CLAMP));
            fill.setAlpha(255);
            canvas.drawRoundRect(rect, r2, r2, fill);
            fill.setShader(null);
        }

        label.setTypeface(selected ? tfBold : tfMedium);
        label.setTextSize(sp(compact ? 11.5f : 12.5f));
        label.setColor(selected ? segTextOn : segText);
        float tw = label.measureText(text);
        Paint.FontMetrics fm = label.getFontMetrics();
        float baseline = r.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, r.centerX() - tw / 2f, baseline, label);
    }

    private void drawOverlay(Canvas canvas, long now) {
        if (overlayMode == 0) return;
        float t = overlayStart > 0 ? clamp((now - overlayStart) / (float) OVERLAY_IN_MS) : 1f;
        float appear = easeOutCubic(t);
        boolean win = overlayMode == 2;

        fill.setShader(null);
        fill.setColor(night ? 0x0A0D1A : 0xFBF6E9);
        fill.setAlpha((int) (222 * appear));
        canvas.drawRect(0, 0, getWidth(), getHeight(), fill);
        fill.setAlpha(255);

        float scale = 0.93f + 0.07f * easeOutBack(t);
        canvas.save();
        canvas.scale(scale, scale, overlayCard.centerX(), overlayCard.centerY());

        // 卡片
        fill.setShader(overlayCardShader);
        canvas.drawRoundRect(overlayCard, dp(28f), dp(28f), fill);
        fill.setShader(null);
        line.setColor(night ? 0x2EFFFFFF : 0x1A4A3E30);
        line.setStrokeWidth(dp(1f));
        canvas.drawRoundRect(overlayCard, dp(28f), dp(28f), line);

        float cx = overlayCard.centerX();
        float titleBaseline = overlayCard.top + dp(52f);

        label.setTypeface(tfBold);
        label.setTextSize(sp(24f));
        label.setColor(txtPrimary);
        label.setLetterSpacing(0.01f);
        String title = win ? "抵达 2048" : "无路可走";
        float tw = label.measureText(title);
        canvas.drawText(title, cx - tw / 2f, titleBaseline, label);
        label.setLetterSpacing(0f);

        label.setTypeface(tfMedium);
        label.setTextSize(sp(12.5f));
        label.setColor(win ? (night ? 0xFF9DB0DA : 0xFF6B7794) : txtSecondary);
        String sub = win ? "漂亮的合并，继续挑战更高分" : "这局到此为止";
        float sw = label.measureText(sub);
        canvas.drawText(sub, cx - sw / 2f, titleBaseline + dp(24f), label);

        float visualCenter = (titleBaseline + dp(30f) + overlayPrimary.top) / 2f;

        if (win) {
            float chip = dp(86f);
            float l = cx - chip / 2f;
            float tp = visualCenter - chip / 2f;
            drawTile(canvas, l, tp, chip, 2048, 1f, 255);
        } else {
            label.setTypeface(tfMedium);
            label.setTextSize(sp(11f));
            label.setLetterSpacing(0.14f);
            label.setColor(txtTertiary);
            String caption = "本局得分";
            float cw = label.measureText(caption);
            canvas.drawText(caption, cx - cw / 2f, visualCenter - dp(28f), label);
            label.setLetterSpacing(0f);

            label.setTypeface(tfBold);
            label.setTextSize(sp(40f));
            label.setColor(night ? 0xFFE8EEFF : 0xFF4A3E33);
            String scoreText = String.valueOf(logic.getScore());
            float scw = label.measureText(scoreText);
            canvas.drawText(scoreText, cx - scw / 2f, visualCenter + dp(20f), label);
        }

        drawPrimaryButton(canvas, overlayPrimary, win ? "继续挑战" : "再来一局", pressedButton == 3);

        String link = win ? "重新开始" : "撤销一步";
        boolean linkEnabled = win || !undoStack.isEmpty();
        if (linkEnabled) {
            label.setTypeface(tfMedium);
            label.setTextSize(sp(13f));
            label.setColor(linkColor);
            float lw = label.measureText(link);
            float baseline = overlaySecondary.centerY() + sp(4.5f);
            canvas.drawText(link, cx - lw / 2f, baseline, label);
        }

        canvas.restore();
    }

    private void drawPrimaryButton(Canvas canvas, RectF r, String text, boolean pressed) {
        canvas.save();
        if (pressed) canvas.scale(0.984f, 0.984f, r.centerX(), r.centerY());
        float radius = r.height() / 2f;

        fill.setStyle(Paint.Style.FILL);
        fill.setAlpha(255);
        fill.setColor(night ? 0x406C8CFF : 0x3AE89550);
        rect.set(r);
        rect.inset(-dp(5f), -dp(5f));
        canvas.drawRoundRect(rect, radius + dp(5f), radius + dp(5f), fill);

        fill.setShader(new LinearGradient(r.left, r.top, r.right, r.top + r.height(),
                night ? new int[]{0xFF728FFF, 0xFF9A6BFF}
                        : new int[]{0xFFF1A458, 0xFFE58033},
                null, Shader.TileMode.CLAMP));
        fill.setAlpha(255);
        canvas.drawRoundRect(r, radius, radius, fill);
        fill.setShader(null);

        fill.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                new int[]{0x33FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(r, radius, radius, fill);
        fill.setShader(null);

        label.setTypeface(tfBold);
        label.setTextSize(sp(14.5f));
        label.setColor(0xFFFFFFFF);
        label.setLetterSpacing(0.03f);
        float tw = label.measureText(text);
        Paint.FontMetrics fm = label.getFontMetrics();
        float baseline = r.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, r.centerX() - tw / 2f, baseline, label);
        label.setLetterSpacing(0f);
        canvas.restore();
    }

    // ---------------------------------------------------------------- 交互

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int btn = settingsOpen ? 0 : hitButton(x, y);
                // 从屏幕最底部 / 左右边缘起手 = 系统手势（回桌面、返回）：
                // 整段手势让给系统，既不跟踪也不消费，绝不会被识别成一步滑动。
                if (!settingsOpen && btn == 0 && inSystemGestureZone(x, y)) {
                    tracking = false;
                    gestureConsumed = true;
                    pressedButton = 0;
                    pressedSeg = 0;
                    longPressFired = false;
                    cancelLongPressCallback();
                    return false;
                }
                downX = lastX = x;
                downY = lastY = y;
                // 落在按钮上的按压只当点按，不参与滑动手势
                gestureConsumed = btn != 0;
                tracking = true;
                longPressFired = false;
                pressedButton = btn;
                pressedSeg = 0;
                scheduleLongPress();
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                if (!tracking) return true;
                float dx = x - lastX;
                float dy = y - lastY;
                float moved = Math.max(Math.abs(x - downX), Math.abs(y - downY));
                if (moved > Math.max(touchSlop, dp(12f))) cancelLongPressCallback();
                if (settingsOpen) return true;
                if (overlayMode != 0) return true;
                // 按在按钮上又明显上滑，多半是想呼出系统手势，直接取消这次按压
                if (pressedButton != 0 && (downY - y) > dp(16f)) {
                    pressedButton = 0;
                    invalidate();
                }
                // 一次按下到抬起，只认一次滑动。这样绝不会“划一下自动走到底”，
                // 每一步都必须重新落指，节奏完全由玩家控制。
                if (gestureConsumed) return true;
                float threshold = Math.max(touchSlop * 0.6f, dp(12f));
                if (Math.abs(dx) > threshold || Math.abs(dy) > threshold) {
                    pressedButton = 0;
                    gestureConsumed = true;
                    int dir;
                    if (Math.abs(dx) > Math.abs(dy)) dir = dx > 0 ? GameLogic.RIGHT : GameLogic.LEFT;
                    else dir = dy > 0 ? GameLogic.DOWN : GameLogic.UP;
                    if (animating) queuePending(dir);
                    else performMove(dir);
                }
                return true;
            }

            case MotionEvent.ACTION_UP: {
                if (!tracking) return true;
                tracking = false;
                cancelLongPressCallback();
                if (longPressFired) {
                    longPressFired = false;
                    invalidate();
                    return true;
                }
                if (settingsOpen) {
                    handleSettingsTap(x, y);
                    invalidate();
                    return true;
                }
                if (pressedButton != 0 && hitButton(x, y) == pressedButton) {
                    int button = pressedButton;
                    pressedButton = 0;
                    handleButton(button);
                    invalidate();
                    return true;
                }
                if (!gestureConsumed && overlayMode == 0) {
                    float dx = x - downX;
                    float dy = y - downY;
                    float threshold = Math.max(touchSlop * 0.7f, dp(14f));
                    if (Math.abs(dx) > threshold || Math.abs(dy) > threshold) {
                        gestureConsumed = true;
                        int dir;
                        if (Math.abs(dx) > Math.abs(dy)) dir = dx > 0 ? GameLogic.RIGHT : GameLogic.LEFT;
                        else dir = dy > 0 ? GameLogic.DOWN : GameLogic.UP;
                        if (animating) queuePending(dir);
                        else performMove(dir);
                    }
                }
                pressedButton = 0;
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                cancelLongPressCallback();
                pressedButton = 0;
                pressedSeg = 0;
                invalidate();
                return true;
        }
        return true;
    }

    // ---------------------------------------------------------------- 长按呼出设置

    private void scheduleLongPress() {
        cancelLongPressCallback();
        if (settingsOpen || overlayMode != 0) return;
        longPressRunnable = new Runnable() {
            @Override
            public void run() {
                if (!tracking || gestureConsumed || pressedButton != 0) return;
                longPressFired = true;
                openSettings();
            }
        };
        handler.postDelayed(longPressRunnable, 430);
    }

    private void cancelLongPressCallback() {
        if (longPressRunnable != null) {
            handler.removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
    }

    private void openSettings() {
        settingsOpen = true;
        settingsStart = now();
        pressedButton = 0;
        pressedSeg = 0;
        cancelLongPressCallback();
        haptic(HapticFeedbackConstants.LONG_PRESS);
        relayout();
        invalidate();
    }

    public void closeSettings() {
        if (!settingsOpen) return;
        settingsOpen = false;
        settingsStart = 0;
        pressedSeg = 0;
        invalidate();
    }

    private void handleSettingsTap(float x, float y) {
        if (sheetClose.contains(x, y)) {
            closeSettings();
            return;
        }
        if (!sheetRect.contains(x, y)) {
            closeSettings();
            return;
        }
        if (bgSeg[0].contains(x, y)) {
            if (bgMode != BG_STARS) setBgMode(BG_STARS);
            return;
        }
        if (bgSeg[1].contains(x, y)) {
            if (bgMode != BG_SOLID) setBgMode(BG_SOLID);
            return;
        }
        int[] modes = {THEME_SYSTEM, THEME_LIGHT, THEME_DARK};
        for (int i = 0; i < 3; i++) {
            if (themeSeg[i].contains(x, y)) {
                if (themeMode != modes[i]) setThemeMode(modes[i]);
                return;
            }
        }
        if (hapticSeg[0].contains(x, y)) {
            if (!haptics) setHaptics(true);
            return;
        }
        if (hapticSeg[1].contains(x, y)) {
            if (haptics) setHaptics(false);
            return;
        }
    }

    private int hitButton(float x, float y) {
        if (overlayMode != 0) {
            if (overlayPrimary.contains(x, y)) return 3;
            if (overlaySecondary.contains(x, y)) return overlayMode == 2 ? 4 : 5;
            return 0;
        }
        if (hideFooter) {
            if (!compact) return 0;
        }
        if (!undoStack.isEmpty() && undoRect.contains(x, y)) return 1;
        if (newRect.contains(x, y)) return 2;
        return 0;
    }

    private void handleButton(int button) {
        switch (button) {
            case 1:
                undo();
                break;
            case 2:
                newGame();
                break;
            case 3:
                if (overlayMode == 2) dismissOverlay();
                else newGame();
                break;
            case 4: // 胜利后重新开始
                newGame();
                break;
            case 5: // 结束后撤销
                undo();
                break;
        }
    }

    // ---------------------------------------------------------------- 游戏操作

    private void performMove(int dir) {
        if (overlayMode != 0) return;
        if (animating) return;
        int[] before = logic.copyCells();
        int beforeScore = logic.getScore();
        GameLogic.MoveResult result = logic.move(dir);
        if (!result.moved) return;

        undoStack.push(new Snapshot(before, beforeScore));
        if (undoStack.size() > 8) undoStack.removeLast();

        System.arraycopy(before, 0, prevBoard, 0, GameLogic.CELLS);
        Arrays.fill(prevMoving, false);
        Arrays.fill(mergeMask, false);
        Arrays.fill(spawnMask, false);
        for (GameLogic.Slide s : result.slides) {
            prevMoving[s.fromRow * 4 + s.fromCol] = true;
        }
        System.arraycopy(result.mergedCells, 0, mergeMask, 0, GameLogic.CELLS);
        for (GameLogic.Spawn sp : result.spawns) {
            spawnMask[sp.row * 4 + sp.col] = true;
        }
        slides = result.slides;
        animStart = now();
        animating = true;

        if (result.gained > 0) {
            scorePopStart = animStart + SLIDE_MS;
            scoreFrom = beforeScore;
            scoreRollStart = animStart + SLIDE_MS;
            haptic(Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM
                    : HapticFeedbackConstants.LONG_PRESS);
        } else {
            haptic(HapticFeedbackConstants.KEYBOARD_TAP);
        }

        if (logic.maxValue() >= GameLogic.WIN_VALUE && !winShown) {
            winPending = true;
        }
        if (logic.getScore() > best) {
            best = logic.getScore();
        }
        persistSession();
        invalidate();
    }

    private void finishMove(long now) {
        animating = false;
        slides = new ArrayList<>();
        Arrays.fill(mergeMask, false);
        Arrays.fill(spawnMask, false);

        if (winPending) {
            winPending = false;
            winShown = true;
            pendingDirs.clear();
            showOverlay(2);
            return;
        }
        if (!logic.hasMoves()) {
            pendingDirs.clear();
            showOverlay(1);
            return;
        }
        // 手已经划出去了就立刻接上，动画之间不留空档
        Integer dir = pendingDirs.pollFirst();
        if (dir != null && now - pendingAt > PENDING_TTL_MS) dir = null;
        if (dir != null) performMove(dir);
    }

    private void queuePending(int dir) {
        if (overlayMode != 0) return;
        if (pendingDirs.size() >= 2) return; // 只预存两步，再多就丢掉，避免变成“自动连发”
        pendingDirs.addLast(dir);
        pendingAt = now();
    }

    private void showOverlay(int mode) {
        overlayMode = mode;
        overlayStart = now();
        pressedButton = 0;
        relayout();
        invalidate();
    }

    private void dismissOverlay() {
        overlayMode = 0;
        overlayStart = 0;
        relayout();
        invalidate();
    }

    private void newGame() {
        logic.reset();
        undoStack.clear();
        animating = false;
        pendingDirs.clear();
        slides.clear();
        Arrays.fill(mergeMask, false);
        Arrays.fill(spawnMask, false);
        winShown = false;
        winPending = false;
        overlayMode = 0;
        overlayStart = 0;
        scoreRollStart = 0;
        scorePopStart = 0;
        introStart = now();
        persistSession();
        relayout();
        haptic(HapticFeedbackConstants.KEYBOARD_TAP);
        invalidate();
    }

    private void undo() {
        if (undoStack.isEmpty()) return;
        Snapshot s = undoStack.pop();
        logic.restore(s.cells, s.score);
        animating = false;
        pendingDirs.clear();
        slides.clear();
        Arrays.fill(mergeMask, false);
        Arrays.fill(spawnMask, false);
        overlayMode = 0;
        overlayStart = 0;
        scoreRollStart = 0;
        scorePopStart = 0;
        toastText = "已撤销";
        toastStart = now();
        if (logic.getScore() > best) {
            best = logic.getScore();
        }
        persistSession();
        relayout();
        haptic(HapticFeedbackConstants.KEYBOARD_TAP);
        invalidate();
    }

    // ---------------------------------------------------------------- 工具

    /** 仅用于渲染测试的时钟覆盖，正式运行时保持 null。 */
    private static Long clockOverrideMs;

    private long now() {
        Long override = clockOverrideMs;
        return override != null ? override : System.nanoTime() / 1_000_000L;
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float easeOutCubic(float t) {
        float p = 1f - t;
        return 1f - p * p * p;
    }

    private static float easeOutQuad(float t) {
        return t * (2f - t);
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float p = t - 1f;
        return 1f + c3 * p * p * p + c1 * p * p;
    }
}
