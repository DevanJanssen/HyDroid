// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The device options, inside the game: a native panel drawn over it in the game's style, opened from the
 * settings button. The game's own settings screen is the client's and cannot take new entries, so the
 * options that only exist here live in this panel instead of in the launcher. It is laid out for a small
 * landscape screen and works with touch and with a gamepad: LB and RB change the section, the D-pad
 * moves, A selects and B closes.
 */
final class GameSettingsPanel extends FrameLayout {
    private static final int BG = 0xF7141A26, RAIL = 0xFF0F141E, ROW = 0xFF1D2636, ROW_FOCUS = 0xFF27334A,
        EDGE = 0xFF2E3B54, TEXT = 0xFFFFFFFF, HINT = 0xFFB4BFD4, ACCENT = 0xFFF2B33D, ON_ACCENT = 0xFF141409;
    private static final String PERFORMANCE = "Performance", SECOND = "Second screen", TOUCH = "Touch controls",
        WORLDS = "Worlds";

    private final HytaleActivity activity;
    private final GamepadOverlay pad;
    private final SecondScreen second;
    private final Typeface bold, regular;
    private final LinearLayout rail, page, footer;
    private final ScrollView scroll;
    private String section = PERFORMANCE;

    GameSettingsPanel(HytaleActivity activity, GamepadOverlay pad, SecondScreen second) {
        super(activity);
        this.activity = activity;
        this.pad = pad;
        this.second = second;
        bold = activity.gameFont("ExtraBold");
        regular = activity.gameFont("SemiBold");
        setVisibility(GONE);
        setClickable(true); // swallows every touch, so nothing reaches the game or the controls
        setFocusableInTouchMode(true); // and every button
        setDefaultFocusHighlightEnabled(false);
        setBackgroundColor(0x99000000);

        LinearLayout card = new LinearLayout(activity);
        card.setBackground(box(BG, EDGE, dp(1)));
        card.setClipToOutline(true);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(24), dp(16), dp(24), dp(16));
        addView(card, lp);

