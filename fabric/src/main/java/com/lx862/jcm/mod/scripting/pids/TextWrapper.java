package com.lx862.jcm.mod.scripting.pids;

import com.lx862.jcm.mod.render.text.BatchedTextRenderer;
import com.lx862.jcm.mod.util.TextUtil;
import com.lx862.mtrscripting.mod.util.JSUtil;
import org.mtr.mapping.holder.*;
import org.mtr.mapping.mapper.GraphicsHolder;
import org.mtr.mapping.mapper.TextHelper;
import org.mtr.mod.Init;
import org.mtr.mod.InitClient;
import org.mtr.mod.render.MainRenderer;
import org.mtr.mod.render.QueuedRenderLayer;
import org.mtr.mod.render.StoredMatrixTransformations;

import java.util.ArrayList;
import java.util.List;

import static com.lx862.jcm.mod.render.RenderHelper.ARGB_BLACK;
import static com.lx862.jcm.mod.render.RenderHelper.MAX_RENDER_LIGHT;

public class TextWrapper extends PIDSDrawCall<TextWrapper> {
    private static final Identifier DEFAULT_FONT_ID = new Identifier(Init.MOD_ID, "mtr");
    protected String textContent;
    protected Identifier fontId;
    protected QueuedRenderLayer renderType;
    protected boolean shadow;
    protected boolean styleItalic;
    protected boolean styleBold;
    protected double scale;
    protected int overflowMode;
    protected int alignment;
    protected int color = ARGB_BLACK;
    protected double lineHeight;
    protected double marqueeProgressOverride;
    protected double marqueeDurationOverride;
    protected boolean naturalLight;

    protected TextWrapper() {
        super(100, 25);
        this.alignment = -1;
        this.scale = 1;
        this.lineHeight = 1;
        this.marqueeDurationOverride = -1;
        this.marqueeProgressOverride = -1;
        this.renderType = QueuedRenderLayer.TEXT;
        this.fontId = DEFAULT_FONT_ID;
    }

    public static TextWrapper create() {
        return new TextWrapper();
    }

    public static TextWrapper create(String comment) {
        return create();
    }

    public TextWrapper text(String str) {
        this.textContent = str;
        return this;
    }

    public TextWrapper scale(double i) {
        this.scale = i;
        return this;
    }

    public TextWrapper leftAlign() {
        this.alignment = -1;
        return this;
    }

    public TextWrapper centerAlign() {
        this.alignment = 0;
        return this;
    }

    public TextWrapper rightAlign() {
        this.alignment = 1;
        return this;
    }

    public TextWrapper stretchXY() {
        this.overflowMode = 1;
        return this;
    }

    public TextWrapper scaleXY() {
        this.overflowMode = 2;
        return this;
    }

    public TextWrapper wrapText() {
        this.overflowMode = 3;
        return this;
    }

    public TextWrapper lineHeight(double lineHeightFactor) {
        this.lineHeight = lineHeightFactor;
        return this;
    }

    public TextWrapper marquee() {
        return marquee(-1);
    }

    public TextWrapper marquee(double durationTickOverride) {
        this.overflowMode = 4;
        this.marqueeDurationOverride = durationTickOverride;
        return this;
    }

    public TextWrapper withMarqueeProgress(double marqueeProgressOverride) {
        this.marqueeProgressOverride = marqueeProgressOverride;
        return this;
    }

    public TextWrapper fontMC() {
        this.fontId = null;
        return this;
    }

    public TextWrapper font(String fontId) {
        return font(JSUtil.parseId(fontId));
    }

    public TextWrapper font(Identifier fontId) {
        this.fontId = fontId;
        return this;
    }

    public TextWrapper italic() {
        return italic(true);
    }

    public TextWrapper bold() {
        return bold(true);
    }

    public TextWrapper shadowed() {
        return shadowed(true);
    }

    public TextWrapper naturalLight() {
        return naturalLight(true);
    }

    public TextWrapper italic(boolean bl) {
        this.styleItalic = bl;
        return this;
    }

    public TextWrapper bold(boolean bl) {
        this.styleBold = bl;
        return this;
    }

    public TextWrapper shadowed(boolean bl) {
        this.shadow = bl;
        return this;
    }

    public TextWrapper naturalLight(boolean bl) {
        this.naturalLight = bl;
        return this;
    }

    public TextWrapper color(int color) {
        this.color = 0xFF000000 | color;
        return this;
    }

    public TextWrapper alpha(float alpha) {
        if(alpha < 0 || alpha > 1) throw new IllegalArgumentException("Alpha [" + alpha + "] out of range 0.0 - 1.0!");
        int alphaValue = Math.round(alpha*255);
        this.color = (alphaValue << 24) | (color & 0x00FFFFFF);
        return this;
    }

    public TextWrapper renderType(String renderType) {
        this.renderType = QueuedRenderLayer.valueOf(renderType);
        return this;
    }

    public QueuedRenderLayer getQueuedRenderType() {
        return this.renderType;
    }

    public int measureWidth() {
        if(textContent == null) throw new IllegalStateException("Text is not set!");
        return GraphicsHolder.getTextWidth(getFormattedText(textContent));
    }

    @Override
    public void validate() {
        if(this.textContent == null) throw new IllegalArgumentException("Text must be filled");
    }

    @Override
    public void enqueue(World world, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        MainRenderer.scheduleRender(this.renderType, (graphicsHolderNew, offset) -> {
            run(world, graphicsHolderNew, offset, storedMatrixTransformations, facing, light);
        });
    }

