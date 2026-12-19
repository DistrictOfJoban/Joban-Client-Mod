package com.lx862.jcm.mod.gui.screen;

import com.lx862.jcm.mod.JCM;
import com.lx862.jcm.mod.config.JCMClientConfig;
import com.lx862.amberui.gui.GuiHelper;
import com.lx862.amberui.gui.screen.TitledScreen;
import com.lx862.amberui.gui.widget.DynamicTextItem;
import com.lx862.amberui.gui.widget.ListViewWidget;
import com.lx862.amberui.gui.widget.MappedWidget;
import com.lx862.amberui.gui.widget.WidgetSet;
import com.lx862.jcm.nativeapi.NativeChannel;
import com.lx862.jcm.mod.scripting.JCMScripting;
import com.lx862.mtrscripting.mod.gui.screen.ScriptRestrictionWarningScreen;
import com.lx862.mtrscripting.mod.impl.mtr.MTRContentScripting;
import com.lx862.jcm.mod.util.JCMLogger;
import com.lx862.jcm.mod.util.TextCategory;
import com.lx862.jcm.mod.util.TextUtil;
import folk.sisby.kaleido.lib.quiltconfig.api.values.TrackedValue;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.ButtonWidgetExtension;
import org.mtr.mapping.mapper.CheckboxWidgetExtension;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mapping.mapper.GuiDrawing;

import java.io.File;
import java.nio.file.Paths;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

public class ClientConfigScreen extends TitledScreen implements GuiHelper {
    private static final Identifier TEXTURE_BACKGROUND = new Identifier("jsblock:textures/gui/config_screen/bg.png");
    private static final Identifier TEXTURE_STAR = new Identifier("jsblock:textures/gui/config_screen/stars.png");
    private static final Identifier TEXTURE_TERRAIN = new Identifier("jsblock:textures/gui/config_screen/terrain.png");
    private static final int STAR_ROTATION_LENGTH = 260 * 1000;

    private final WidgetSet bottomRowWidget;
    private final CheckboxWidgetExtension disableRenderingButton;
    private final CheckboxWidgetExtension disableRailRenderingButton;
    private final CheckboxWidgetExtension useVanillaFontCheckbox;
    private final CheckboxWidgetExtension hideRidingVehicleButton;
    private final CheckboxWidgetExtension allowCameraLoweringButton;
    private final CheckboxWidgetExtension debugModeButton;
    private final CheckboxWidgetExtension disableScriptingButton;
    private final CheckboxWidgetExtension disableScriptingClassRestrictionButton;
    private final CheckboxWidgetExtension scriptDebugModeButton;
    private final CheckboxWidgetExtension scriptShowLogSourceButton;
    private final ButtonWidgetExtension javaCppCommunicationButton;
    private MutableText javaCppCommunicationDescription;
    private JCMClientConfig.JavaCppCommunication javaCppCommunication;
    private final Map<CheckboxWidgetExtension, TrackedValue<Boolean>> linkedConfig;

    private boolean discardConfig = false;


    public ClientConfigScreen() {
        super(true);
        bottomRowWidget = new WidgetSet(20);
        linkedConfig = new HashMap<>();

        this.disableRenderingButton = checkboxForConfig(JCMClientConfig.INSTANCE.disableRendering);
        this.disableRailRenderingButton = checkboxForConfig(JCMClientConfig.INSTANCE.mtrPatch.disableRailRendering);
        this.useVanillaFontCheckbox = checkboxForConfig(JCMClientConfig.INSTANCE.useVanillaFont);
        this.hideRidingVehicleButton = checkboxForConfig(JCMClientConfig.INSTANCE.mtrPatch.hideRidingVehicle);
        this.allowCameraLoweringButton = checkboxForConfig(JCMClientConfig.INSTANCE.mtrPatch.allowCameraLowering);
        this.debugModeButton = checkboxForConfig(JCMClientConfig.INSTANCE.debugMode);
        this.disableScriptingButton = checkboxForConfig(JCMClientConfig.INSTANCE.scripting.skipScriptParsing);
        this.disableScriptingClassRestrictionButton = checkboxForConfig(JCMClientConfig.INSTANCE.scripting.disableScriptRestrictions, (bool, trackedValue) -> {
            if(bool) {
                MinecraftClient.getInstance().openScreen(new Screen(new ScriptRestrictionWarningScreen(() -> trackedValue.setOverride(true)).withPreviousScreen(new Screen(this))));
            } else {
                JCMClientConfig.INSTANCE.scripting.disableScriptRestrictions.setOverride(false);
            }
        });

        this.scriptDebugModeButton = checkboxForConfig(JCMClientConfig.INSTANCE.scripting.scriptDebugMode);
        this.scriptShowLogSourceButton = checkboxForConfig(JCMClientConfig.INSTANCE.scripting.showLogSource);

        this.javaCppCommunication = JCMClientConfig.INSTANCE.scripting.javaCppCommunication.value();
        /* Width MUST be non-zero: ListViewWidget anchors the widget at
         * entryX - getWidth() and a zero-width button is both invisible and
         * unclickable — the row showed no value and could not be changed. */
        this.javaCppCommunicationButton = new ButtonWidgetExtension(0, 0, 60, 20,
                TextUtil.translatable(TextCategory.GUI, "config.java_cpp_communication.shared_memory"), (btn) -> cycleJavaCppCommunication());
        refreshJavaCppCommunication();
    }

