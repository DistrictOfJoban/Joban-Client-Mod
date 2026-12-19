package com.lx862.mtrscripting.core.integration;

import com.lx862.jcm.mapping.LoaderImpl;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import org.mtr.mapping.holder.*;

public class PlayerEntityWrapper extends EntityWrapper {
    private final PlayerEntity playerEntity;

    @ApiInternal
    public PlayerEntityWrapper(PlayerEntity player) {
        super(Entity.cast(player));
        this.playerEntity = player;
    }

    public boolean isSpectator() {
        return playerEntity.isSpectator();
    }

    public boolean isCreative() {
        return playerEntity.isCreative();
    }

    public String playerName() {
        return playerEntity.getGameProfile().getName();
    }

    public String displayName() {
        return playerEntity.getDisplayName().getString();
    }

    public float health() {
        return playerEntity.getHealth();
    }

    public float maxHealth() {
        return playerEntity.getMaxHealth();
    }

    public boolean isSneaking() {
        return playerEntity.isSneaking();
    }

    public boolean isSprinting() {
        return playerEntity.isSprinting();
    }

    public boolean isSwimming() {
        return playerEntity.isSwimming();
    }

    public boolean isInLava() {
        return playerEntity.isInLava();
    }

    public boolean isHoldingItem(Identifier id) {
        Item itm = LoaderImpl.getItemFromId(id);
        if(itm == null) return false;
        return playerEntity.isHolding(itm);
    }

    public ItemStackWrapper mainHandItem() {
        return new ItemStackWrapper(playerEntity.getMainHandStack());
    }

    public ItemStackWrapper offHandItem() {
        return new ItemStackWrapper(playerEntity.getOffHandStack());
    }

    public ItemStackWrapper activeItem() {
        ItemStackWrapper mainHandItem = mainHandItem();
        if(!mainHandItem.empty()) return mainHandItem;

        return offHandItem();
    }
}
