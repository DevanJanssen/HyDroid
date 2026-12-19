// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

package org.hydroid.map;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.InventoryActionType;
import com.hypixel.hytale.protocol.SmartMoveType;
import com.hypixel.hytale.protocol.ToServerPacket;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.protocol.packets.inventory.DropItemStack;
import com.hypixel.hytale.protocol.packets.inventory.InventoryAction;
import com.hypixel.hytale.protocol.packets.inventory.MoveItemStack;
import com.hypixel.hytale.protocol.packets.inventory.SmartMoveItemStack;
import com.hypixel.hytale.protocol.packets.worldmap.MapImage;
import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.InventoryUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.singleplayer.SingleplayerModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldMapTracker;
import com.hypixel.hytale.server.core.universe.world.chunk.palette.BitFieldArr;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Connects the world's owner to the second screen (SecondScreenView.java, in the game's process) over a
 * Unix socket in the app's private folder (-Dhydroid.map=path, set by files/java). It sends the map images
 * the server already made for the player, the position, the markers of the player's own map, the time and
 * the inventory. It hides the parts of the game's HUD that the second screen draws, and hands inventory
 * requests to the same handler as the game's own, so the game's rules decide about them.
 *
 * Big endian, each message starting with a type byte. To the app:
 *   1 position  double x, y, z; float heading (degrees clockwise from north); UTF zone, biome
 *   2 tile      int chunk x, z; short width, height; width * height RGB 565 shorts, little endian
 *   3 reset     the player entered another world: forget the tiles and markers
 *   4 markers   short count; per marker UTF image, double x, z
 *   5 player    int day; short minute of the day; byte hotbar slot in use; byte sections; per section
 *               byte id, short slots; per slot int quantity and, unless 0, UTF icon, name, slot image,
 *               float durability (0 to 1, or -1 without)
 * From the app, with section ids and slots as in the game's own packets:
 *   1 HUD       byte to hide: 1 the compass, 2 the hotbar, 3 both
 *   2 move      int section, slot, quantity, to section, to slot
 *   3 quick     int section, slot, quantity: between the storage and the hotbar, or put armor on
 *   4 drop      int section, slot, quantity
 *   5 sort      the storage
 */
public final class MapPlugin extends JavaPlugin {
    private static final int RADIUS = 16, TILES_PER_STEP = 48, STEP_MS = 50, STEPS_PER_SCAN = 10, STEPS_PER_PLAYER = 2;
    private static final HudComponent[] HUD = { HudComponent.Compass, HudComponent.Hotbar };
    private static final int[] SECTIONS = { InventoryComponent.HOTBAR_SECTION_ID, InventoryComponent.STORAGE_SECTION_ID,
        InventoryComponent.ARMOR_SECTION_ID, InventoryComponent.UTILITY_SECTION_ID, InventoryComponent.BACKPACK_SECTION_ID };

    private volatile ServerSocketChannel server;
    private volatile int hide, hidden; // bits in the order of HUD
    private volatile byte[] playerState;
    private Path path;

