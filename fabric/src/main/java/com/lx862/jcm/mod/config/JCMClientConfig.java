package com.lx862.jcm.mod.config;

import com.lx862.jcm.mapping.LoaderImpl;
import folk.sisby.kaleido.api.ReflectiveConfig;
import folk.sisby.kaleido.lib.quiltconfig.api.annotations.ChangeWarning;
import folk.sisby.kaleido.lib.quiltconfig.api.annotations.Comment;
import folk.sisby.kaleido.lib.quiltconfig.api.annotations.DisplayName;
import folk.sisby.kaleido.lib.quiltconfig.api.values.TrackedValue;

@DisplayName("Joban Client Mod Config")
public class JCMClientConfig extends ReflectiveConfig {
    public static final JCMClientConfig INSTANCE = createToml(LoaderImpl.getConfigPath(), "jsblock", "client", JCMClientConfig.class);

    @Comment("Disable rendering for all JCM's Block Entity to workaround crashes.")
    @Comment("Only disable if you know what you are doing! This is a common issue causing JCM blocks to appear non-functional.")
    public final TrackedValue<Boolean> disableRendering = value(false);

    @Comment("Reveal additional debug logs to aid troubleshooting")
    public final TrackedValue<Boolean> debugMode = value(false);

    @Comment("Use Minecraft's Vanilla Font instead for JCM blocks")
    public final TrackedValue<Boolean> useVanillaFont = value(false);

    @Comment("Config related to the scripting feature in JCM")
    public final Scripting scripting = new Scripting();

    @Comment("Config related to MTR modifications made by JCM")
    public final MTRPatch mtrPatch = new MTRPatch();

    public static class Scripting extends Section {
        @Comment("If true, do not parse any scripts, effectively disabling the scripting feature.")
        @ChangeWarning(folk.sisby.kaleido.lib.quiltconfig.api.metadata.ChangeWarning.Type.RequiresRestart)
        public final TrackedValue<Boolean> skipScriptParsing = value(false);

        @Comment("Enable script debug mode to troubleshoot script errors, quick reload and more.")
        public final TrackedValue<Boolean> scriptDebugMode = value(false);

        @Comment("Disable the built-in java class restrictions, allowing scripts to freely use any java package")
        @Comment("NOTE: Disabled by default for security reasons, enable at your own risk!")
        public final TrackedValue<Boolean> disableScriptRestrictions = value(false);

        @Comment("When using print() statement or the Console API in scripts, also output the script file & line the print statement is triggered at.")
        public final TrackedValue<Boolean> showLogSource = value(false);
    }

    @DisplayName("MTR Enhancements")
    public static class MTRPatch extends Section {
        @Comment("Disable rendering of MTR's rail")
        @Comment("Used to avoid distraction when locating specific blocks beneath the rail, and for performance debugging.")
        public final TrackedValue<Boolean> disableRailRendering = value(false);

        @Comment("Do not show the vehicles you are currently riding.")
        @Comment("Useful for cab-view video recording, where the appearance of the vehicle model may be an obstruction.")
        public final TrackedValue<Boolean> hideRidingVehicle = value(false);

        @Comment("Hide other players riding in a vehicle. (Fabric only)")
        public final TrackedValue<Boolean> hideOtherPlayersInVehicle = value(false);

        @Comment("Whether to show platform/siding tooltip when hovered in MTR Dashboard.")
        public final TrackedValue<Boolean> showDashboardTooltip = value(true);

        @Comment("Whether to enable a camera-lowering feature, togglable via sneaking on vehicles.")
        @Comment("Equivalent to MTR 3's sitting feature.")
        public final TrackedValue<Boolean> allowCameraLowering = value(true);

        @Comment("Whether to enable Frustum Culling for Lifts")
        public final TrackedValue<Boolean> enableLiftFrustumCulling = value(true);

        @Comment("Whether to enable Frustum Culling for Vehicles")
        public final TrackedValue<Boolean> enableVehicleFrustumCulling = value(true);

        @Comment("Whether to enable Frustum Culling for Rails")
        public final TrackedValue<Boolean> enableRailFrustumCulling = value(false);

        @Comment("Rail Culling Improvements")
        @ChangeWarning(folk.sisby.kaleido.lib.quiltconfig.api.metadata.ChangeWarning.Type.Experimental)
        public final TrackedValue<Boolean> railCullPatch = value(true);
    }

    public static void init() {
        // Static init
    }
}
