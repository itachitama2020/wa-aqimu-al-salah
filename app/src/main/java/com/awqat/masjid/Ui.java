package com.awqat.masjid;

import android.content.Context;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.os.Build;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.TextView;

final class Ui {
    static int BG, PAPER, INK, SUB, ACCENT, SOFT, LINE, RED, GOLD, VIBRATION;
    static final int TOUCH_TARGET_DP = 48;
    static final int STEP_HEIGHT_DP = 54;
    static final int CARD_RADIUS_DP = 20;
    static final int CONTROL_RADIUS_DP = 12;
    private static final int CONTROL_LABEL_SP = 14;
    private static boolean darkPalette;
    private static boolean calmPalette;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Context context;

    Ui(Context context) {
        this.context = context;
    }

    static void applyColors(Context context, boolean dark) {
        darkPalette = dark;
        calmPalette = context instanceof LocalizedActivity activity && activity.calm();
        BG = context.getColor(calmPalette ? R.color.surface_background_calm : dark ? R.color.surface_background_dark : R.color.surface_background_light);
        PAPER = context.getColor(calmPalette ? R.color.surface_card_calm : dark ? R.color.surface_card_dark : R.color.surface_card_light);
        INK = context.getColor(calmPalette ? R.color.text_primary_calm : dark ? R.color.text_primary_dark : R.color.text_primary_light);
        SUB = context.getColor(calmPalette ? R.color.text_secondary_calm : dark ? R.color.text_secondary_dark : R.color.text_secondary_light);
        ACCENT = context.getColor(calmPalette ? R.color.accent_calm : dark ? R.color.accent_dark : R.color.accent_light);
        SOFT = context.getColor(calmPalette ? R.color.surface_selected_calm : dark ? R.color.surface_selected_dark : R.color.surface_selected_light);
        LINE = context.getColor(calmPalette ? R.color.divider_calm : dark ? R.color.divider_dark : R.color.divider_light);
        RED = context.getColor(dark ? R.color.error_dark : R.color.error_light);
        VIBRATION = context.getColor(dark ? R.color.prayer_vibration_dark : R.color.prayer_vibration_light);
        GOLD = context.getColor(R.color.accent_dark);
    }