    /** Cycles "Java 与 C++ 通信方式" in declaration order:
     *  JNI -> Panama FFM（FFM downcall，需 JDK 22+） -> 共享内存 -> JNI. */
    private void cycleJavaCppCommunication() {
        final JCMClientConfig.JavaCppCommunication[] order = JCMClientConfig.JavaCppCommunication.values();
        final int next = javaCppCommunication.ordinal() + 1;
        javaCppCommunication = order[next >= order.length ? 0 : next];
        JCMClientConfig.INSTANCE.scripting.javaCppCommunication.setOverride(javaCppCommunication);
        refreshJavaCppCommunication();
    }

    private void refreshJavaCppCommunication() {
        final String key = "config.java_cpp_communication." + javaCppCommunication.name().toLowerCase(java.util.Locale.ROOT);
        javaCppCommunicationButton.setMessage2(Text.cast(TextUtil.translatable(TextCategory.GUI, key)));
        javaCppCommunicationDescription = TextUtil.translatable(TextCategory.GUI, key + ".desc");
    }

    private CheckboxWidgetExtension checkboxForConfig(TrackedValue<Boolean> trackedValue) {
        return checkboxForConfig(trackedValue, null);
    }

    private CheckboxWidgetExtension checkboxForConfig(TrackedValue<Boolean> trackedValue, BiConsumer<Boolean, TrackedValue<Boolean>> customCallback) {
        CheckboxWidgetExtension checkboxWidgetExtension = new CheckboxWidgetExtension(0, 0, 20, 20, false, (bl) -> {
            if(customCallback == null) {
                trackedValue.setOverride(bl);
            } else {
                customCallback.accept(bl, trackedValue);
            }
        });
        linkedConfig.put(checkboxWidgetExtension, trackedValue);
        return checkboxWidgetExtension;
    }

    @Override
    public MutableText getScreenTitle() {
        return TextUtil.translatable(TextCategory.GUI, "brand");
    }

    @Override
    public MutableText getScreenSubtitle() {
        return TextUtil.translatable(TextCategory.GUI, "config.version", JCM.buildMetadata.version);
    }

    @Override
    protected void init2() {
        super.init2();
        bottomRowWidget.reset();

        int contentWidth = (int)Math.min((width * 0.75), MAX_CONTENT_WIDTH);
        int listViewHeight = (int)((height - 60) * 0.75);
        int startX = (width - contentWidth) / 2;
        int startY = TEXT_PADDING * 5;

        int bottomEntryHeight = (height - startY - listViewHeight - (BOTTOM_ROW_MARGIN * 2));

        ListViewWidget listViewWidget = new ListViewWidget();
        addConfigEntries(listViewWidget);
        addBottomButtons(this.bottomRowWidget);
        addChild(new ClickableWidget(listViewWidget));
        addChild(new ClickableWidget(this.bottomRowWidget));
        listViewWidget.setXYSize(startX, startY, contentWidth, listViewHeight);
        bottomRowWidget.setXYSize(startX, startY + listViewHeight + BOTTOM_ROW_MARGIN, contentWidth, bottomEntryHeight);
    }