    public MapPlugin(JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void start() {
        String name = System.getProperty("hydroid.map");
        if (name == null)
            return;
        path = Path.of(name);
        Thread thread = new Thread(this::listen, "HyDroid map");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void shutdown() {
        try {
            if (server != null)
                server.close();
            if (path != null)
                Files.deleteIfExists(path);
        } catch (IOException e) {
            // The app treats a dead socket as a closed world.
        }
    }

    // Nothing here may reach the server: without the map the world still works.
    private void listen() {
        try {
            Files.deleteIfExists(path);
            server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
            server.bind(UnixDomainSocketAddress.of(path));
            while (server.isOpen()) {
                try (SocketChannel client = server.accept()) {
                    serve(client);
                } catch (IOException | RuntimeException e) {
                    // The screen was closed, or the player left mid-read. The app connects again.
                }
            }
        } catch (Throwable e) {
            System.out.println("HyDroid map stopped: " + e);
        }
    }

    private void serve(SocketChannel client) throws IOException {
        hide = 0;
        playerState = null;
        Thread reader = new Thread(() -> readRequests(client), "HyDroid map requests");
        reader.setDaemon(true);
        reader.start();
        try {
            send(client);
        } finally {
            PlayerRef player = owner();
            World world = worldOf(player);
            if (world != null && hidden != 0)
                setHud(world, player, 0);
        }
    }

    private void readRequests(SocketChannel client) {
        try {
            DataInputStream in = new DataInputStream(Channels.newInputStream(client));
            while (true) {
                int type = in.readByte();
                ToServerPacket packet = null;
                if (type == 1)
                    hide = in.readByte();
                else if (type == 2)
                    packet = new MoveItemStack(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
                else if (type == 3)
                    packet = new SmartMoveItemStack(in.readInt(), in.readInt(), in.readInt(), SmartMoveType.PutInHotbarOrWindow);
                else if (type == 4)
                    packet = new DropItemStack(in.readInt(), in.readInt(), in.readInt());
                else if (type == 5)
                    packet = new InventoryAction(0, InventoryActionType.Sort, (byte) 0); // here 0 is the storage
                else
                    return;
                PlayerRef player = packet == null ? null : owner();
                if (player != null)
                    handle(player, packet);
            }
        } catch (IOException e) {
            // The screen was closed; send() notices too.
        }
    }

    private static void handle(PlayerRef player, ToServerPacket packet) {
        try {
            player.getPacketHandler().accept(packet);
        } catch (RuntimeException | LinkageError e) {
            // The player is changing worlds, or the game changed.
        }
    }

    private static PlayerRef owner() {
        for (PlayerRef p : Universe.get().getPlayers())
            if (SingleplayerModule.isOwner(p))
                return p;
        return null;
    }

    private static World worldOf(PlayerRef player) {
        return player == null || player.getWorldUuid() == null ? null
            : Universe.get().getWorld(player.getWorldUuid());
    }

    // Shows again only what was hidden here: the game or a mod may hide parts too.
    private void setHud(World world, PlayerRef player, int wanted) {
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = player.getReference();
                Player entity = ref == null || !ref.isValid() ? null
                    : ref.getStore().getComponent(ref, Player.getComponentType());
                if (entity == null)
                    return;
                HudManager hud = entity.getHudManager();
                for (int i = 0; i < HUD.length; i++) {
                    int bit = 1 << i;
                    if ((wanted & bit) != 0 && hud.getVisibleHudComponents().contains(HUD[i])) {
                        hud.hideHudComponents(player, HUD[i]);
                        hidden |= bit;
                    } else if ((wanted & bit) == 0 && (hidden & bit) != 0) {
                        hud.showHudComponents(player, HUD[i]);
                        hidden &= ~bit;
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                // The player is changing worlds (the next scan tries again), or the game changed.
            }
        });
    }

    // Runs in the world's thread, the only one that may read these.
    private void readPlayer(PlayerRef player) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid())
                return;
            Store<EntityStore> store = ref.getStore();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            Duration time = Duration.between(WorldTimeResource.ZERO_YEAR,
                store.getResource(WorldTimeResource.getResourceType()).getGameTime());
            out.writeByte(5);
            out.writeInt((int) time.toDays() + 1);
            out.writeShort((int) (time.toMinutes() % (24 * 60)));
            out.writeByte(InventoryUtils.getActiveSlot(ref, InventoryComponent.HOTBAR_SECTION_ID, store));
            out.writeByte(SECTIONS.length);
            for (int section : SECTIONS) {
                ItemContainer container = InventoryUtils.getSectionById(ref, section, store);
                short slots = container == null ? 0 : container.getCapacity();
                out.writeByte(section);
                out.writeShort(slots);
                for (short slot = 0; slot < slots; slot++)
                    writeItem(out, container.getItemStack(slot), player.getLanguage());
            }
            playerState = bytes.toByteArray();
        } catch (IOException | RuntimeException | LinkageError e) {
            // The player is changing worlds, or the game changed: the screen keeps what it has.
        }
    }

    private static void writeItem(DataOutputStream out, ItemStack stack, String language) throws IOException {
        if (ItemStack.isEmpty(stack)) {
            out.writeInt(0);
            return;
        }
        Item item = stack.getItem();
        ItemQuality quality = ItemQuality.getAssetMap().getAsset(stack.getQualityIndex());
        String name = I18nModule.get().getMessage(language, item.getTranslationKey());
        out.writeInt(stack.getQuantity());
        out.writeUTF(item.getIcon() == null ? "" : item.getIcon());
        out.writeUTF(name == null ? stack.getItemId() : name);
        out.writeUTF(quality == null || quality.getSlotTexture() == null ? "" : quality.getSlotTexture());
        out.writeFloat(stack.isUnbreakable() ? -1 : (float) (stack.getDurability() / stack.getMaxDurability()));
    }

    private void send(SocketChannel client) throws IOException {
        DataOutputStream out = new DataOutputStream(
            new BufferedOutputStream(Channels.newOutputStream(client), 1 << 16));
        Map<Long, MapImage> sent = new HashMap<>();
        World world = null;
        byte[] sentPlayer = null;
        for (int step = 0;; step++) {
            PlayerRef player = owner();
            World now = worldOf(player);
            if (now != null) {
                if (now != world) {
                    world = now;
                    sent.clear();
                    playerState = sentPlayer = null;
                    out.writeByte(3);
                }
                Transform transform = player.getTransform();
                writePosition(out, player, transform);
                if (step % STEPS_PER_PLAYER == 0)
                    world.execute(() -> readPlayer(player));
                byte[] state = playerState;
                if (state != null && !Arrays.equals(state, sentPlayer)) {
                    out.write(state);
                    sentPlayer = state;
                }
                if (step % STEPS_PER_SCAN == 0) {
                    if (hide != hidden)
                        setHud(world, player, hide);
                    writeMarkers(out, player.getWorldMapTracker());
                    writeTiles(out, world, (int) Math.floor(transform.getPosition().x) >> 5,
                        (int) Math.floor(transform.getPosition().z) >> 5, sent);
                }
                out.flush();
            }
            try {
                Thread.sleep(STEP_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void writePosition(DataOutputStream out, PlayerRef player, Transform transform)
            throws IOException {
        WorldMapTracker tracker = player.getWorldMapTracker();
        WorldMapTracker.ZoneDiscoveryInfo zone = tracker.getCurrentZone();
        String biome = tracker.getCurrentBiomeName();
        out.writeByte(1);
        out.writeDouble(transform.getPosition().x);
        out.writeDouble(transform.getPosition().y);
        out.writeDouble(transform.getPosition().z);
        // Yaw 0 looks at -Z, which is north, and grows counterclockwise.
        out.writeFloat((float) -Math.toDegrees(player.getHeadRotation().yaw()));
        out.writeUTF(zone == null || zone.regionName() == null ? "" : zone.regionName());
        out.writeUTF(biome == null ? "" : biome);
    }

    private static void writeMarkers(DataOutputStream out, WorldMapTracker tracker) throws IOException {
        List<MapMarker> markers = new ArrayList<>();
        for (MapMarker m : tracker.getSentMarkers().values())
            if (m.markerImage != null && m.transform != null && m.transform.position != null)
                markers.add(m);
        out.writeByte(4);
        out.writeShort(markers.size());
        for (MapMarker m : markers) {
            out.writeUTF(m.markerImage);
            out.writeDouble(m.transform.position.x);
            out.writeDouble(m.transform.position.z);
        }
    }

    // Nearest first, and only images that exist: asking for others would make the server generate land.
    private static void writeTiles(DataOutputStream out, World world, int cx, int cz, Map<Long, MapImage> sent)
            throws IOException {
        sent.keySet().removeIf(k -> Math.abs((int) (k >> 32) - cx) > RADIUS || Math.abs((int) (long) k - cz) > RADIUS);
        int left = TILES_PER_STEP;
        for (int r = 0; r <= RADIUS; r++)
            for (int z = -r; z <= r; z++)
                for (int x = -r; x <= r; x += Math.abs(z) == r ? 1 : 2 * r) {
                    MapImage image = world.getWorldMapManager().getImageIfInMemory(cx + x, cz + z);
                    long key = (long) (cx + x) << 32 | (cz + z) & 0xFFFFFFFFL;
                    if (image == null || image.palette == null || sent.get(key) == image)
                        continue;
                    if (left-- == 0)
                        return;
                    sent.put(key, image);
                    writeTile(out, cx + x, cz + z, image);
                }
    }

    private static void writeTile(DataOutputStream out, int x, int z, MapImage image) throws IOException {
        int count = image.width * image.height;
        BitFieldArr indices = new BitFieldArr(image.bitsPerIndex, count);
        indices.set(image.packedIndices);
        ByteBuffer pixels = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            int rgba = image.palette[indices.get(i)];
            pixels.putShort((short) (rgba >>> 16 & 0xF800 | rgba >>> 13 & 0x7E0 | rgba >>> 11 & 0x1F));
        }
        out.writeByte(2);
        out.writeInt(x);
        out.writeInt(z);
        out.writeShort(image.width);
        out.writeShort(image.height);
        out.write(pixels.array());
    }
}
