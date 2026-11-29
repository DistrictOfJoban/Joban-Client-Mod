package com.lx862.mtrscripting.mod;

import com.lx862.jcm.mod.JCM;
import com.lx862.jcm.mod.registry.Networking;
import com.lx862.mtrscripting.core.api.MTRScriptingAPI;
import com.lx862.mtrscripting.mod.network.packet.EyecandyCustomConfigUpdateC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.DoorAnimationTimingC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.DoorDirectionsS2CPacket;
import com.lx862.mtrscripting.mod.network.packet.data.MTRDataS2CPacket;
import com.lx862.mtrscripting.mod.network.packet.data.RequestDoorDirectionsC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.RequestMTRDataC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.RequestStopsDataC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.data.StopsDataS2CPacket;
import com.lx862.mtrscripting.mod.network.packet.psd.PSDScriptBindC2SPacket;
import com.lx862.mtrscripting.mod.network.packet.psd.PSDScriptsS2CPacket;
import com.lx862.mtrscripting.mod.network.packet.psd.RequestPSDScriptsC2SPacket;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.mapping.holder.Identifier;

public class MTRScriptingMod {
    public static final Logger LOGGER = LogManager.getLogger("MTR Scripting via JCM");
    public static final String VERSION = JCM.buildMetadata.version;
    private static final String MOD_ID = "mtrscripting";

    public static Identifier id(String path) {
        return new Identifier(MOD_ID, path);
    }

    public static void init() {
        MTRScriptingAPI.registerAddonVersion(MOD_ID, VERSION);

        // Register packet
        Networking.registerPacket(EyecandyCustomConfigUpdateC2SPacket.class, EyecandyCustomConfigUpdateC2SPacket::new);
        Networking.registerPacket(RequestStopsDataC2SPacket.class, RequestStopsDataC2SPacket::new);
        Networking.registerPacket(StopsDataS2CPacket.class, StopsDataS2CPacket::new);
        Networking.registerPacket(RequestMTRDataC2SPacket.class, RequestMTRDataC2SPacket::new);
        Networking.registerPacket(MTRDataS2CPacket.class, MTRDataS2CPacket::new);
        Networking.registerPacket(RequestDoorDirectionsC2SPacket.class, RequestDoorDirectionsC2SPacket::new);
        Networking.registerPacket(DoorDirectionsS2CPacket.class, DoorDirectionsS2CPacket::new);
        Networking.registerPacket(RequestPSDScriptsC2SPacket.class, RequestPSDScriptsC2SPacket::new);
        Networking.registerPacket(PSDScriptsS2CPacket.class, PSDScriptsS2CPacket::new);
        Networking.registerPacket(PSDScriptBindC2SPacket.class, PSDScriptBindC2SPacket::new);
        Networking.registerPacket(DoorAnimationTimingC2SPacket.class, DoorAnimationTimingC2SPacket::new);
    }
}
