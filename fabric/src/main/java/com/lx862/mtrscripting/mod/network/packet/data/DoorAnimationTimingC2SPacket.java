package com.lx862.mtrscripting.mod.network.packet.data;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
import com.lx862.mtrscripting.mod.MTRScriptingMod;
import org.mtr.mapping.holder.MinecraftServer;
import org.mtr.mapping.holder.ServerPlayerEntity;
import org.mtr.mapping.registry.PacketHandler;
import org.mtr.mapping.tool.PacketBufferReceiver;
import org.mtr.mapping.tool.PacketBufferSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Client → server: the door animation timings ({@code door_animation_time}
 * in mtr_custom_resources.json, one {open, close} pair per vehicle id) of the
 * sending player's resource packs.
 *
 * <p>The declaration lives in a client resource pack, so the server — which
 * owns departure — learns it from the clients that have the pack: the client
 * sends its full list when joining a world and after every resource reload.
 * The server clamps every value to [{@link DoorAnimationTiming#MIN_MOVE_TIME},
 * {@link DoorAnimationTiming#MAX_MOVE_TIME}] and keeps at most
 * {@link DoorAnimationTiming#MAX_ENTRIES} vehicle ids, so a tampered client
 * can at most lengthen a door cycle within those bounds (MTR itself lets any
 * riding player toggle the doors). Count fields are validated before any
 * allocation; a malformed packet is logged and ignored instead of
 * disconnecting anybody.
 */
public class DoorAnimationTimingC2SPacket extends PacketHandler {
    private final List<String> vehicleIds;
    private final int[] timings;

    public DoorAnimationTimingC2SPacket(PacketBufferReceiver packetBufferReceiver) {
        final int size = packetBufferReceiver.readInt();
        final int count;
        if (size < 0 || size > DoorAnimationTiming.MAX_ENTRIES) {
            MTRScriptingMod.LOGGER.warn("[MTR Scripting via JCM] Ignoring a door animation timing packet with an invalid entry count: {}", size);
            count = 0;
        } else {
            count = size;
        }
        final List<String> ids = new ArrayList<>(Math.min(count, 256));
        final int[] values = new int[count * 2];
        for (int i = 0; i < count; i++) {
            ids.add(packetBufferReceiver.readString());
            values[i * 2] = packetBufferReceiver.readInt();
            values[i * 2 + 1] = packetBufferReceiver.readInt();
        }
        this.vehicleIds = ids;
        this.timings = values;
    }

    /** Copies the entries — the source map may keep changing on the client. */
    public DoorAnimationTimingC2SPacket(Map<String, int[]> entries) {
        final List<String> ids = new ArrayList<>(Math.min(entries.size(), DoorAnimationTiming.MAX_ENTRIES));
        final List<Integer> values = new ArrayList<>(Math.min(entries.size(), DoorAnimationTiming.MAX_ENTRIES) * 2);
        for (Map.Entry<String, int[]> entry : entries.entrySet()) {
            if (ids.size() >= DoorAnimationTiming.MAX_ENTRIES) break;
            final int[] timing = entry.getValue();
            if (timing == null || timing.length < 2) continue;
            ids.add(entry.getKey());
            values.add(timing[0]);
            values.add(timing[1]);
        }
        final int[] packed = new int[values.size()];
        for (int i = 0; i < packed.length; i++) packed[i] = values.get(i);
        this.vehicleIds = ids;
        this.timings = packed;
    }

    @Override
    public void write(PacketBufferSender packetBufferSender) {
        final int count = Math.min(vehicleIds.size(), timings.length / 2);
        packetBufferSender.writeInt(count);
        for (int i = 0; i < count; i++) {
            packetBufferSender.writeString(vehicleIds.get(i));
            packetBufferSender.writeInt(timings[i * 2]);
            packetBufferSender.writeInt(timings[i * 2 + 1]);
        }
    }

    @Override
    public void runServer(MinecraftServer minecraftServer, ServerPlayerEntity serverPlayerEntity) {
        final int count = Math.min(vehicleIds.size(), timings.length / 2);
        for (int i = 0; i < count; i++) {
            DoorAnimationTiming.put(vehicleIds.get(i), timings[i * 2], timings[i * 2 + 1]);
        }
    }
}