        rail = column();
        rail.setPadding(dp(14), dp(16), dp(14), dp(14));
        rail.setBackgroundColor(RAIL);
        card.addView(rail, new LinearLayout.LayoutParams(dp(204), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout right = column();
        card.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        scroll = new ScrollView(activity);
        scroll.setFocusable(false); // only its rows can be selected
        page = column();
        page.setPadding(dp(20), dp(16), dp(20), dp(16));
        scroll.addView(page);
        right.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        footer = new LinearLayout(activity);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(20), dp(8), dp(20), dp(8));
        footer.setBackgroundColor(RAIL);
        footer.addView(text("Restart the game to apply your changes.", 14, ACCENT, regular),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView restart = button("Restart now", true);
        restart.setOnClickListener(v -> activity.restartGame());
        footer.addView(restart);
        right.addView(footer);
    }

    void show() {
        pad.panelOpened();
        setVisibility(VISIBLE);
        open(section);
    }

    void hide() {
        setVisibility(GONE);
        HytaleActivity.focusGame();
        pad.panelClosed();
    }

    boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    /** Keeps the selection inside the panel. */
    @Override
    public View focusSearch(View focused, int direction) {
        return FocusFinder.getInstance().findNextFocus(this, focused, direction);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                // Nothing is selected after a touch or in a new section: the first press selects the first row.
                if (isFocused()) {
                    if (down)
                        page.requestFocus();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            case KeyEvent.KEYCODE_BUTTON_A:
                View focused = findFocus();
                if (down && focused != null && focused != this)
                    focused.performClick();
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
                if (event.getAction() == KeyEvent.ACTION_UP) // not before, or the game would get the release
                    hide();
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (down) {
                    List<String> all = sections();
                    int step = event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : all.size() - 1;
                    open(all.get((all.indexOf(section) + step) % all.size()));
                    page.requestFocus();
                }
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    // ---- sections -------------------------------------------------------------------------------

    /** Only what this device can use: no touch controls next to a real gamepad, for example. */
    private List<String> sections() {
        List<String> all = new ArrayList<>();
        all.add(PERFORMANCE);
        if (second.available())
            all.add(SECOND);
        if (!pad.hasPhysicalGamepad())
            all.add(TOUCH);
        all.add(WORLDS);
        return all;
    }

    private void open(String wanted) {
        List<String> all = sections();
        section = all.contains(wanted) ? wanted : PERFORMANCE;
        requestFocus(); // the selected view goes away, and the game must not get the focus

        rail.removeAllViews();
        TextView title = text("SETTINGS", 22, TEXT, bold);
        title.setPadding(dp(8), 0, 0, dp(12));
        rail.addView(title);
        for (String name : all) {
            boolean here = name.equals(section);
            TextView tab = text(name, 16, here ? ACCENT : HINT, bold);
            tab.setPadding(dp(12), dp(11), dp(8), dp(11));
            tab.setBackground(focusable(here ? ROW : RAIL));
            tab.setFocusable(true);
            tab.setOnClickListener(v -> {
                open(name);
                page.requestFocus();
            });
            rail.addView(tab, below(0));
        }
        rail.addView(new View(activity), new LinearLayout.LayoutParams(0, 0, 1));
        if (pad.hasPhysicalGamepad())
            rail.addView(text("LB / RB  Section\nA  Select     B  Close", 12, HINT, regular), below(0));
        TextView close = button("Close", false);
        close.setOnClickListener(v -> hide());
        rail.addView(close, below(10));

        page.removeAllViews();
        scroll.scrollTo(0, 0);
        if (section.equals(PERFORMANCE))
            performance();
        else if (section.equals(SECOND))
            secondScreen();
        else if (section.equals(TOUCH))
            touch();
        else
            toggle("Prepare new worlds", "Creates 1 km of land around you before you first play a new world, so exploring runs smoother. Takes a few minutes. You can skip it.",
                GameSettings.pregenerate(activity), on -> GameSettings.setPregenerate(activity, on));
        refreshRestart();
    }

    private void performance() {
        LinearLayout chips = new LinearLayout(activity);
        for (int height : GameSettings.RESOLUTIONS) {
            boolean on = GameSettings.renderHeight(activity) == height;
            TextView chip = text(height == 0 ? "Game" : height + "p", 15, on ? ON_ACCENT : TEXT, bold);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, dp(9), 0, dp(9));
            chip.setBackground(focusable(on ? ACCENT : BG));
            chip.setFocusable(true);
            int index = chips.getChildCount();
            chip.setOnClickListener(v -> {
                GameSettings.setRenderHeight(activity, height);
                open(section);
                ((ViewGroup) ((ViewGroup) page.getChildAt(0)).getChildAt(2)).getChildAt(index).requestFocus();
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            cp.leftMargin = index == 0 ? 0 : dp(8);
            chips.addView(chip, cp);
        }
        wide("3D resolution", "Lower runs faster and cooler. Menus and text stay sharp. \"Game\" follows Hytale's own setting.", chips);
        toggle("Battery mode", "Plays at about 45 FPS instead of 60, or 30 if the screen has no such mode. Saves battery and heat.",
            GameSettings.batterySaver(activity), on -> GameSettings.setBatterySaver(activity, on));
        toggle("Lighter textures", "Loads large textures at half size. Uses less memory and looks slightly softer up close.",
            GameSettings.halfTextures(activity), on -> GameSettings.setHalfTextures(activity, on));
    }

    private void secondScreen() {
        toggle("Use the second screen", "Shows the map, inventory, and settings of your own worlds. After turning it on, open the world again.",
            GameSettings.secondScreen(activity), on -> {
                GameSettings.setSecondScreen(activity, on);
                second.installPlugin();
                second.update();
                open(section); // the options below come and go with it
                page.requestFocus();
            });
        if (!GameSettings.secondScreen(activity))
            return;
        toggle("Compass", "On: the compass is next to the map. Off: it stays on the main screen.",
            GameSettings.secondCompass(activity), on -> {
                GameSettings.setSecondCompass(activity, on);
                second.update();
            });
        toggle("Map icons", "Your markers, the spawn point, and other places on the map.",
            GameSettings.secondMarkers(activity), on -> {
                GameSettings.setSecondMarkers(activity, on);
                second.update();
            });
        toggle("Biome", "The name of the area you are in.",
            GameSettings.secondBiome(activity), on -> {
                GameSettings.setSecondBiome(activity, on);
                second.update();
            });
        toggle("Coordinates", "Your X, Y, and Z position.",
            GameSettings.secondCoordinates(activity), on -> {
                GameSettings.setSecondCoordinates(activity, on);
                second.update();
            });
    }

    private void touch() {
        toggle("Tap the screen to act", "Tap anywhere to use or place, hold to break or attack, drag to look around. The crosshair stays in the center and the attack button is hidden.",
            GameSettings.touchAim(activity), on -> {
                GameSettings.setTouchAim(activity, on);
                pad.reloadSettings();
            });
        SeekBar size = new SeekBar(activity);
        size.setMax(100); // 60% to 160%
        size.setProgress(Math.round((GameSettings.controlSize(activity) - 0.6f) * 100));
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser)
                    return;
                GameSettings.setControlSize(activity, 0.6f + progress / 100f);
                pad.reloadSettings();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        wide("Button size", "Makes all on-screen buttons larger or smaller.", size);
        TextView edit = button("Move buttons and change opacity", true);
        edit.setOnClickListener(v -> {
            hide();
            pad.startEditor();
        });
        page.addView(edit, below(0));
    }

    private void refreshRestart() {
        footer.setVisibility(GameSettings.restartNeeded(activity) ? VISIBLE : GONE);
    }

    // ---- small view helpers ---------------------------------------------------------------------

    private interface OnChange {
        void changed(boolean on);
    }

    /** A row with a switch. The whole row can be pressed. */
    private void toggle(String label, String hint, boolean on, OnChange change) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(focusable(ROW));
        row.setFocusable(true);
        row.addView(words(label, hint), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView state = text("", 15, TEXT, bold);
        state.setGravity(Gravity.CENTER);
        state.setPadding(0, dp(7), 0, dp(7));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(68), ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(16);
        row.addView(state, sp);
        boolean[] value = { on };
        Runnable paint = () -> {
            state.setText(value[0] ? "On" : "Off");
            state.setTextColor(value[0] ? ON_ACCENT : HINT);
            state.setBackground(value[0] ? box(ACCENT, ACCENT, 0) : box(BG, EDGE, dp(1)));
            row.setContentDescription(label + ", " + state.getText());
        };
        paint.run();
        row.setOnClickListener(v -> {
            value[0] = !value[0];
            paint.run();
            change.changed(value[0]);
            refreshRestart();
        });
        page.addView(row, below(0));
    }

    /** A row with its control below the text. */
    private void wide(String label, String hint, View control) {
        LinearLayout row = column();
        row.setPadding(dp(16), dp(12), dp(16), dp(14));
        row.setBackground(box(ROW, EDGE, dp(1)));
        row.addView(words(label, hint));
        row.addView(new View(activity), new LinearLayout.LayoutParams(0, dp(10)));
        row.addView(control, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(row, below(0));
    }

    private LinearLayout words(String label, String hint) {
        LinearLayout words = column();
        words.addView(text(label, 17, TEXT, bold));
        words.addView(text(hint, 13, HINT, regular));
        return words;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(top);
        lp.bottomMargin = dp(8);
        return lp;
    }

    private TextView text(String s, int sp, int color, Typeface font) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(font);
        return t;
    }

    private TextView button(String s, boolean accent) {
        TextView b = text(s, 15, accent ? ON_ACCENT : TEXT, bold);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setBackground(focusable(accent ? ACCENT : ROW));
        b.setFocusable(true);
        return b;
    }

    /** The selected item, for a gamepad, has a bright edge. */
    private Drawable focusable(int color) {
        StateListDrawable states = new StateListDrawable();
        int lit = color == ACCENT ? ACCENT : ROW_FOCUS;
        states.addState(new int[] { android.R.attr.state_focused }, box(lit, color == ACCENT ? TEXT : ACCENT, dp(2)));
        states.addState(new int[] { android.R.attr.state_pressed }, box(lit, EDGE, dp(1)));
        states.addState(new int[0], box(color, color == RAIL ? RAIL : EDGE, dp(1)));
        return states;
    }

    private GradientDrawable box(int color, int edge, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setStroke(width, edge);
        d.setCornerRadius(dp(4));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
