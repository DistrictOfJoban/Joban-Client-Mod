package com.lx862.mtrscripting.core.integration;

import com.lx862.jcm.mapping.LoaderImpl;
import com.lx862.mtrscripting.core.annotation.ApiInternal;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.holder.ItemStack;

public class ItemStackWrapper {
    private final ItemStack itemStack;
    private final Identifier id;

    @ApiInternal
    public ItemStackWrapper(ItemStack itemStack) {
        this.itemStack = itemStack;
        this.id = LoaderImpl.getIdFromItem(this.itemStack.getItem());
    }

    public String itemId() {
        return id.getNamespace() + ":" + id.getPath();
    }

    public String translationId() {
        return this.itemStack.getTranslationKey();
    }

    public boolean empty() {
        return this.itemStack.isEmpty();
    }

    public int count() {
        return this.itemStack.getCount();
    }

    @Override
    public String toString() {
        return "ItemStackWrapper[id=" + this.id + ", count=" + count() + "]";
    }
}
