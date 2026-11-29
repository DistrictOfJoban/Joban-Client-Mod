package com.lx862.jcm.mod.network.gui;

import com.lx862.jcm.mod.network.JCMPacketHandlerHelper;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.registry.PacketHandler;
import org.mtr.mapping.tool.PacketBufferReceiver;
import org.mtr.mapping.tool.PacketBufferSender;

public class PIDSGUIPacket extends PacketHandler {
    protected final BlockPos blockPos;
    protected final String[] customMessages;
    protected final boolean[] rowHidden;
    protected final boolean hidePlatformNumber;
    protected final String presetId;

    public PIDSGUIPacket(PacketBufferReceiver packetBufferReceiver) {
        this.blockPos = BlockPos.fromLong(packetBufferReceiver.readLong());
        /* Yanyang: rows is untrusted (S2C) — cap it before allocating and
           before the screen builds one widget per row. */
        int rows = packetBufferReceiver.readInt();
        if (rows < 0 || rows > com.lx862.jcm.mod.network.block.PIDSUpdatePacket.PIDS_MAX_ROWS) {
            com.lx862.jcm.mod.util.JCMLogger.warn("Ignoring PIDS GUI packet with an invalid row count: {}", rows);
            rows = 0;
        }
        this.customMessages = new String[rows];
        this.rowHidden = new boolean[rows];
        JCMPacketHandlerHelper.readArray(packetBufferReceiver, i -> this.customMessages[i] = packetBufferReceiver.readString());
        JCMPacketHandlerHelper.readArray(packetBufferReceiver, i -> this.rowHidden[i] = packetBufferReceiver.readBoolean());
        this.hidePlatformNumber = packetBufferReceiver.readBoolean();
        this.presetId = packetBufferReceiver.readString();
    }

    public PIDSGUIPacket(BlockPos blockPos, String[] customMessages, boolean[] rowHidden, boolean hidePlatformNumber, String presetId) {
        this.blockPos = blockPos;
        this.customMessages = customMessages;
        this.rowHidden = rowHidden;
        this.hidePlatformNumber = hidePlatformNumber;
        this.presetId = presetId;
    }

    @Override
    public void write(PacketBufferSender packetBufferSender) {
        packetBufferSender.writeLong(blockPos.asLong());
        packetBufferSender.writeInt(customMessages.length);
        JCMPacketHandlerHelper.writeArray(packetBufferSender, customMessages, i -> {
            String str = customMessages[i] == null ? "" : customMessages[i];
            packetBufferSender.writeString(str);
        });
        JCMPacketHandlerHelper.writeArray(packetBufferSender, rowHidden, i -> packetBufferSender.writeBoolean(rowHidden[i]));
        packetBufferSender.writeBoolean(hidePlatformNumber);
        packetBufferSender.writeString(presetId);
    }

    @Override
    public void runClient() {
        ClientHelper.openPIDSGUIScreen(blockPos, customMessages, rowHidden, hidePlatformNumber, presetId);
    }
}
