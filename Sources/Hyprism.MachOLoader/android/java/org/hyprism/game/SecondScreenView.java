// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hyprism.game;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What SecondScreen shows: the Map, Inventory and Settings tabs and the hotbar, drawn with the images of
 * the installed game. The data comes from the world server's plugin (server/map). Everything is drawn
 * for a screen 1240 wide and scaled to the real one; drawing a control also registers its touch area.
 */
final class SecondScreenView extends View {
    private static final String TAG = "HytaleHost";
    private static final int BG = 0xFF0C151E, BOX = 0xFF16212F, EDGE = 0xFF2D3949, TEXT = 0xFFEDF3FA,
        HINT = 0xFF98A2B1, TITLE = 0xFFB4C8C9, GOLD = 0xFFEDAB34;
    private static final int MAP = 0, INVENTORY = 1, SETTINGS = 2;
    private static final String[] TABS = { "Map", "Inventory", "Settings" };
    private static final float WIDTH = 1240, HEIGHT = 1080, GAP = 12, TAB_HEIGHT = 92, BAR_HEIGHT = 140,
        ART_SCALE = 0.8f; // the game's images have 2 pixels per unit, and its units are drawn 1.6 large

    private static final int CHUNK = 32, KEEP = 20;
    private static final float BLOCK = 4, MIN_ZOOM = 0.5f, MAX_ZOOM = 4; // size of a block at 1x
    private static final String[] POINTS = { "N", "NE", "E", "SE", "S", "SW", "W", "NW" };
    private static final String MAP_ART = "Common/UI/WorldMap/", COMPASS = MAP_ART + "CompassBackground.png";

    // Inventory sections, with the game's own ids.
    private static final int HOTBAR = -1, STORAGE = -2, ARMOR = -3, UTILITY = -5, BACKPACK = -9, COLUMNS = 9;
    private static final String[] ARMOR_ICONS = { "Head", "Chest", "Hands", "Legs" };

    private static final class Marker {
        String image;
        double x, z;
    }

    private static final class Item {
        String icon, name, slotImage;
        int quantity;
        float durability;
    }

    private interface OnSlide {
        void to(float fraction);
    }

    /** A touch area: a button, a slider, or an inventory slot that an item can be dragged from and to. */
    private static final class Area {
        final RectF box = new RectF();
        Runnable tap;
        OnSlide slide;
        int section, slot = -1;
    }

    private final HytaleActivity activity;
    private final File socketFile, assets, textures;
    private final Typeface bold, regular;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tilePaint = new Paint();
    private final Path arrow = new Path();
    private final RectF box = new RectF();
    private final Rect part = new Rect();
    private final ScaleGestureDetector pinch;

    // Only used on the main thread.
    private final Map<Long, Bitmap> tiles = new HashMap<>();
    private final Map<String, Bitmap> images = new HashMap<>(); // null while loading or when missing
    private final Map<Integer, Item[]> inventory = new HashMap<>();
    private List<Marker> markers = new ArrayList<>();
    private boolean inWorld;
    private double x, y, z;
    private float heading;
    private String zone = "", biome = "";
    private int day, minute, activeSlot;

    private int tab = MAP;
    private float zoom = 1, unit = 1;
    private final List<Area> areas = new ArrayList<>();
    private Area touched;
    private int heldSection, heldSlot = -1; // the selected item
    private boolean dragging;
    private float touchX, touchY, downX, downY;
    private int lastFrames = -1, fps;
    private long lastFramesAt;
    private int viewDistance, fieldOfView;

    private ExecutorService loader;
    private ZipFile zip; // only used by the loader
    private volatile Thread reader;
    private volatile LocalSocket socket;

