package com.lx862.jcm.mod.data.pids.preset.components;

import com.google.gson.JsonObject;
import com.lx862.jcm.mod.data.KVPair;
import com.lx862.jcm.mod.data.pids.preset.PIDSPresetBase;
import com.lx862.jcm.mod.data.pids.preset.components.base.PIDSComponent;
import com.lx862.jcm.mod.data.pids.preset.components.base.TextComponent;
import org.mtr.mapping.holder.Direction;
import org.mtr.mapping.mapper.GraphicsHolder;

public class WeatherTextComponent extends TextComponent {
    private final String sunnyText;
    private final String rainyText;
    private final String thunderstormText;

    public WeatherTextComponent(double x, double y, double width, double height, KVPair additionalParam) {
        super(x, y, width, height, additionalParam);
        this.sunnyText = additionalParam.get("sunnyText", "Sunny");
        this.rainyText = additionalParam.get("rainyText", "Rainy");
        this.thunderstormText = additionalParam.get("thunderstormText", "Thunderstorm");
    }

    @Override
    public void render(GraphicsHolder graphicsHolder, Direction facing, PIDSPresetBase.PIDSDrawContext context) {
        drawText(graphicsHolder, facing, context.world().isThundering() ? thunderstormText : context.world().isRaining() ? rainyText : sunnyText);
    }

    public static PIDSComponent parseComponent(double x, double y, double width, double height, JsonObject jsonObject) {
        return new WeatherTextComponent(x, y, width, height, new KVPair(jsonObject));
    }
}