    @Override
    public void run(World world, GraphicsHolder graphicsHolder, Vector3d offset, StoredMatrixTransformations storedMatrixTransformations, Direction facing, int light) {
        final int textLight = this.naturalLight ? light : MAX_RENDER_LIGHT;
//      graphicsHolder.push(); // Applied with storedMatrixTransformations.transform
        storedMatrixTransformations.transform(graphicsHolder, offset);
        graphicsHolder.scale((float)this.scale, (float)this.scale, (float)this.scale);

        List<MutableText> texts = new ArrayList<>();
        final MutableText originalText = getFormattedText(textContent);

        int actualW = GraphicsHolder.getTextWidth(originalText);
        int actualH = 9;

        if(this.overflowMode == 1) { // Stretch XY
            if(actualW > this.w) {
                graphicsHolder.scale((float)(this.w / actualW), 1, 1);
            }
            if(actualH > this.h) {
                graphicsHolder.scale(1, (float)(this.h / actualH), 1);
            }
        } else if(this.overflowMode == 2) { // Scale XY
            double minScale = Math.min(actualW > this.w ? this.w / actualW : 1, actualH > this.h ? this.h / actualH : 1);
            graphicsHolder.translate(0, (this.h - (actualH * minScale)) / 2, 0); // Center it vertically
            graphicsHolder.scale((float)minScale, (float)minScale, 0);
        }

        if(this.overflowMode == 3) { // Wrap Text
            StringBuilder curLine = new StringBuilder();
            int wSoFar = 0;
            for(int i = 0; i < this.textContent.length(); i++) {
                char c = this.textContent.charAt(i);
                wSoFar += GraphicsHolder.getTextWidth(String.valueOf(c));
                if(wSoFar > this.w) {
                    texts.add(getFormattedText(curLine.toString()));
                    curLine = new StringBuilder(String.valueOf(c));
                    wSoFar = 0;
                } else {
                    curLine.append(c);
                }
            }
            if(!curLine.isEmpty()) {
                texts.add(getFormattedText(curLine.toString()));
            }
        } else {
            texts.add(getFormattedText(this.textContent));
        }

        if(this.overflowMode == 4 && actualW > this.w) { // Marquee
            drawMarqueeText(graphicsHolder, texts.get(0).getString(), this.color, this.shadow, textLight, this.marqueeDurationOverride, this.marqueeProgressOverride);
        } else {
            int i = 0;
            for(MutableText text : texts) {
                drawText(graphicsHolder, text, (int)(i*(9*this.lineHeight)), this.color, this.shadow, textLight);
                i++;
            }
        }
        graphicsHolder.pop();
    }

    private void drawText(GraphicsHolder graphicsHolder, MutableText text, int y, int color, boolean shadow, int light) {
        int startX = 0;
        int totalW = GraphicsHolder.getTextWidth(text);
        if(this.alignment == 0) {
            startX -= totalW / 2;
        } else if(this.alignment == 1) {
            startX -= totalW;
        }

        drawText(graphicsHolder, text, startX, y, color, shadow, light);
    }

    private void drawMarqueeText(GraphicsHolder graphicsHolder, String str, int color, boolean shadow, int light, double durationOverride, double progressOverride) {
        int[] textWidths = new int[str.length()];
        /* textWidth accounts for the duration where the text starts to disappear by clipping to the left edge */
        double textWidth = 0;
        for(int i = 0; i < str.length(); i++) {
            String st = String.valueOf(str.charAt(i));
            final MutableText tx = getFormattedText(st);
            textWidths[i] += GraphicsHolder.getTextWidth(tx);
            textWidth += textWidths[i];
        }

        /* + w accounts for the duration where the text starts to appear from the right edge */
        int fullWidth = (int)(textWidth + (int)this.w);
        double cycleDuration = durationOverride != -1 ? (durationOverride * 20) : str.length() * 10;
        double marqueeProgress = progressOverride != -1 ? progressOverride : (InitClient.getGameTick() % cycleDuration) / cycleDuration;

        double wSoFar = w - (fullWidth * marqueeProgress);
        for(int i = 0; i < str.length(); i++) {
            String st = String.valueOf(str.charAt(i));
            final MutableText tx = getFormattedText(st);

            if(wSoFar >= 0 && wSoFar <= this.w) {
                graphicsHolder.push();
                graphicsHolder.translate(wSoFar, 0, 0);
                drawText(graphicsHolder, tx, 0, 0, color, shadow, light);
                graphicsHolder.pop();
            }

            wSoFar += textWidths[i];
        }
    }

    private static void drawText(GraphicsHolder graphicsHolder, MutableText text, int x, int y, int color, boolean shadow, int light) {
        graphicsHolder.push();
        // HACK: Flip it so text shadow would render behind instead of in-front.
        // To be investigated to why this happens by default.
        graphicsHolder.scale(1, 1, -1);
        if(BatchedTextRenderer.batchable()) {
            BatchedTextRenderer.drawText(text, x, y, color, shadow, light);
        } else {
            graphicsHolder.drawText(text, x, y, color, shadow, light);
        }
        graphicsHolder.pop();
    }

    private MutableText getFormattedText(String str) {
        final Style fontStyle;
        if(this.fontId != null) {
            fontStyle = TextUtil.withFontStyle(this.fontId).withBold(this.styleBold).withItalic(this.styleItalic);
        } else {
            fontStyle = Style.getEmptyMapped().withBold(this.styleBold).withItalic(this.styleItalic);
        }

        return TextHelper.setStyle(TextHelper.literal(str), fontStyle);
    }
}