    SecondScreenView(android.content.Context context, HytaleActivity activity, File socketFile, File assets) {
        super(context);
        this.activity = activity;
        this.socketFile = socketFile;
        this.assets = assets;
        textures = activity.gameData("Shared/UI/Textures");
        bold = activity.gameFont("ExtraBold");
        regular = activity.gameFont("SemiBold");
        arrow.moveTo(0, -30);
        arrow.lineTo(21, 23);
        arrow.lineTo(0, 12);
        arrow.lineTo(-21, 23);
        arrow.close();
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * d.getScaleFactor()));
                invalidate();
                return true;
            }
        });
    }

    /** Frames the game has shown so far (sdl_scale.c). */
    private static native int nativeFrames();

    void applySettings() {
        sendHud();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loader = Executors.newSingleThreadExecutor();
        reader = new Thread(this::read, "SecondScreen");
        reader.start();
        post(everySecond);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(everySecond);
        loader.execute(this::closeAssets);
        loader.shutdown();
        Thread thread = reader;
        reader = null;
        thread.interrupt();
        try {
            LocalSocket open = socket;
            if (open != null)
                open.shutdownInput(); // ends a read in progress
        } catch (IOException e) {
            // Already closed.
        }
    }

    private final Runnable everySecond = new Runnable() {
        @Override public void run() {
            int frames = nativeFrames();
            long now = SystemClock.elapsedRealtime();
            if (lastFrames >= 0)
                fps = Math.round((frames - lastFrames) * 1000f / Math.max(1, now - lastFramesAt));
            lastFrames = frames;
            lastFramesAt = now;
            invalidate();
            postDelayed(this, 1000);
        }
    };

    // ---- data -----------------------------------------------------------------------------------

    private void read() {
        while (reader == Thread.currentThread()) {
            try (LocalSocket s = new LocalSocket()) {
                s.connect(new LocalSocketAddress(socketFile.getPath(), LocalSocketAddress.Namespace.FILESYSTEM));
                socket = s;
                post(this::sendHud);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
                while (reader == Thread.currentThread())
                    readMessage(in);
            } catch (IOException | RuntimeException e) {
                // No world is open, or it was just closed.
            }
            socket = null;
            post(this::clear);
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    // The messages are described in server/map/org/hydroid/map/MapPlugin.java.
    private void readMessage(DataInputStream in) throws IOException {
        int type = in.readByte();
        if (type == 1) {
            double px = in.readDouble(), py = in.readDouble(), pz = in.readDouble();
            float h = in.readFloat();
            String newZone = in.readUTF(), newBiome = in.readUTF();
            post(() -> {
                boolean moved = !inWorld || px != x || py != y || pz != z || h != heading;
                inWorld = true;
                x = px;
                y = py;
                z = pz;
                heading = h;
                zone = newZone;
                biome = newBiome;
                if (moved && tab == MAP)
                    invalidate();
            });
        } else if (type == 2) {
            int cx = in.readInt(), cz = in.readInt(), width = in.readShort(), height = in.readShort();
            byte[] pixels = new byte[width * height * 2];
            in.readFully(pixels);
            Bitmap tile = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);
            tile.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
            post(() -> tiles.put(key(cx, cz), tile));
        } else if (type == 3) {
            post(this::clear);
        } else if (type == 4) {
            List<Marker> list = new ArrayList<>();
            for (int n = in.readShort(); n > 0; n--) {
                Marker m = new Marker();
                m.image = MAP_ART + "MapMarkers/" + in.readUTF();
                m.x = in.readDouble();
                m.z = in.readDouble();
                list.add(m);
            }
            post(() -> {
                markers = list;
                // Same distance as the server's, plus a margin: it sends these again on return.
                int cx = (int) Math.floor(x) >> 5, cz = (int) Math.floor(z) >> 5;
                tiles.keySet().removeIf(k -> Math.abs((int) (k >> 32) - cx) > KEEP || Math.abs((int) (long) k - cz) > KEEP);
                if (tab == MAP)
                    invalidate();
            });
        } else if (type == 5) {
            int newDay = in.readInt(), newMinute = in.readShort(), slot = in.readByte();
            Map<Integer, Item[]> sections = new HashMap<>();
            for (int n = in.readByte(); n > 0; n--) {
                int section = in.readByte();
                Item[] items = new Item[in.readShort()];
                for (int i = 0; i < items.length; i++)
                    items[i] = readItem(in);
                sections.put(section, items);
            }
            post(() -> {
                day = newDay;
                minute = newMinute;
                activeSlot = slot;
                inventory.clear();
                inventory.putAll(sections);
                if (item(heldSection, heldSlot) == null)
                    heldSlot = -1;
                invalidate();
            });
        } else {
            throw new IOException("unknown message " + type);
        }
    }

    private static Item readItem(DataInputStream in) throws IOException {
        int quantity = in.readInt();
        if (quantity == 0)
            return null;
        Item item = new Item();
        item.quantity = quantity;
        item.icon = "Common/" + in.readUTF();
        item.name = in.readUTF();
        item.slotImage = "Common/" + in.readUTF();
        item.durability = in.readFloat();
        return item;
    }

    private void clear() {
        tiles.clear();
        inventory.clear();
        markers = new ArrayList<>();
        inWorld = false;
        heldSlot = -1;
        invalidate();
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    private Item item(int section, int slot) {
        Item[] items = inventory.get(section);
        return items == null || slot < 0 || slot >= items.length ? null : items[slot];
    }

    private void send(int type, int... values) {
        LocalSocket open = socket;
        if (open == null)
            return;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(type);
            for (int value : values)
                if (type == 1)
                    out.writeByte(value);
                else
                    out.writeInt(value);
            open.getOutputStream().write(bytes.toByteArray());
        } catch (IOException e) {
            // The world was just closed.
        }
    }

    /** Hides the parts of the game's HUD that are on this screen now. */
    private void sendHud() {
        send(1, (tab == MAP && GameSettings.secondCompass(activity) ? 1 : 0)
            | (GameSettings.hotbarPlace(activity) != GameSettings.HOTBAR_CLASSIC ? 2 : 0));
    }

    /** An image of the game's interface by name, or of Assets.zip by its full path; null until it is loaded. */
    private Bitmap image(String name) {
        if (!images.containsKey(name)) {
            images.put(name, null);
            try {
                loader.execute(() -> {
                    Bitmap loaded = load(name);
                    if (loaded != null)
                        post(() -> {
                            images.put(name, loaded);
                            invalidate();
                        });
                });
            } catch (RejectedExecutionException e) {
                // The screen is closing.
            }
        }
        return images.get(name);
    }

    private Bitmap load(String name) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        if (name.equals("avatar"))
            return loadAvatar(options);
        if (!name.startsWith("Common/"))
            return BitmapFactory.decodeFile(new File(textures, name + ".png").getPath(), options);
        try {
            if (zip == null)
                zip = new ZipFile(assets);
            ZipEntry entry = zip.getEntry(name);
            if (entry == null)
                entry = zip.getEntry(name.replace(".png", "@2x.png"));
            if (entry == null)
                return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return BitmapFactory.decodeStream(in, null, options);
            }
        } catch (IOException e) {
            Log.w(TAG, "second screen image not loaded: " + e);
            return null;
        }
    }

    /** The picture of the player's character that the game saves for its menu. */
    private Bitmap loadAvatar(BitmapFactory.Options options) {
        File[] files = new File(activity.getExternalFilesDir(null), "UserData/CachedAvatarPreviews").listFiles();
        File newest = null;
        for (File file : files == null ? new File[0] : files)
            if (newest == null || file.lastModified() > newest.lastModified())
                newest = file;
        return newest == null ? null : BitmapFactory.decodeFile(newest.getPath(), options);
    }

    private void closeAssets() {
        try {
            if (zip != null)
                zip.close();
        } catch (IOException e) {
            // Nothing was written.
        }
        zip = null;
    }

    // ---- touch ----------------------------------------------------------------------------------

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (tab == MAP)
            pinch.onTouchEvent(event);
        touchX = event.getX() / unit;
        touchY = event.getY() / unit;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = touchX;
                downY = touchY;
                dragging = false;
                touched = areaAt(touchX, touchY);
                slide();
                break;
            case MotionEvent.ACTION_MOVE:
                if (touched == null)
                    return true;
                slide();
                if (!dragging && touched.slot >= 0 && Math.hypot(touchX - downX, touchY - downY) > 24
                        && item(touched.section, touched.slot) != null) {
                    dragging = true;
                    heldSection = touched.section;
                    heldSlot = touched.slot;
                }
                break;
            case MotionEvent.ACTION_UP:
                Area released = areaAt(touchX, touchY);
                if (dragging) {
                    if (released != null && released.slot >= 0)
                        moveHeldTo(released.section, released.slot);
                } else if (touched != null && released != null && touched.box.equals(released.box)) {
                    if (touched.tap != null)
                        touched.tap.run();
                    else if (touched.slot >= 0)
                        tapSlot(touched.section, touched.slot);
                }
                touched = null;
                dragging = false;
                break;
            case MotionEvent.ACTION_CANCEL:
                touched = null;
                dragging = false;
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private Area areaAt(float px, float py) {
        for (Area area : areas)
            if (area.box.contains(px, py))
                return area;
        return null;
    }

    private void slide() {
        if (touched != null && touched.slide != null)
            touched.slide.to(Math.max(0, Math.min(1, (touchX - touched.box.left) / touched.box.width())));
    }

    private void tapSlot(int section, int slot) {
        if (heldSlot >= 0)
            moveHeldTo(section, slot);
        else if (item(section, slot) != null) {
            heldSection = section;
            heldSlot = slot;
        }
    }

    private void moveHeldTo(int section, int slot) {
        Item held = item(heldSection, heldSlot);
        if (held != null && (section != heldSection || slot != heldSlot))
            send(2, heldSection, heldSlot, held.quantity, section, slot);
        heldSlot = -1;
    }

    /** Half of the selected stack to the first free slot. */
    private void splitHeld() {
        int half = item(heldSection, heldSlot).quantity / 2;
        for (int section : new int[] { STORAGE, BACKPACK, HOTBAR }) {
            Item[] items = inventory.get(section);
            for (int i = 0; items != null && half > 0 && i < items.length; i++)
                if (items[i] == null) {
                    send(2, heldSection, heldSlot, half, section, i);
                    heldSlot = -1;
                    return;
                }
        }
    }

    private Area area(float left, float top, float right, float bottom) {
        Area area = new Area();
        area.box.set(left, top, right, bottom);
        areas.add(area);
        return area;
    }

    private boolean pressed(Area area) {
        return touched != null && touched.box.equals(area.box);
    }

    // ---- drawing --------------------------------------------------------------------------------

    @Override protected void onDraw(Canvas canvas) {
        areas.clear();
        canvas.drawColor(BG);
        unit = Math.min(getWidth() / WIDTH, getHeight() / HEIGHT);
        canvas.scale(unit, unit);
        float w = getWidth() / unit, top = 0, bottom = getHeight() / unit;

        int place = GameSettings.hotbarPlace(activity);
        if (inventory.containsKey(HOTBAR)) {
            if (place == GameSettings.HOTBAR_TOP) {
                drawHotbar(canvas, w, GAP);
                top = BAR_HEIGHT;
            } else if (place == GameSettings.HOTBAR_BOTTOM || tab == INVENTORY) {
                bottom -= BAR_HEIGHT;
                drawHotbar(canvas, w, bottom + GAP);
            }
        }
        drawTabs(canvas, w, top);
        box.set(GAP, top + TAB_HEIGHT + GAP, w - GAP, bottom - (bottom == getHeight() / unit ? GAP : 0));
        RectF page = new RectF(box);
        if (tab == SETTINGS)
            drawSettings(canvas, page);
        else if (!inWorld) {
            text(canvas, "No world open", page.centerX(), page.centerY() - 20, 46, TEXT, bold, Paint.Align.CENTER, page.width());
            text(canvas, "Open a world on this device to see your map and inventory here.", page.centerX(),
                page.centerY() + 32, 30, HINT, regular, Paint.Align.CENTER, page.width());
        } else if (tab == MAP)
            drawMapPage(canvas, page);
        else
            drawInventory(canvas, page);

        Item held = dragging ? item(heldSection, heldSlot) : null;
        if (held != null)
            picture(canvas, held.icon, touchX, touchY, 110, 220);
    }

    private void drawTabs(Canvas canvas, float w, float top) {
        float side = 150, width = (w - 2 * side) / TABS.length, middle = top + TAB_HEIGHT / 2;
        fill(canvas, 0, top, w, top + TAB_HEIGHT, BOX);
        fill(canvas, 0, top + TAB_HEIGHT - 2, w, top + TAB_HEIGHT, EDGE);
        text(canvas, DateFormat.getTimeFormat(getContext()).format(new Date()), side / 2, middle + 10, 28, HINT, bold,
            Paint.Align.CENTER, side - 10);
        int battery = getContext().getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        text(canvas, battery + "%", w - side / 2, middle + 10, 28, HINT, bold, Paint.Align.CENTER, side - 10);
        for (int i = 0; i < TABS.length; i++) {
            float left = side + i * width, right = left + width;
            int index = i;
            area(left, top, right, top + TAB_HEIGHT).tap = () -> open(index);
            if (i == tab) {
                paint.setShader(new LinearGradient(0, top + TAB_HEIGHT, 0, top + TAB_HEIGHT / 3, 0xFF402A1A, 0x0034271B, Shader.TileMode.CLAMP));
                paint.setColor(Color.WHITE);
                canvas.drawRect(left, top, right, top + TAB_HEIGHT, paint);
                paint.setShader(null);
                picture(canvas, "Controls/TabSelector", left + width / 2, top + TAB_HEIGHT - 15, 218, 255);
            }
            text(canvas, TABS[i].toUpperCase(Locale.ROOT), left + width / 2, middle + 11, 32, i == tab ? GOLD : HINT, bold,
                Paint.Align.CENTER, width - 20);
        }
    }

    private void open(int wanted) {
        tab = wanted;
        heldSlot = -1;
        viewDistance = GameSettings.gameValue(activity, GameSettings.VIEW_DISTANCE);
        fieldOfView = GameSettings.gameValue(activity, GameSettings.FIELD_OF_VIEW);
        sendHud();
    }

    // ---- map ------------------------------------------------------------------------------------

    private void drawMapPage(Canvas canvas, RectF page) {
        boolean compass = GameSettings.secondCompass(activity), coordinates = GameSettings.secondCoordinates(activity);
        float side = 220, left = page.left, right = page.right - side - GAP, middle = (left + right) / 2;
        border(canvas, left, page.top, right, page.bottom);
        canvas.save();
        canvas.clipRect(left + 10, page.top + 10, right - 10, page.bottom - 10);
        drawMap(canvas, middle, page.centerY(), right - left, page.height(), compass ? 70 : 0);
        if (compass)
            drawCompass(canvas, middle, page.top + 30, Math.min(2.4f, (right - left - 40) / 500));
        canvas.restore();

        // The bar beside the map: sections that share the space left over, so it is full at any height.
        boolean place = GameSettings.secondBiome(activity) && !(biome.isEmpty() && zone.isEmpty());
        float l = page.right - side, center = l + side / 2, top = page.top + 8, row = 42, size = 60;
        float used = 92 + (coordinates ? 34 + 3 * row : 0) + (place ? 68 : 0) + 72 + 100;
        float space = Math.max(0, (page.height() - 16 - used) / (3 + (coordinates ? 1 : 0) + (place ? 1 : 0)));
        border(canvas, l, page.top, page.right, page.bottom);

        top += space / 2;
        label(canvas, "DAY " + day, center, top);
        text(canvas, String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60), center, top + 72, 44, TEXT, bold,
            Paint.Align.CENTER, side - 32);
        top = divider(canvas, l, top + 92, space);

        if (coordinates) {
            double[] values = { x, y, z };
            int[] colors = { 0xFFE0617F, 0xFF7CCB62, 0xFF6FA5DE };
            label(canvas, "POSITION", center, top);
            for (int i = 0; i < 3; i++) {
                float baseline = top + 34 + i * row + 30;
                text(canvas, "XYZ".substring(i, i + 1), l + 32, baseline, 28, colors[i], bold, Paint.Align.LEFT, 30);
                text(canvas, String.valueOf((int) Math.floor(values[i])), page.right - 32, baseline, 28, TEXT, bold,
                    Paint.Align.RIGHT, side - 96);
            }
            top = divider(canvas, l, top + 34 + 3 * row, space);
        }
        if (place) {
            label(canvas, "BIOME", center, top);
            text(canvas, words(biome.isEmpty() ? zone : biome), center, top + 56, 25, TEXT, bold, Paint.Align.CENTER, side - 32);
            top = divider(canvas, l, top + 68, space);
        }
        label(canvas, "FPS", center, top);
        text(canvas, String.valueOf(fps), center, top + 60, 32, TEXT, bold, Paint.Align.CENTER, side - 32);
        top = divider(canvas, l, top + 72, space);

        label(canvas, "ZOOM", center, top);
        button(canvas, l + 20, top + 36, l + 20 + size, top + 36 + size, "\u2212", 38, TEXT, () -> step(false));
        button(canvas, page.right - 20 - size, top + 36, page.right - 20, top + 36 + size, "+", 38, TEXT, () -> step(true));
        text(canvas, (zoom == Math.round(zoom) ? String.valueOf(Math.round(zoom)) : String.format(Locale.ROOT, "%.1f", zoom)) + "x",
            center, top + 36 + size / 2 + 10, 28, TEXT, bold, Paint.Align.CENTER, side - 2 * size - 44);
    }

    private void label(Canvas canvas, String s, float center, float top) {
        text(canvas, s, center, top + 22, 20, HINT, bold, Paint.Align.CENTER, 160);
    }

    /** Draws a line halfway the space below a section and returns where the next one starts. */
    private float divider(Canvas canvas, float left, float bottom, float space) {
        fill(canvas, left + 24, bottom + space / 2 - 1, left + 196, bottom + space / 2 + 1, EDGE);
        return bottom + space;
    }

    /** To the next of 0.5x, 1x, 2x and 4x, also from a size in between after a pinch. */
    private void step(boolean in) {
        float next = in ? MIN_ZOOM : MAX_ZOOM;
        while (in ? next <= zoom && next < MAX_ZOOM : next >= zoom && next > MIN_ZOOM)
            next *= in ? 2 : 0.5f;
        zoom = next;
    }

    private void drawMap(Canvas canvas, float cx, float cy, float w, float h, float compassRoom) {
        float block = BLOCK * zoom;
        double left = x - w / 2 / block, top = z - h / 2 / block;
        int lastX = (int) Math.floor(left + w / block) >> 5, lastZ = (int) Math.floor(top + h / block) >> 5;
        fill(canvas, cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, BG);
        for (int tz = (int) Math.floor(top) >> 5; tz <= lastZ; tz++)
            for (int tx = (int) Math.floor(left) >> 5; tx <= lastX; tx++) {
                Bitmap tile = tiles.get(key(tx, tz));
                if (tile == null)
                    continue;
                box.set(pixel(cx + (float) (tx * CHUNK - x) * block), pixel(cy + (float) (tz * CHUNK - z) * block),
                    pixel(cx + (float) ((tx + 1) * CHUNK - x) * block), pixel(cy + (float) ((tz + 1) * CHUNK - z) * block));
                canvas.drawBitmap(tile, null, box, tilePaint);
            }
        if (GameSettings.secondMarkers(activity))
            for (Marker m : markers)
                marker(canvas, m.image, cx + (float) (m.x - x) * block, cy + (float) (m.z - z) * block, 64, 255);
        float[][] sides = { { cx, cy - h / 2 + 52 + compassRoom }, { cx + w / 2 - 36, cy + 12 }, { cx, cy + h / 2 - 28 }, { cx - w / 2 + 36, cy + 12 } };
        for (int i = 0; i < 4; i++) {
            paint.setShadowLayer(6, 0, 0, Color.BLACK);
            text(canvas, POINTS[i * 2], sides[i][0], sides[i][1], 36, TEXT, bold, Paint.Align.CENTER, 80);
            paint.clearShadowLayer();
        }

        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(heading);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(7);
        paint.setColor(0xFF141409);
        canvas.drawPath(arrow, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GOLD);
        canvas.drawPath(arrow, paint);
        canvas.restore();
    }

    /** A whole pixel of the real screen, the same for both neighbours, so the tiles show no seams. */
    private float pixel(float v) {
        return Math.round(v * unit) / unit;
    }

    /**
     * The middle of the game's compass, with its own image and measures: the image is 500 wide with a
     * 13 high bar, and a quarter turn is 204. Letters and icons fade to the sides.
     */
    private void drawCompass(Canvas canvas, float center, float top, float u) {
        Bitmap bar = image(COMPASS);
        float middle = top + 6.5f * u, reach = 250 / (204 / 90f);
        if (bar != null) {
            box.set(center - 250 * u, top, center + 250 * u, top + 21 * u);
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(bar, null, box, paint);
        }
        for (Marker m : markers) {
            float angle = turn((float) Math.toDegrees(Math.atan2(m.x - x, z - m.z)) - heading);
            int alpha = fade(angle, reach);
            if (alpha > 0)
                marker(canvas, m.image, center + angle * 204 / 90 * u, middle, 36, alpha);
        }
        for (int i = 0; i < 4; i++) {
            float angle = turn(i * 90 - heading);
            int alpha = fade(angle, reach);
            if (alpha > 0)
                text(canvas, POINTS[i * 2], center + angle * 204 / 90 * u, middle + 9, 26, TEXT & 0xFFFFFF | alpha << 24, bold,
                    Paint.Align.CENTER, 60);
        }
    }

    private static int fade(float angle, float reach) {
        return Math.round(255 * Math.max(0, Math.min(1, (reach - Math.abs(angle)) / 12)));
    }

    private void marker(Canvas canvas, String name, float cx, float cy, float size, int alpha) {
        if (image(name) != null) {
            picture(canvas, name, cx, cy, size, alpha);
            return;
        }
        paint.setColor(GOLD);
        paint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, size / 5, paint);
    }

    /** "Zone1_Plains" and "AutumnForest" as words. */
    private static String words(String id) {
        return id.replace('_', ' ').replaceAll("(?<=[a-z])(?=[A-Z0-9])", " ").trim();
    }

    /** An angle as -180 to 180. */
    private static float turn(float degrees) {
        return degrees - 360 * (float) Math.floor((degrees + 180) / 360);
    }

    // ---- inventory ------------------------------------------------------------------------------

    private void drawHotbar(Canvas canvas, float w, float top) {
        Item[] items = inventory.get(HOTBAR);
        if (items.length == 0)
            return;
        float cell = Math.min(116, (w - 2 * GAP) / items.length - 8), left = (w - items.length * (cell + 8) + 8) / 2;
        for (int i = 0; i < items.length; i++)
            slot(canvas, HOTBAR, i, left + i * (cell + 8), top, cell, null);
        // Above the slots, because it is larger than one.
        picture(canvas, "Inventory/ActiveSlot", left + activeSlot * (cell + 8) + cell / 2, top + cell / 2, cell * 112 / 74,
            activeSlot >= 0 && activeSlot < items.length ? 255 : 0);
        if (tab != INVENTORY)
            for (int i = 0; i < Math.min(9, items.length); i++) {
                int key = KeyEvent.KEYCODE_1 + i;
                areas.get(i).slot = -1;
                areas.get(i).tap = () -> activity.tapKey(key);
            }
    }

    private void drawInventory(Canvas canvas, RectF page) {
        float left = page.left + 350;
        float top = panel(canvas, "Character", page.left, page.top, left - GAP, page.bottom);
        Item[] armor = inventory.getOrDefault(ARMOR, new Item[0]), utility = inventory.getOrDefault(UTILITY, new Item[0]);
        float cell = Math.min(92, (page.bottom - top - 60) / 6 - 8), edge = page.left + 26;
        for (int i = 0; i < armor.length; i++)
            slot(canvas, ARMOR, i, edge, top + i * (cell + 8), cell, i < ARMOR_ICONS.length ? "Inventory/ArmorSlotIcon" + ARMOR_ICONS[i] : null);
        float pictureTop = top, pictureBottom = top + 4 * (cell + 8) - 8;
        frame(canvas, edge + cell + 10, pictureTop, left - GAP - 26, pictureBottom, EDGE);
        Bitmap avatar = image("avatar");
        if (avatar != null) {
            float width = left - GAP - 26 - (edge + cell + 10) - 8, height = width * avatar.getHeight() / avatar.getWidth();
            if (height > pictureBottom - pictureTop - 8) {
                height = pictureBottom - pictureTop - 8;
                width = height * avatar.getWidth() / avatar.getHeight();
            }
            float cx = (edge + cell + 10 + left - GAP - 26) / 2, cy = (pictureTop + pictureBottom) / 2;
            // The picture has a plain background, which fills the rest of the frame.
            fill(canvas, edge + cell + 12, pictureTop + 2, left - GAP - 28, pictureBottom - 2, avatar.getPixel(1, 1));
            box.set(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2);
            paint.setColor(Color.WHITE);
            canvas.drawBitmap(avatar, null, box, paint);
        }
        if (utility.length > 0) {
            float size = Math.min(cell, (left - GAP - 26 - edge + 8) / Math.min(4, utility.length) - 8);
            text(canvas, "Utility", edge, pictureBottom + 40, 24, HINT, regular, Paint.Align.LEFT, 200);
            for (int i = 0; i < Math.min(4, utility.length); i++)
                slot(canvas, UTILITY, i, edge + i * (size + 8), pictureBottom + 54, size, null);
        }

        top = panel(canvas, "Inventory", left, page.top, page.right, page.bottom);
        int storageRows = rows(STORAGE), rows = storageRows + rows(BACKPACK);
        float inner = left + 22, width = page.right - 22 - inner, buttons = 84, name = 56;
        float room = page.bottom - 22 - buttons - GAP - name - GAP - top - (rows > storageRows ? GAP : 0);
        cell = Math.min((width + 6) / COLUMNS - 6, room / Math.max(1, rows) - 6);
        edge = inner + (width - COLUMNS * (cell + 6) + 6) / 2;
        grid(canvas, STORAGE, edge, top, cell);
        grid(canvas, BACKPACK, edge, top + storageRows * (cell + 6) + GAP, cell);

        Item held = item(heldSection, heldSlot);
        float bottom = page.bottom - 22;
        frame(canvas, inner, bottom - buttons - GAP - name, page.right - 22, bottom - buttons - GAP, EDGE);
        text(canvas, held == null ? "Tap an item to select it" : held.quantity > 1 ? held.name + "  x" + held.quantity : held.name,
            inner + width / 2, bottom - buttons - GAP - name / 2 + 9, 26, held == null ? HINT : TEXT, held == null ? regular : bold,
            Paint.Align.CENTER, width - 20);
        String[] labels = { "Quick", "Split", "Drop", "Sort" };
        Runnable[] actions = {
            held == null ? null : () -> {
                send(3, heldSection, heldSlot, held.quantity);
                heldSlot = -1;
            },
            held == null || held.quantity < 2 ? null : this::splitHeld,
            held == null ? null : () -> {
                send(4, heldSection, heldSlot, held.quantity);
                heldSlot = -1;
            },
            () -> {
                send(5);
                heldSlot = -1;
            } };
        float each = (width - 3 * GAP) / 4;
        for (int i = 0; i < 4; i++)
            button(canvas, inner + i * (each + GAP), bottom - buttons, inner + i * (each + GAP) + each, bottom, labels[i], 28, TEXT, actions[i]);
    }

    private int rows(int section) {
        Item[] items = inventory.get(section);
        return items == null ? 0 : (items.length + COLUMNS - 1) / COLUMNS;
    }

    private void grid(Canvas canvas, int section, float left, float top, float cell) {
        Item[] items = inventory.get(section);
        for (int i = 0; items != null && i < items.length; i++)
            slot(canvas, section, i, left + i % COLUMNS * (cell + 6), top + i / COLUMNS * (cell + 6), cell, null);
    }

    private void slot(Canvas canvas, int section, int index, float left, float top, float size, String emptyIcon) {
        Area area = area(left, top, left + size, top + size);
        area.section = section;
        area.slot = index;
        float cx = left + size / 2, cy = top + size / 2;
        if (image("Inventory/Slot") == null)
            fill(canvas, left, top, left + size, top + size, 0xFF293645);
        picture(canvas, "Inventory/Slot", cx, cy, size, 255);
        Item item = item(section, index);
        if (item == null) {
            if (emptyIcon != null)
                picture(canvas, emptyIcon, cx, cy, size * 0.6f, 255);
        } else {
            picture(canvas, item.slotImage, cx, cy, size, 255);
            boolean taken = dragging && section == heldSection && index == heldSlot;
            picture(canvas, image(item.icon) != null ? item.icon : "Inventory/UnknownItemIcon", cx, cy, size * 0.76f, taken ? 70 : 255);
            if (item.durability >= 0 && item.durability < 1) {
                fill(canvas, left + size * 0.14f, top + size * 0.86f, left + size * 0.86f, top + size * 0.92f, 0xFF0C151E);
                fill(canvas, left + size * 0.14f, top + size * 0.86f, left + size * (0.14f + 0.72f * item.durability), top + size * 0.92f,
                    Color.HSVToColor(new float[] { 110 * item.durability, 0.65f, 0.7f }));
            }
            if (item.quantity > 1) {
                paint.setShadowLayer(4, 0, 2, Color.BLACK);
                text(canvas, String.valueOf(item.quantity), left + size - 7, top + size - 9, size * 0.26f, Color.WHITE, bold,
                    Paint.Align.RIGHT, size);
                paint.clearShadowLayer();
            }
        }
        if (section == heldSection && index == heldSlot) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5);
            paint.setColor(GOLD);
            canvas.drawRect(left + 2, top + 2, left + size - 2, top + size - 2, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    // ---- settings -------------------------------------------------------------------------------

    private void drawSettings(Canvas canvas, RectF page) {
        float top = panel(canvas, "Settings", page.left, page.top, page.right, page.bottom);
        float left = page.left + 26, right = page.right - 26, line = (page.bottom - 22 - top + GAP) / 8, height = line - GAP;

        slider(canvas, "Render distance", left, right, top, height, viewDistance, 64, 384, 32, viewDistance + " blocks",
            value -> GameSettings.setGameValue(activity, GameSettings.VIEW_DISTANCE, viewDistance = value));
        slider(canvas, "Field of view", left, right, top + line, height, fieldOfView, 50, 110, 5, fieldOfView + "\u00B0",
            value -> GameSettings.setGameValue(activity, GameSettings.FIELD_OF_VIEW, fieldOfView = value));
        int brightness = brightness();
        slider(canvas, "Brightness", left, right, top + 2 * line, height, brightness, 5, 100, 5, brightness + "%", value -> {
            WindowManager.LayoutParams attributes = activity.getWindow().getAttributes();
            attributes.screenBrightness = value / 100f;
            activity.getWindow().setAttributes(attributes);
        });
        AudioManager audio = getContext().getSystemService(AudioManager.class);
        int loudest = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        slider(canvas, "Volume", left, right, top + 3 * line, height, volume, 0, loudest, 1, Math.round(100f * volume / loudest) + "%",
            value -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0));

        float middle = (left + right) / 2;
        top += 4 * line;
        int resolution = GameSettings.renderHeight(activity);
        button(canvas, left, top, middle - GAP / 2, top + height, "3D resolution: " + (resolution == 0 ? "Game" : resolution + "p"), 28, TEXT, () -> {
            int next = 0;
            while (GameSettings.RESOLUTIONS[next] != resolution)
                next++;
            GameSettings.setRenderHeight(activity, GameSettings.RESOLUTIONS[(next + 1) % GameSettings.RESOLUTIONS.length]);
        });
        boolean saver = GameSettings.batterySaver(activity);
        button(canvas, middle + GAP / 2, top, right, top + height, "Battery mode: " + (saver ? "On" : "Off"), 28, TEXT,
            () -> GameSettings.setBatterySaver(activity, !saver));
        top += line;
        button(canvas, left, top, middle - GAP / 2, top + height, "Switch camera view", 28, inWorld ? TEXT : HINT,
            () -> activity.tapKey(KeyEvent.KEYCODE_V));
        boolean compass = GameSettings.secondCompass(activity);
        button(canvas, middle + GAP / 2, top, right, top + height, "Compass: " + (compass ? "With the map" : "Main screen"), 28, TEXT, () -> {
            GameSettings.setSecondCompass(activity, !compass);
            sendHud();
        });
        top += line;
        int place = GameSettings.hotbarPlace(activity);
        button(canvas, left, top, right, top + height, "Hotbar: " + new String[] { "Classic (main screen)", "Top of this screen", "Bottom of this screen" }[place],
            28, TEXT, () -> {
                GameSettings.setHotbarPlace(activity, (place + 1) % 3);
                sendHud();
            });
        top += line;
        boolean restart = GameSettings.restartNeeded(activity);
        button(canvas, left, top, restart ? middle - GAP / 2 : right, top + height, "All options...", 28, TEXT, activity::openSettings);
        if (restart)
            button(canvas, middle + GAP / 2, top, right, top + height, "Restart game to apply", 28, GOLD, activity::restartGame);
    }

    /** The main screen's brightness in percent: what was chosen here, or else the system's. */
    private int brightness() {
        float chosen = activity.getWindow().getAttributes().screenBrightness;
        return Math.round(chosen >= 0 ? 100 * chosen
            : Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 2.55f);
    }

    private interface OnValue {
        void set(int value);
    }

    private void slider(Canvas canvas, String label, float left, float right, float top, float height, int value, int min, int max,
            int step, String shown, OnValue change) {
        float middle = top + height / 2, minus = left + 270, plus = right - 270, from = minus + 110, to = plus - 20;
        text(canvas, label, left, middle + 10, 28, TEXT, bold, Paint.Align.LEFT, 260);
        button(canvas, minus, top, minus + 84, top + height, "\u2212", 40, TEXT, () -> change.set(Math.max(min, value - step)));
        button(canvas, plus, top, plus + 84, top + height, "+", 40, TEXT, () -> change.set(Math.min(max, value + step)));
        frame(canvas, plus + 84 + GAP, top, right, top + height, EDGE);
        text(canvas, shown, (plus + 84 + GAP + right) / 2, middle + 10, 26, TEXT, bold, Paint.Align.CENTER, right - plus - 110);

        patch(canvas, "Controls/SliderBackground", from, middle - 5, to, middle + 5, 2, 0xFF0C0D12);
        float at = from + (to - from) * Math.max(0, Math.min(1, (float) (value - min) / (max - min)));
        fill(canvas, from, middle - 3, at, middle + 3, GOLD);
        picture(canvas, "Controls/SliderHandle", at, middle, 46, 255);
        area(from, top, to, top + height).slide = fraction -> {
            int wanted = Math.min(max, min + Math.round(fraction * (max - min) / step) * step);
            if (wanted != value)
                change.set(wanted);
        };
    }

    // ---- shapes in the game's style ---------------------------------------------------------------

    /** The game's window: a header with the title and a body. Returns where the content starts. */
    private float panel(Canvas canvas, String title, float left, float top, float right, float bottom) {
        float header = 76 * ART_SCALE, corner = 70 * ART_SCALE;
        Bitmap image = image("Containers/ContainerHeaderNoRunes");
        patch(canvas, "Containers/ContainerPatch", left, top + header, right, bottom, 46, BOX);
        if (image != null) {
            int w = image.getWidth(), h = image.getHeight();
            piece(canvas, image, 0, 0, 70, h, left, top, left + corner, top + header);
            piece(canvas, image, 70, 0, w - 70, h, left + corner, top, right - corner, top + header);
            piece(canvas, image, w - 70, 0, w, h, right - corner, top, right, top + header);
        }
        text(canvas, title.toUpperCase(Locale.ROOT), (left + right) / 2, top + header / 2 + 14, 26, TITLE, bold, Paint.Align.CENTER,
            right - left - 2 * corner);
        return top + header + 22;
    }

    /** A button with the game's image; without an action it is disabled. */
    private void button(Canvas canvas, float left, float top, float right, float bottom, String label, float size, int color, Runnable tap) {
        boolean down = false;
        if (tap != null) {
            Area area = area(left, top, right, bottom);
            area.tap = tap;
            down = pressed(area);
        }
        patch(canvas, down ? "Controls/Secondary_Pressed" : "Controls/Secondary", left, top, right, bottom, 8, down ? 0xFF253F60 : 0xFF273349);
        text(canvas, label, (left + right) / 2, (top + bottom) / 2 + size * 0.36f, size, tap == null ? 0xFF58606B : color, bold,
            Paint.Align.CENTER, right - left - 16);
    }

    private void frame(Canvas canvas, float left, float top, float right, float bottom, int edge) {
        fill(canvas, left, top, right, bottom, edge);
        fill(canvas, left + 2, top + 2, right - 2, bottom - 2, BOX);
    }

    private void fill(Canvas canvas, float left, float top, float right, float bottom, int color) {
        paint.setColor(color);
        canvas.drawRect(left, top, right, bottom, paint);
    }

    /** The game's container without a title bar. Its image has no top edge, so the top mirrors the bottom. */
    private void border(Canvas canvas, float left, float top, float right, float bottom) {
        float middle = (top + bottom) / 2;
        for (int half = 0; half < 2; half++) {
            canvas.save();
            canvas.scale(1, half == 0 ? 1 : -1, 0, middle);
            canvas.clipRect(left, middle, right, bottom);
            patch(canvas, "Containers/ContainerPatch", left, top, right, bottom, 46, BOX);
            canvas.restore();
        }
    }

    /** An image whose corners (slice pixels of it) keep their size while the rest stretches. */
    private void patch(Canvas canvas, String name, float left, float top, float right, float bottom, int slice, int fallback) {
        Bitmap image = image(name);
        if (image == null) {
            fill(canvas, left, top, right, bottom, fallback);
            return;
        }
        float corner = slice * ART_SCALE;
        int w = image.getWidth(), h = image.getHeight();
        int[] sx = { 0, slice, w - slice, w }, sy = { 0, slice, h - slice, h };
        float[] dx = { left, left + corner, right - corner, right }, dy = { top, top + corner, bottom - corner, bottom };
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 3; col++)
                piece(canvas, image, sx[col], sy[row], sx[col + 1], sy[row + 1], dx[col], dy[row], dx[col + 1], dy[row + 1]);
    }

    private void piece(Canvas canvas, Bitmap image, int l, int t, int r, int b, float left, float top, float right, float bottom) {
        part.set(l, t, r, b);
        box.set(pixel(left), pixel(top), pixel(right), pixel(bottom));
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(image, part, box, paint);
    }

    /** An image around a center, with its longest side this large. Nothing while it is not loaded. */
    private void picture(Canvas canvas, String name, float cx, float cy, float size, int alpha) {
        Bitmap image = image(name);
        if (image == null)
            return;
        float scale = size / Math.max(image.getWidth(), image.getHeight()) / 2;
        box.set(cx - image.getWidth() * scale, cy - image.getHeight() * scale, cx + image.getWidth() * scale, cy + image.getHeight() * scale);
        paint.setColor(Color.WHITE);
        paint.setAlpha(alpha);
        canvas.drawBitmap(image, null, box, paint);
    }

    private void text(Canvas canvas, String s, float at, float baseline, float size, int color, Typeface font, Paint.Align align, float room) {
        paint.setTextAlign(align);
        paint.setTypeface(font);
        paint.setTextSize(size);
        paint.setColor(color);
        canvas.drawText(TextUtils.ellipsize(s, paint, room, TextUtils.TruncateAt.END).toString(), at, baseline, paint);
    }
}