    static void insetPage(Window window, View root, boolean dark) {
        if (root.getBackground() instanceof android.graphics.drawable.ColorDrawable fill && fill.getColor() == BG) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    calmPalette ? new int[]{0xFF05716A, BG, 0xFF325A90, 0xFF057172}
                    : dark ? new int[]{0xFF12494D, BG, 0xFF20345C, 0xFF104943}
                    : new int[]{0xFFB1EFDE, BG, 0xFFCDE5FF, 0xFFFFE6B5}));
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            // The window controller requires a decor view, which may not exist during onCreate.
            android.view.WindowInsetsController controller = window.getDecorView().getWindowInsetsController();
            int flags = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (controller != null) controller.setSystemBarsAppearance(dark ? 0 : flags, flags);
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(flags);
        }
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
    }

    int dp(float amount) {
        return Math.round(amount * context.getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setLayoutDirection(L10n.layout());
        return view;
    }

    LinearLayout row() {
        LinearLayout view = new LinearLayout(context);
        view.setLayoutDirection(L10n.layout());
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    TextView text(String value, int size, int color, boolean bold) {
        TextView view = new NumericTextView(context);
        styleText(view, value, size, color, bold);
        return view;
    }

    static float readableSize(float size) {
        return size + (size <= 12 ? 2 : size <= 19 ? 3 : 4);
    }

    private void styleText(TextView view, String value, int size, int color, boolean bold) {
        view.setText(value);
        view.setTextSize(readableSize(size));
        view.setTextColor(color);
        view.setTypeface(null, bold ? Typeface.BOLD : Typeface.NORMAL);
        view.setTextDirection(L10n.direction());
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    }

    TextView number(String value, int size, int color) {
        TextView view = text(value, size, color, true);
        view.setFontFeatureSettings("tnum");
        view.setTextDirection(View.TEXT_DIRECTION_LTR);
        return view;
    }

    static void numericInput(TextView field, int size) {
        field.setTextSize(readableSize(size));
        field.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        field.setFontFeatureSettings("tnum");
    }

    private static final class NumericTextView extends TextView {
        NumericTextView(Context context) {
            super(context);
        }

        @Override public void setText(CharSequence text, BufferType type) {
            SpannableString styled = null;
            if (text != null) {
                for (int start = 0; start < text.length();) {
                    if (!Character.isDigit(text.charAt(start))) {
                        start++;
                        continue;
                    }
                    int end = start + 1;
                    while (end < text.length() && Character.isDigit(text.charAt(end))) end++;
                    if (styled == null) styled = new SpannableString(text);
                    styled.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    start = end;
                }
            }
            super.setText(styled == null ? text : styled, type);
        }
    }

    GradientDrawable shape(int color, int radius) {
        boolean glazed = color == SOFT || color == PAPER || color == silver(false);
        GradientDrawable drawable = glazed && radius > 0 ? new GlassSurface(dp(radius),
                context.getResources().getDisplayMetrics().density, calmPalette, darkPalette) : new GradientDrawable();
        if (glazed) {
            drawable.setOrientation(GradientDrawable.Orientation.TL_BR);
            drawable.setColors(glass(color));
        } else {
            drawable.setColor(color);
        }
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private GradientDrawable bordered(int color, int radius, int stroke, int width) {
        GradientDrawable drawable = shape(color, radius);
        drawable.setStroke(dp(width), stroke);
        return drawable;
    }

    // Tinted highlights, without a white bloom. User-selected reminder colors remain unchanged.
    private int[] glass(int color) {
        if (calmPalette) {
            if (color == SOFT) return new int[]{0xEC635A3C, 0xBF374C3F, 0xD84D503A};
            if (color == PAPER) return new int[]{0xC42C6861, 0xA71C4954, 0xB1244763, 0xB021635E};
            return new int[]{0xD342615C, 0xCA24464C, 0xCD345354};
        }
        if (color == PAPER) {
            return darkPalette ? new int[]{0xC32A5059, 0xB1192B40, 0xB5204156}
                    : new int[]{0xDFF9FFF8, 0xA7FFFEF8, 0xD6FFF4E1};
        }
        int sheen = darkPalette ? 0xFF70BABA : 0xFFFFFAE9;
        return new int[]{androidx.core.graphics.ColorUtils.blendARGB(color, sheen, darkPalette ? .12f : .28f),
                androidx.core.graphics.ColorUtils.setAlphaComponent(color, 222),
                androidx.core.graphics.ColorUtils.setAlphaComponent(color, 246)};
    }

    GradientDrawable reminderSurface(int tint, boolean preset) {
        GradientDrawable card = shape(PAPER, CARD_RADIUS_DP);
        int[] colors = glass(PAPER);
        for (int i = 0; i < colors.length; i++) {
            colors[i] = androidx.core.graphics.ColorUtils.setAlphaComponent(
                    ReminderColors.blend(colors[i], tint, preset ? 19 : 12), Color.alpha(colors[i]));
        }
        card.setColors(colors);
        card.setStroke(dp(1), preset ? LINE : tint);
        return card;
    }

    GradientDrawable navigationSurface() {
        return shape(PAPER, 0);
    }

    GradientDrawable cardSurface() {
        return bordered(PAPER, CARD_RADIUS_DP, LINE, 1);
    }

    private int silver(boolean edge) {
        if (calmPalette) return edge ? 0xFF67928A : 0xFF335553;
        if (edge) return context.getColor(darkPalette ? R.color.metal_silver_dark_edge : R.color.metal_silver_edge);
        return context.getColor(darkPalette ? R.color.metal_silver_dark_light : R.color.metal_silver_light);
    }

    void action(View view, int color, int radius, Runnable run) {
        StateListDrawable fills = new StateListDrawable();
        fills.addState(new int[]{android.R.attr.state_focused}, bordered(color, radius, ACCENT, 2));
        fills.addState(new int[]{}, shape(color, radius));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(calmPalette ? 0x3068C9AB : 0x296A4619), fills, shape(PAPER, radius)));
        view.setOnClickListener(clicked -> run.run());
        view.setFocusable(true);
    }

    TextView button(String label, boolean primary, Runnable run) {
        return control(label, primary, false, run);
    }

    TextView quietButton(String label, Runnable run) {
        return control(label, false, true, run);
    }

    TextView stepButton(String label, int description, Runnable run) {
        return stepButton(label, description, run, null);
    }

    TextView stepButton(String label, int description, Runnable run, Runnable finish) {
        return stepButton(label, description, run, finish, () -> true);
    }

    TextView stepButton(String label, int description, Runnable run, Runnable finish,
                        java.util.function.BooleanSupplier canContinue) {
        TextView button = stepFace(label);
        button.setContentDescription(context.getString(description));
        new StepRepeat(button, run, finish, canContinue);
        return button;
    }

    LinearLayout.LayoutParams stepSize() {
        return new LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(STEP_HEIGHT_DP));
    }

    TextView stepFace(String label) {
        TextView button = button(label, false, null);
        button.setTextSize(readableSize(21));
        button.setPadding(0, 0, 0, 0);
        button.setBackground(new InsetDrawable(controlBackground(false, false), dp(1), 0, dp(1), 0));
        return button;
    }

    TextView selector(String label, Runnable run) {
        return button(label, false, run);
    }

    TextView updateButton(String label, Runnable run) {
        TextView button = button(label, true, run);
        int ink = context.getColor(R.color.update_button_orange);
        int outline = context.getColor(R.color.update_button_red);
        var states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, metallic(outline, 3));
        states.addState(new int[]{}, metallic(outline, 2));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x267A3608), states, shape(PAPER, CONTROL_RADIUS_DP)));
        button.setTextColor(ink);
        button.setTextSize(readableSize(20));
        button.setMinHeight(dp(64));
        button.setPaddingRelative(dp(16), dp(10), dp(16), dp(10));
        var download = context.getDrawable(R.drawable.ic_update_download).mutate();
        download.setTint(ink);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(download, null, null, null);
        button.setCompoundDrawablePadding(dp(8));
        return button;
    }

    private TextView control(String label, boolean primary, boolean quiet, Runnable run) {
        Button view = new Button(context, null, 0);
        int color = primary ? context.getColor(R.color.metal_gold_ink) : quiet ? ACCENT : INK;
        styleText(view, label, CONTROL_LABEL_SP, color, true);
        view.setAllCaps(false);
        view.setStateListAnimator(null);
        view.setGravity(Gravity.CENTER);
        view.setPaddingRelative(dp(10), dp(7), dp(10), dp(7));
        view.setMinHeight(dp(TOUCH_TARGET_DP));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{SUB, color}));
        view.setBackground(controlBackground(primary, quiet));
        if (run != null) view.setOnClickListener(clicked -> run.run());
        return view;
    }

    private RippleDrawable controlBackground(boolean primary, boolean quiet) {
        StateListDrawable surfaces = new StateListDrawable();
        int fill = quiet ? Color.TRANSPARENT : silver(false);
        int edge = quiet ? Color.TRANSPARENT : silver(true);
        surfaces.addState(new int[]{-android.R.attr.state_enabled}, bordered(BG, CONTROL_RADIUS_DP, LINE, 1));
        surfaces.addState(new int[]{android.R.attr.state_focused}, primary ? metallic(context.getColor(R.color.metal_gold_ink), 2)
                : bordered(fill, CONTROL_RADIUS_DP, ACCENT, 2));
        surfaces.addState(new int[]{}, primary ? metallic(context.getColor(R.color.metal_gold_edge), 1)
                : bordered(fill, CONTROL_RADIUS_DP, edge, 1));
        return new RippleDrawable(ColorStateList.valueOf(calmPalette ? 0x3468C9AB : 0x326A4619), surfaces, shape(PAPER, CONTROL_RADIUS_DP));
    }

    private GradientDrawable metallic(int stroke, int width) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                calmPalette ? new int[]{0xFFF2D295, 0xFFDCB674, 0xFFEAC789}
                        : new int[]{context.getColor(R.color.metal_gold_light), context.getColor(R.color.metal_gold_mid)});
        fill.setCornerRadius(dp(CONTROL_RADIUS_DP));
        fill.setStroke(dp(width), stroke);
        return fill;
    }

    void segments(LinearLayout row) {
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        row.setBackground(bordered(silver(false), 15, silver(true), 1));
    }

    TextView segment(String label, boolean selected, Runnable run) {
        TextView button = quietButton(label, run);
        styleSegment(button, selected, run);
        return button;
    }

    void styleSegment(TextView button, boolean selected, Runnable run) {
        button.setSelected(selected);
        button.setTextColor(selected ? ACCENT : SUB);
        button.setPaddingRelative(dp(5), dp(5), dp(5), dp(5));
        action(button, selected ? SOFT : Color.TRANSPARENT, 10, run);
    }

    void field(TextView field) {
        int focusStroke = 2;
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, bordered(PAPER, CONTROL_RADIUS_DP, ACCENT, focusStroke));
        states.addState(new int[]{}, bordered(silver(false), CONTROL_RADIUS_DP, silver(true), 1));
        field.setBackground(states);
        field.setIncludeFontPadding(false);
        field.setPadding(0, 0, 0, 0);
        field.setMinHeight(dp(TOUCH_TARGET_DP));
    }

    void showDialog(AlertDialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            GradientDrawable panel = cardSurface();
            panel.setColor(PAPER);
            window.setBackgroundDrawable(new InsetDrawable(panel, dp(14), dp(8), dp(14), dp(8)));
            window.getDecorView().setLayoutDirection(L10n.layout());
        }
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positive != null) {
            positive.setAllCaps(false);
            positive.setTextColor(context.getColor(R.color.metal_gold_ink));
            positive.setMinHeight(dp(TOUCH_TARGET_DP));
            positive.setPaddingRelative(dp(14), dp(6), dp(14), dp(6));
            positive.setBackground(controlBackground(true, false));
        }
        for (int which : new int[]{AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE}) {
            Button button = dialog.getButton(which);
            if (button != null) {
                button.setAllCaps(false);
                button.setTextColor(ACCENT);
            }
        }
        Button action = positive != null ? positive : dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (action != null && action.getParent() instanceof View bar) {
            bar.setPaddingRelative(bar.getPaddingStart(), bar.getPaddingTop(), bar.getPaddingEnd(),
                    Math.max(bar.getPaddingBottom(), dp(12)));
        }
    }

    LinearLayout card(LinearLayout container) {
        LinearLayout card = column();
        card.setBackground(cardSurface());
        card.setClipToOutline(true);
        container.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    void gap(LinearLayout container, int height) {
        container.addView(new View(context), new LinearLayout.LayoutParams(1, dp(height)));
    }

    void line(LinearLayout container) {
        View line = new View(context);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(1));
        params.setMarginStart(dp(14));
        params.setMarginEnd(dp(14));
        container.addView(line, params);
    }

    void pad(View view, int side, int top, int bottom) {
        view.setPaddingRelative(dp(side), dp(top), dp(side), dp(bottom));
    }

    void weighted(LinearLayout row, View view) {
        row.addView(view, new LinearLayout.LayoutParams(0, WRAP, 1));
    }

    TextView title(LinearLayout parent, String label) {
        TextView view = text(label, 19, INK, true);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        pad(view, 1, 0, 8);
        parent.addView(view);
        return view;
    }

    View icon(String name, int color, int size) {
        return new Symbol(context, name, color, size);
    }

    View quietModeIcon(AppSettings.MuteMode mode, int color, int size) {
        return icon(quietModeGlyph(mode), color, size);
    }

    static int quietModeColor(AppSettings.MuteMode mode) {
        return switch (mode) {
            case OFF -> ACCENT;
            case VIBRATE -> VIBRATION;
            case SILENT -> SUB;
            case DND -> RED;
        };
    }

    static String quietModeGlyph(AppSettings.MuteMode mode) {
        if (mode == null) return "speaker";
        return switch (mode) {
            case OFF -> "speaker";
            case VIBRATE -> "speaker-muted-vibrate";
            case SILENT -> "speaker-muted";
            case DND -> "dnd";
        };
    }

    private final class Symbol extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String name;
        private final int size;

        Symbol(Context context, String name, int color, int size) {
            super(context);
            this.name = name;
            this.size = dp(size);
            paint.setColor(color);
            paint.setStrokeWidth(1.65f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(resolveSize(size, widthSpec), resolveSize(size, heightSpec));
        }

        @Override protected void onDraw(Canvas c) {
            float side = Math.min(Math.min(getWidth(), getHeight()), size);
            c.save();
            c.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
            c.scale(side / 24, side / 24);
            switch (name) {
                case "home":
                    path(c, 3, 10, 12, 3, 21, 10, 21, 21, 15, 21, 15, 14, 9, 14, 9, 21, 3, 21, 3, 10);
                    break;
                case "calendar":
                    c.drawRoundRect(3, 5, 21, 21, 2, 2, paint);
                    path(c, 3, 10, 21, 10);
                    path(c, 7, 3, 7, 7);
                    path(c, 17, 3, 17, 7);
                    path(c, 7, 15, 9, 15);
                    path(c, 12, 15, 14, 15);
                    break;
                case "share":
                    path(c, 7, 11, 16, 6);
                    path(c, 7, 13, 16, 18);
                    c.drawCircle(5, 12, 2.4f, paint);
                    c.drawCircle(18, 5, 2.4f, paint);
                    c.drawCircle(18, 19, 2.4f, paint);
                    break;
                case "back-ltr":
                    path(c, 12, 5, 5, 12, 12, 19);
                    path(c, 5, 12, 20, 12);
                    break;
                case "back-rtl":
                    path(c, 12, 5, 19, 12, 12, 19);
                    path(c, 4, 12, 19, 12);
                    break;
                case "search":
                    c.drawCircle(10, 10, 5.5f, paint);
                    path(c, 14, 14, 20, 20);
                    break;
                case "close":
                    path(c, 6, 6, 18, 18);
                    path(c, 18, 6, 6, 18);
                    break;
                case "add":
                    path(c, 5, 12, 19, 12);
                    path(c, 12, 5, 12, 19);
                    break;
                case "star":
                case "star-filled":
                    if (name.equals("star-filled")) paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    path(c, 12, 3, 14.7f, 8.8f, 21, 9.6f, 16.4f, 14, 17.5f, 20.5f,
                            12, 17.4f, 6.5f, 20.5f, 7.6f, 14, 3, 9.6f, 9.3f, 8.8f, 12, 3);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "edit":
                    path(c, 4, 20, 5.5f, 14, 15.5f, 4, 20, 8.5f, 10, 18.5f, 4, 20);
                    path(c, 13.8f, 5.8f, 18.2f, 10.2f);
                    break;
                case "list":
                    path(c, 4, 6, 20, 6);
                    path(c, 4, 12, 20, 12);
                    path(c, 4, 18, 16, 18);
                    break;
                case "eye":
                case "eye-off":
                    c.drawOval(3, 6, 21, 18, paint);
                    c.drawCircle(12, 12, 2.75f, paint);
                    if (name.equals("eye-off")) path(c, 4, 3, 20, 21);
                    break;
                case "bell":
                    path(c, 4, 17, 6, 14, 6, 9, 8, 5, 12, 4, 16, 5, 18, 9, 18, 14, 20, 17, 4, 17);
                    c.drawArc(9, 16, 15, 22, 20, 140, false, paint);
                    break;
                case "dnd":
                    c.drawCircle(12, 12, 9, paint);
                    path(c, 7, 12, 17, 12);
                    break;
                case "alerts-blocked": {
                    float width = paint.getStrokeWidth();
                    paint.setStrokeWidth(3);
                    c.drawCircle(12, 12, 8.5f, paint);
                    c.drawLine(6, 6, 18, 18, paint);
                    paint.setStrokeWidth(width);
                    break;
                }
                case "speaker":
                case "speaker-muted":
                case "speaker-muted-vibrate":
                    path(c, 3, 9, 7, 9, 12, 5, 12, 19, 7, 15, 3, 15, 3, 9);
                    if (name.equals("speaker")) {
                        c.drawArc(11, 8, 18, 16, -58, 116, false, paint);
                        c.drawArc(10, 4, 22, 20, -58, 116, false, paint);
                    } else {
                        float width = paint.getStrokeWidth();
                        paint.setStrokeWidth(2.4f);
                        path(c, 4, 3.5f, 16, 20.5f);
                        paint.setStrokeWidth(width);
                        if (name.equals("speaker-muted-vibrate")) {
                            path(c, 21, 5, 17.5f, 8.5f, 21, 12, 17.5f, 15.5f, 21, 19);
                        }
                    }
                    break;
                case "settings":
                    c.drawCircle(12, 12, 4, paint);
                    c.drawCircle(12, 12, 8, paint);
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45, 12, 12);
                        c.drawLine(12, 2, 12, 4, paint);
                        c.restore();
                    }
                    break;
                case "pin":
                    Path pin = new Path();
                    pin.moveTo(12, 22);
                    pin.cubicTo(4, 14, 4, 12, 4, 10);
                    pin.cubicTo(4, 0.5f, 20, 0.5f, 20, 10);
                    pin.cubicTo(20, 12, 20, 14, 12, 22);
                    c.drawPath(pin, paint);
                    c.drawCircle(12, 10, 2.5f, paint);
                    break;
                case "compass":
                    c.drawCircle(12, 12, 9, paint);
                    path(c, 8, 16, 10, 10, 16, 8, 14, 14, 8, 16);
                    break;
                case "beads":
                    c.drawCircle(12, 4, 2, paint);
                    c.drawCircle(6, 8, 2, paint);
                    c.drawCircle(6, 15, 2, paint);
                    c.drawCircle(18, 8, 2, paint);
                    c.drawCircle(18, 15, 2, paint);
                    c.drawCircle(12, 19, 2, paint);
                    break;
                case "prayer-hands":
                    path(c, 4, 21, 2, 16, 2, 11, 4, 8, 5, 4, 7, 4, 8, 12, 10, 14, 10, 20, 4, 21);
                    path(c, 20, 21, 22, 16, 22, 11, 20, 8, 19, 4, 17, 4, 16, 12, 14, 14, 14, 20, 20, 21);
                    path(c, 4, 21, 4, 17, 6, 15, 6, 11);
                    path(c, 20, 21, 20, 17, 18, 15, 18, 11);
                    break;
                case "check":
                    c.drawRoundRect(4, 4, 20, 20, 4, 4, paint);
                    path(c, 8, 12, 11, 15, 16, 9);
                    break;
                case "lock":
                case "unlock":
                    c.drawRoundRect(5, 10, 19, 21, 2, 2, paint);
                    c.drawArc(8, 3, 16, 11, 180, 180, false, paint);
                    path(c, 8, 7, 8, 10);
                    if (name.equals("lock")) path(c, 16, 7, 16, 10);
                    path(c, 12, 14, 12, 17);
                    break;
                case "moon":
                    Path moon = new Path();
                    moon.moveTo(13, 3);
                    moon.cubicTo(3, 3, 0, 15, 9, 20);
                    moon.cubicTo(15, 23, 20, 19, 21, 15);
                    moon.cubicTo(14, 19, 7, 11, 13, 3);
                    c.drawPath(moon, paint);
                    break;
                case "morning-star":
                    paint.setStyle(Paint.Style.FILL);
                    path(c, 12, 1, 14.6f, 8.2f, 20.5f, 3.5f, 15.8f, 9.4f,
                            23, 12, 15.8f, 14.6f, 20.5f, 20.5f, 14.6f, 15.8f, 12, 23,
                            9.4f, 15.8f, 3.5f, 20.5f, 8.2f, 14.6f, 1, 12, 8.2f, 9.4f,
                            3.5f, 3.5f, 9.4f, 8.2f, 12, 1);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case "sunrise":
                    c.drawArc(6.7f, 10.7f, 17.3f, 21.3f, 180, 180, false, paint);
                    path(c, 2, 16, 22, 16);
                    path(c, 5, 20, 19, 20);
                    path(c, 12, 4, 12, 7);
                    path(c, 4, 7.5f, 6, 10);
                    path(c, 20, 7.5f, 18, 10);
                    break;
                case "sunset":
                    c.drawArc(6, 9, 18, 21, 180, 180, false, paint);
                    path(c, 2, 16, 22, 16);
                    path(c, 5, 20, 19, 20);
                    path(c, 12, 4, 12, 6);
                    break;
                case "sun":
                    c.drawCircle(12, 12, 4.2f, paint);
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45, 12, 12);
                        c.drawLine(12, 2, 12, 4.3f, paint);
                        c.restore();
                    }
                    break;
                default:
                    path(c, 14, 7, 9, 12, 14, 17);
                    break;
            }
            c.restore();
        }

        private void path(Canvas canvas, float... points) {
            Path path = new Path();
            path.moveTo(points[0], points[1]);
            for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
            canvas.drawPath(path, paint);
        }
    }
}
