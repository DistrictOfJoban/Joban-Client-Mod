package com.lx862.mtrscripting.mod.impl.mtr.vehicle;

import com.lx862.jcm.mod.data.DoorAnimationTiming;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import org.mtr.mapping.holder.Box;

/**
 * Yanyang: one door leaf of a vehicle, handed to the script-driven door
 * animation hook (JS: {@code getDoorAnimation(ctx, state, vehicle, door)},
 * C++: {@code VehicleScript::door_animation(ctx, state, vehicle, door, out)}).
 *
 * <p>A "leaf" is one door model part of the vehicle's model as MTR draws it
 * for a given position definition: the part's {@code doorXMultiplier} /
 * {@code doorZMultiplier}, whether the position definition is flipped, and
 * the doorway box MTR mapped the part to. The same leaf is reused for every
 * car of the vehicle, exactly like MTR's own {@code DoorAnimationType} curve
 * is shared by all cars.
 *
 * <p>All getters are Rhino bean properties ({@code door.value},
 * {@code door.signedZMultiplier}, {@code door.state}, ...).
 */
public final class DoorLeaf {
    /* Door phase vocabulary, shared verbatim between JS, the C++ SDK
       (mtr::door_state) and the ABI 17 leaf table (JcmDoorLeafTable.door_state). */
    public static final String STATE_CLOSED = "closed";
    public static final String STATE_OPENING = "opening";
    public static final String STATE_OPEN = "open";
    public static final String STATE_CLOSING = "closing";
    public static final int STATE_CODE_CLOSED = 0;
    public static final int STATE_CODE_OPENING = 1;
    public static final int STATE_CODE_OPEN = 2;
    public static final int STATE_CODE_CLOSING = 3;

    private double xMultiplier;
    private double zMultiplier;
    private boolean flipped;
    private boolean open;
    private double blocked;
    private double value;
    private int stateCode;
    private double elapsedMs;
    private double deltaMs;
    private double doorwayMinX, doorwayMinY, doorwayMinZ;
    private double doorwayMaxX, doorwayMaxY, doorwayMaxZ;
    private double openDurationMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;
    private double closeDurationMs = DoorAnimationTiming.DEFAULT_MOVE_TIME;

    @ApiInternal
    public DoorLeaf() {
    }

    @ApiInternal
    public void set(double xMultiplier, double zMultiplier, boolean flipped, boolean open, double blocked,
                    double value, int stateCode, double elapsedMs, double deltaMs, Box doorway,
                    double openDurationMs, double closeDurationMs) {
        this.openDurationMs = openDurationMs;
        this.closeDurationMs = closeDurationMs;
        this.xMultiplier = xMultiplier;
        this.zMultiplier = zMultiplier;
        this.flipped = flipped;
        this.open = open;
        this.blocked = blocked;
        this.value = value;
        this.stateCode = stateCode;
        this.elapsedMs = elapsedMs;
        this.deltaMs = deltaMs;
        if (doorway != null) {
            this.doorwayMinX = doorway.getMinXMapped();
            this.doorwayMinY = doorway.getMinYMapped();
            this.doorwayMinZ = doorway.getMinZMapped();
            this.doorwayMaxX = doorway.getMaxXMapped();
            this.doorwayMaxY = doorway.getMaxYMapped();
            this.doorwayMaxZ = doorway.getMaxZMapped();
        } else {
            this.doorwayMinX = this.doorwayMinY = this.doorwayMinZ = 0;
            this.doorwayMaxX = this.doorwayMaxY = this.doorwayMaxZ = 0;
        }
    }

    /* ---- identity ---- */

    /** The part's {@code doorXMultiplier} (model properties), raw value. */
    public double getXMultiplier() {
        return xMultiplier;
    }

    /** The part's {@code doorZMultiplier} (model properties), raw value. */
    public double getZMultiplier() {
        return zMultiplier;
    }