    private void setEntryStateFromClientConfig() {
        linkedConfig.forEach((checkbox, trackedValue) -> {
            checkbox.setChecked(trackedValue.value());
        });
    }

    private void addConfigEntries(ListViewWidget listViewWidget) {
        setEntryStateFromClientConfig();

        linkedConfig.keySet().forEach(btn -> addChild(new ClickableWidget(btn)));

        // General
        listViewWidget.addCategory(TextUtil.translatable(TextCategory.GUI, "config.listview.category.general"));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.disable_rendering"), new MappedWidget(disableRenderingButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.disable_rail_rendering"), new MappedWidget(disableRailRenderingButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.hide_riding_vehicle"), new MappedWidget(hideRidingVehicleButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.allow_camera_lowering"), new MappedWidget(allowCameraLoweringButton));

        // Debug
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.debug_mode"), new MappedWidget(debugModeButton));

        // Scripting
        listViewWidget.addCategory(TextUtil.translatable(TextCategory.GUI, "config.listview.category.scripting"));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.disable_scripting"), new MappedWidget(disableScriptingButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.disable_scripting_class_restriction"), new MappedWidget(disableScriptingClassRestrictionButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.script_debug_mode"), new MappedWidget(scriptDebugModeButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.script_show_log_source"), new MappedWidget(scriptShowLogSourceButton));
        /* The widget must ALSO be a direct child of the screen: MC only
         * dispatches mouse input to screen children, and ListViewWidget
         * merely *renders* list entries without forwarding clicks. Every
         * other list-embedded widget (checkboxes here, all widgets in
         * SoundLooperScreen etc.) is registered via addChild — the cycling
         * button used to be added to the list only, so it was drawn but
         * clicks never reached it and the value could not be changed. */
        addChild(new ClickableWidget(javaCppCommunicationButton));
        listViewWidget.add(TextUtil.translatable(TextCategory.GUI, "config.listview.title.java_cpp_communication"), new MappedWidget(javaCppCommunicationButton));
        /* The per-option description line follows the current selection. */
        listViewWidget.add(new DynamicTextItem(() -> javaCppCommunicationDescription, 12));
    }


    private void addBottomButtons(WidgetSet bottomRowWidget) {
        ButtonWidgetExtension latestLogButton = new ButtonWidgetExtension(0, 0, 0, 20, TextUtil.translatable(TextCategory.GUI, "config.latest_log"), (btn) -> {
            openLatestLog();
        });

        ButtonWidgetExtension crashLogButton = new ButtonWidgetExtension(0, 0, 0, 20, TextUtil.translatable(TextCategory.GUI, "config.crash_log"), (btn) -> {
            openLatestCrashReport();
        });

        ButtonWidgetExtension saveButton = new ButtonWidgetExtension(0, 0, 0, 20, TextUtil.translatable(TextCategory.GUI, "config.save"), (btn) -> {
            onClose2();
        });

        ButtonWidgetExtension discardButton = new ButtonWidgetExtension(0, 0, 0, 20, TextUtil.translatable(TextCategory.GUI, "config.discard"), (btn) -> {
            discardConfig = true;
            onClose2();
        });

        ButtonWidgetExtension resetButton = new ButtonWidgetExtension(0, 0, 0, 20, TextUtil.translatable(TextCategory.GUI, "config.reset"), (btn) -> {
            for(TrackedValue value : JCMClientConfig.INSTANCE.values()) {
                value.setValue(value.getDefaultValue());
            }
            setEntryStateFromClientConfig();
            javaCppCommunication = JCMClientConfig.INSTANCE.scripting.javaCppCommunication.value();
            refreshJavaCppCommunication();
        });

        addChild(new ClickableWidget(latestLogButton));
        addChild(new ClickableWidget(crashLogButton));

        addChild(new ClickableWidget(saveButton));
        addChild(new ClickableWidget(discardButton));
        addChild(new ClickableWidget(resetButton));

        bottomRowWidget.addWidget(latestLogButton);
        bottomRowWidget.addWidget(crashLogButton);
        bottomRowWidget.insertRow();
        bottomRowWidget.addWidget(saveButton);
        bottomRowWidget.addWidget(discardButton);
        bottomRowWidget.addWidget(resetButton);
    }

    @Override
    public void drawBackground(GraphicsHolder graphicsHolder, int mouseX, int mouseY, float tickDelta) {
        double terrainHeight = (getWidthMapped() / 3.75);
        double starSize = Math.max(width, height) * 4;
        float starUVSize = (float) (starSize / 384F);
        double translateY = height * (1 - animationProgress);
        GuiDrawing guiDrawing = new GuiDrawing(graphicsHolder);
        GuiHelper.drawTexture(guiDrawing, TEXTURE_BACKGROUND, 0, 0, width, height);
        graphicsHolder.push();
        graphicsHolder.translate(0, translateY * 0.2f, 0);
        graphicsHolder.translate(getWidthMapped() / 2.0, getHeightMapped() / 2.0, 0);

        float starRot = (System.currentTimeMillis() % STAR_ROTATION_LENGTH) / (float)STAR_ROTATION_LENGTH;
        graphicsHolder.rotateZDegrees(starRot * 360);
        graphicsHolder.translate(-getWidthMapped() / 2.0, -getHeightMapped() / 2.0, 0);
        GuiHelper.drawTexture(guiDrawing, TEXTURE_STAR, 0, 0, starSize, starSize, 0, 0, starUVSize, starUVSize);
        graphicsHolder.pop();

        GuiHelper.drawTexture(guiDrawing, TEXTURE_TERRAIN, 0, translateY + height - terrainHeight, width, terrainHeight);
    }

    @Override
    public void onClose2() {
        if(!closing) {
            if (!discardConfig) {
                // Apply and clear all overriden value (Pending changes)
                for(TrackedValue value : JCMClientConfig.INSTANCE.values()) {
                    if(value.isBeingOverridden()) {
                        value.setValue(value.value());
                        value.removeOverride();
                    }
                }

                JCMScripting.getScriptManager().getClassShutter().setEnabled(!JCMClientConfig.INSTANCE.scripting.disableScriptRestrictions.value());
                MTRContentScripting.getScriptManager().getClassShutter().setEnabled(!JCMClientConfig.INSTANCE.scripting.disableScriptRestrictions.value());

                /* "Java 与 C++ 通信方式": apply the transport switch live.
                   The full native-pipeline reload releases every shm window
                   / JNI buffer of the previous transport and re-creates
                   them with the new one (the same path as F3+T). */
                final NativeChannel.Transport before = NativeChannel.activeTransport();
                com.lx862.jcm.mod.JCMClient.configureNativeTransportFromConfig();
                if (NativeChannel.activeTransport() != before) {
                    com.lx862.jcm.mod.registry.Events.onClientReloadResource();
                }
            } else {
                // Discard all overriden values (pending changes)
                for(TrackedValue value : JCMClientConfig.INSTANCE.values()) {
                    if(value.isBeingOverridden()) {
                        value.removeOverride();
                    }
                }
            }
        }

        super.onClose2();
    }

    public static void openLatestLog() {
        File latestLog = Paths.get(MinecraftClient.getInstance().getRunDirectoryMapped().toString(), "logs", "latest.log").toFile();
        if(latestLog.exists()) {
            Util.getOperatingSystem().open(latestLog);
        }
    }

    public static void openLatestCrashReport() {
        File crashReportDir = Paths.get(MinecraftClient.getInstance().getRunDirectoryMapped().toString(), "crash-reports").toFile();

        if(crashReportDir.exists()) {
            File[] crashReports = crashReportDir.listFiles();
            if(crashReports != null && crashReportDir.length() > 0) {
                SimpleDateFormat crashReportFormat = new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss");

                Arrays.sort(crashReports, (o1, o2) -> {
                    String filename1 = o1.getName().replace("crash-", "").replace("-client", "");
                    String filename2 = o2.getName().replace("crash-", "").replace("-client", "");
                    if(o1 == o2) return 0;

                    try {
                        long ts1 = crashReportFormat.parse(filename1).getTime();
                        long ts2 = crashReportFormat.parse(filename2).getTime();
                        return ts1 > ts2 ? -1 : 1;
                    } catch (ParseException e) {
                        JCMLogger.debug("Cannot compare crash report file name " + filename1 + " <-> " + filename2);
                    }
                    return 1;
                });

                JCMLogger.debug("Latest crash report is: " + crashReports[0].getName());
                Util.getOperatingSystem().open(crashReports[0]);
            }
        }
    }
}
