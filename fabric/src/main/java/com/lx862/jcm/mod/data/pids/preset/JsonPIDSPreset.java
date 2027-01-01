package com.lx862.jcm.mod.data.pids.preset;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lx862.jcm.mod.Constants;
import com.lx862.jcm.mod.JCMClient;
import com.lx862.jcm.mod.data.KVPair;
import com.lx862.jcm.mod.data.pids.preset.components.*;
import com.lx862.jcm.mod.data.pids.preset.components.base.PIDSComponent;
import com.lx862.jcm.mod.data.pids.preset.components.base.TextComponent;
import com.lx862.jcm.mod.render.RenderHelper;
import com.lx862.jcm.mapping.BatchedTextRenderer;
import com.lx862.jcm.mod.render.text.TextAlignment;
import com.lx862.jcm.mod.data.pids.TextOverflowMode;
import com.lx862.jcm.mod.data.pids.TextTranslationMode;
import org.mtr.core.operation.ArrivalResponse;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.mapping.holder.*;
import org.mtr.mod.data.IGui;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class JsonPIDSPreset extends PIDSPresetBase {
    private static final int PIDS_MARGIN = 7;
    private static final float ARRIVAL_TEXT_SCALE = 1.225F;
    private static final int HEADER_HEIGHT = 9;
    private static final String ICON_WEATHER_SUNNY = Constants.MOD_ID + ":textures/block/pids/weather_sunny.png";
    private static final String ICON_WEATHER_RAINY = Constants.MOD_ID + ":textures/block/pids/weather_rainy.png";
    private static final String ICON_WEATHER_THUNDER = Constants.MOD_ID + ":textures/block/pids/weather_thunder.png";
    private static final String TEXTURE_PLATFORM_CIRCLE = Constants.MOD_ID + ":textures/block/pids/plat_circle.png";
    private final Identifier background;
    private final String fontId;
    private final TextOverflowMode textOverflowMode;
    private final boolean showClock;
    private final boolean showWeather;
    private final boolean topPadding;
    private final boolean hidePlatform;
    private final int textColor;
    private final boolean[] rowHidden;

    public JsonPIDSPreset(String id, @Nullable String name, Identifier thumbnail, List<String> blacklist, Identifier background, @Nullable String fontId, TextOverflowMode textOverflowMode, boolean[] rowHidden, boolean showClock, boolean showWeather, boolean topPadding, boolean builtin, boolean hidePlatform, int textColor) {
        super(id, name, thumbnail, blacklist, false, builtin);
        this.background = background;
        this.showClock = showClock;
        this.showWeather = showWeather;
        this.textColor = textColor;
        this.fontId = fontId == null ? "mtr:mtr" : fontId;
        this.rowHidden = rowHidden;
        this.topPadding = topPadding;
        this.textOverflowMode = textOverflowMode;
        this.hidePlatform = hidePlatform;
    }

    public static JsonPIDSPreset parse(JsonObject rootJsonObject) {
        final String id = rootJsonObject.get("id").getAsString();
        final String name = rootJsonObject.has("name") ? rootJsonObject.get("name").getAsString() : id;
        final Identifier background = rootJsonObject.has("background") ? new Identifier(rootJsonObject.get("background").getAsString()) : null;
        final Identifier thumbnail = rootJsonObject.has("thumbnail") ? new Identifier(rootJsonObject.get("thumbnail").getAsString()) : background;
        final String font = rootJsonObject.has("fonts") ? rootJsonObject.get("fonts").getAsString() : null;
        final TextOverflowMode textOverflowMode = rootJsonObject.has("textOverflowMode") ? TextOverflowMode.valueOf(rootJsonObject.get("textOverflowMode").getAsString()) : TextOverflowMode.STRETCH;
        final boolean builtin = rootJsonObject.has("builtin") && rootJsonObject.get("builtin").getAsBoolean();
        final boolean showWeather = rootJsonObject.has("showWeather") && rootJsonObject.get("showWeather").getAsBoolean();
        final boolean showClock = rootJsonObject.has("showClock") && rootJsonObject.get("showClock").getAsBoolean();
        final boolean topPadding = !rootJsonObject.has("topPadding") ? true : rootJsonObject.get("topPadding").getAsBoolean();
        final boolean hidePlatform = rootJsonObject.has("hidePlatform") && rootJsonObject.get("hidePlatform").getAsBoolean();
        final int textColor = rootJsonObject.has("color") ? (int) Long.parseLong(rootJsonObject.get("color").getAsString(), 16) : ARGB_BLACK;

        if (background == null) throw new IllegalArgumentException("A JSON PIDS Preset must have background set!");
        JCMClient.getMcMetaManager().load(background);

        final boolean[] rowHidden;
        List<String> blackList = new ArrayList<>();

        if (rootJsonObject.has("hideRow")) {
            JsonArray arr = rootJsonObject.getAsJsonArray("hideRow");
            rowHidden = new boolean[arr.size()];
            for (int i = 0; i < arr.size(); i++) {
                rowHidden[i] = arr.get(i).getAsBoolean();
            }
        } else {
            rowHidden = new boolean[]{};
        }

        if (rootJsonObject.has("blacklist")) {
            JsonArray arr = rootJsonObject.getAsJsonArray("blacklist");
            for (int i = 0; i < arr.size(); i++) {
                blackList.add(arr.get(i).getAsString());
            }
        }

        return new JsonPIDSPreset(id, name, thumbnail, blackList, background, font, textOverflowMode, rowHidden, showClock, showWeather, topPadding, builtin, hidePlatform, textColor);
    }

    @Override
    public void draw(PIDSDrawContext context) {
        final int headerHeight = topPadding ? HEADER_HEIGHT : 0;
        final int startX = PIDS_MARGIN;
        final int contentWidth = context.width() - (PIDS_MARGIN * 2);
        final int contentHeight = context.height() - headerHeight - 3;
        StoredMatrixTransformations transformation = context.transformation().copy();

        List<PIDSComponent> components = getComponents(context.arrivals(), context.blockEntity().getCustomMessages(), context.rowHidden(), context.x(), context.y(), contentWidth, contentHeight, context.blockEntity().getRowAmount(), context.blockEntity().platformNumberHidden());
        MainRenderer.scheduleRender(QueuedRenderLayer.TEXT, (graphicsHolderNew, offset) -> {
//            graphicsHolderNew.push(); // Applied with transformation.transform
            transformation.transform(graphicsHolderNew, offset);
            graphicsHolderNew.scale(PIDSPresetBase.BASE_SCALE, PIDSPresetBase.BASE_SCALE, PIDSPresetBase.BASE_SCALE);

            // Draw Background
            graphicsHolderNew.createVertexConsumer(RenderLayer.getText(background));
            RenderHelper.drawTexture(graphicsHolderNew, background, context.x(), context.y(), 0, context.width(), context.height(), context.facing(), ARGB_WHITE, MAX_RENDER_LIGHT);

            graphicsHolderNew.translate(startX, 0, -0.05);

            // Texture
            BatchedTextRenderer.beginBatch(graphicsHolderNew);
            graphicsHolderNew.push();
            for(PIDSComponent component : components) {
                graphicsHolderNew.translate(0, 0, -0.02);
                graphicsHolderNew.push();
                component.render(graphicsHolderNew, context.facing(), context);
                graphicsHolderNew.pop();
            }
            graphicsHolderNew.pop();
            graphicsHolderNew.pop();
            BatchedTextRenderer.endBatch();
        });
    }

    public List<PIDSComponent> getComponents(ObjectArrayList<ArrivalResponse> arrivals, String[] customMessages, boolean[] rowHidden, int x, int y, int screenWidth, int screenHeight, int rows, boolean hidePlatform) {
        List<PIDSComponent> components = new ArrayList<>();

        if(showClock) {
            components.add(new ClockComponent(x + screenWidth, y + 2, screenWidth, 10, TextComponent.of(TextAlignment.RIGHT, TextOverflowMode.STRETCH, fontId, ARGB_WHITE, 0.9)));
        }

        if(showWeather) {
            components.add(new WeatherIconComponent(x, y+0.5, 9, 9, new KVPair()
                    .with("weatherIconSunny", ICON_WEATHER_SUNNY)
                    .with("weatherIconRainy", ICON_WEATHER_RAINY)
                    .with("weatherIconThunder", ICON_WEATHER_THUNDER)));
        }

        boolean platformShown = !hidePlatform && !this.hidePlatform;
        boolean showCar = false;
        int tmpCar = -1;
        for(ArrivalResponse arrival : arrivals) {
            if(tmpCar == -1) {
                tmpCar = arrival.getCarCount();
                continue;
            }

            if(tmpCar != arrival.getCarCount()) {
                showCar = true;
            }
        }

        /* Arrivals */
        int arrivalIndex = 0;
        double rowY = y + (topPadding ? HEADER_HEIGHT : 0) + 4;
        for(int i = 0; i < rows; i++) {
            double totalWidth = screenWidth;
            totalWidth -= PIDS_MARGIN;
            totalWidth -= PIDS_MARGIN;
            totalWidth -= (30 * ARRIVAL_TEXT_SCALE);
            if(platformShown) {
                totalWidth -= (14 * ARRIVAL_TEXT_SCALE);
            }

            /* Both arrays come from the render context / block entity and are
               expected to be sized to `rows`; keep every access bounds-checked
               so a shorter array (3rd-party preset or context) can never crash
               the render thread the way the pre-2.3.3 field lookup did. */
            boolean hidden = rowHidden != null && i < rowHidden.length && rowHidden[i];
            String customMessage = customMessages != null && i < customMessages.length ? customMessages[i] : null;
            boolean canShowArrival = arrivalIndex < arrivals.size() && !hidden;
            boolean haveCustomMessage = customMessage != null && !customMessage.isEmpty();

            if(hidden) {
                if(haveCustomMessage) {
                    components.add(new StaticCustomMessageComponent(x, rowY, screenWidth - (PIDS_MARGIN * 3), 10, TextComponent.of(TextAlignment.LEFT, textOverflowMode, fontId, getTextColor(), ARRIVAL_TEXT_SCALE).with("text", customMessage)));
                }
            } else {
                if(!canShowArrival) {
                    if(haveCustomMessage) {
                        components.add(new StaticCustomMessageComponent(x, rowY, screenWidth - (PIDS_MARGIN * 3), 10, TextComponent.of(TextAlignment.LEFT, textOverflowMode, fontId, getTextColor(), ARRIVAL_TEXT_SCALE).with("text", customMessage)));
                    }
                } else {
                    DestinationMessageComponent destinationMessageComponent = new DestinationMessageComponent(x, rowY, totalWidth, 10, TextComponent.of(TextAlignment.LEFT, textOverflowMode, fontId, textColor, ARRIVAL_TEXT_SCALE).with("arrivalIndex", arrivalIndex).with("customMessageOverride", customMessage));
                    components.add(destinationMessageComponent);

                    ArrivalResponse thisArrival = arrivals.get(arrivalIndex);
                    DestinationMessageComponent.PIDSDisplay destinationDisplay = destinationMessageComponent.getDisplayString(thisArrival);

                    if(!destinationDisplay.isRenderingCustomMessage()) {
                        if (platformShown) {
                            components.add(new ArrivalTextureComponent(screenWidth - (40 * ARRIVAL_TEXT_SCALE), rowY, 10, 10, new KVPair().with("textureId", TEXTURE_PLATFORM_CIRCLE).with("arrivalIndex", arrivalIndex)));
                            components.add(new PlatformComponent(screenWidth - (40 * ARRIVAL_TEXT_SCALE), rowY, 8, 8, fontId, RenderHelper.ARGB_WHITE, 0.85, new KVPair().with("arrivalIndex", arrivalIndex)));
                        }

                        // ETA text cycle should follow destination
                        boolean destinationIsCjk = IGui.isCjk(destinationDisplay.string());
                        TextTranslationMode mode = destinationIsCjk ? TextTranslationMode.CJK : TextTranslationMode.NON_CJK;
                        ArrivalETAComponent eta = new ArrivalETAComponent(screenWidth, rowY, 22 * ARRIVAL_TEXT_SCALE, 20, TextComponent.of(TextAlignment.RIGHT, TextOverflowMode.STRETCH, fontId, textColor, ARRIVAL_TEXT_SCALE)
                                .with("arrivalIndex", arrivalIndex)
                                .with("textTranslationMode", mode.name())
                        );

                        ArrivalCarComponent car = new ArrivalCarComponent(screenWidth, rowY, 22 * ARRIVAL_TEXT_SCALE, 20, TextComponent.of(TextAlignment.RIGHT, TextOverflowMode.STRETCH, fontId, textColor, ARRIVAL_TEXT_SCALE)
                                .with("arrivalIndex", arrivalIndex)
                                .with("textTranslationMode", mode.name())
                        );

                        if(showCar) {
                            components.add(new CycleComponent(new KVPair().with("cycleTime", 80), eta, car));
                        } else {
                            components.add(eta);
                        }
                    }
                }

                arrivalIndex++;
            }

            rowY += (screenHeight / 4.7) * ARRIVAL_TEXT_SCALE;
        }
        return components;
    }

    @Override
    public int getTextColor() {
        return 0xFF000000 | textColor;
    }

    @Override
    public boolean isRowHidden(int row) {
        return row < 0 || row >= rowHidden.length ? false : rowHidden[row];
    }
}