    /**
     * {@code xMultiplier} with MTR's sign convention applied:
     * {@code flipped ? -xMultiplier : xMultiplier}. A plug door that opens
     * outwards on the left of the model therefore returns a negative value
     * on flipped position definitions, so a script never has to reason
     * about flipping itself.
     */
    public double getSignedXMultiplier() {
        return flipped ? -xMultiplier : xMultiplier;
    }

    /** {@code zMultiplier} with MTR's sign convention applied ({@code flipped ? -zMultiplier : zMultiplier}). */
    public double getSignedZMultiplier() {
        return flipped ? -zMultiplier : zMultiplier;
    }

    /** Whether the position definition this leaf is drawn for is flipped (MTR rotates the part 180 degrees). */
    public boolean isFlipped() {
        return flipped;
    }

    /* ---- doorway ---- */

    /**
     * Whether MTR considers this leaf's doorway open this frame: the doorway
     * is in MTR's open set (doors commanded open and not blocked shut). When
     * false, MTR draws the leaf at its closed position and the hook is not
     * consulted at all — a script cannot force a door open against MTR.
     */
    public boolean isOpen() {
        return open;
    }

    /**
     * How far the doorway is blocked by an obstacle (MTR's "door width"
     * amount, 0 = unobstructed). MTR never lets a leaf open LESS than this
     * (the door stops at the obstacle), and the host applies the same floor
     * to script-driven offsets.
     */
    public double getBlocked() {
        return blocked;
    }

    /** Model-space doorway box minimum X (pixels). */
    public double getDoorwayMinX() {
        return doorwayMinX;
    }

    public double getDoorwayMinY() {
        return doorwayMinY;
    }

    public double getDoorwayMinZ() {
        return doorwayMinZ;
    }

    public double getDoorwayMaxX() {
        return doorwayMaxX;
    }

    public double getDoorwayMaxY() {
        return doorwayMaxY;
    }

    public double getDoorwayMaxZ() {
        return doorwayMaxZ;
    }

    /* ---- timing ---- */

    /**
     * MTR's own door progress 0..1. MTR ramps it linearly at a fixed rate
     * from the moment the doors are commanded; the hook may use it, or
     * ignore it and drive the animation from {@link #getElapsedMs()} for a
     * custom open/close duration.
     */
    public double getValue() {
        return value;
    }

    /** {@code "closed"} / {@code "opening"} / {@code "open"} / {@code "closing"}. */
    public String getState() {
        switch (stateCode) {
            case STATE_CODE_OPENING: return STATE_OPENING;
            case STATE_CODE_OPEN: return STATE_OPEN;
            case STATE_CODE_CLOSING: return STATE_CLOSING;
            default: return STATE_CLOSED;
        }
    }

    /** 0 closed / 1 opening / 2 open / 3 closing — same codes as the C++ {@code mtr::DoorState}. */
    public int getStateCode() {
        return stateCode;
    }

    /**
     * Milliseconds since the current {@link #getState()} began: since the
     * doors started opening, since they reached fully open, since they
     * started closing, or since they reached fully closed. This is the
     * clock a custom-duration animation should be driven by.
     */
    public double getElapsedMs() {
        return elapsedMs;
    }

    /** Milliseconds since the previous frame of this vehicle. */
    public double getDeltaMs() {
        return deltaMs;
    }

    /**
     * The opening duration declared for this vehicle ({@code door_animation_time.open},
     * default 3200 ms = MTR's rate). This is the single source of truth the
     * client door-value ramp AND the server's departure hold use — drive the
     * opening progress with {@code elapsedMs / openDurationMs} so the visual
     * animation and the timing MTR plans with are the same number.
     */
    public double getOpenDurationMs() {
        return openDurationMs;
    }

    /** The closing duration declared for this vehicle ({@code door_animation_time.close}); the train departs {@code closeDurationMs} + 1000 ms after the close command. */
    public double getCloseDurationMs() {
        return closeDurationMs;
    }
}
