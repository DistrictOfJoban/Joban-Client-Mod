package com.lx862.jcm.mixin.mtrscripting;

import org.mtr.mapping.holder.Box;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Yanyang: duck-typed access to MTR's package-private
 * {@code ModelPropertiesPart$PartDetails} — the per-position-definition
 * render record of a door part. The script-driven door animation hook
 * (door_animation_type) needs the doorway box the part was mapped to and
 * whether the position definition is flipped; the class itself is not
 * referenceable from this package, so the part instance is received as an
 * {@code @Coerce Object} by ModelPropertiesPartMixin and cast to this
 * interface (Mixin applies it to the target).
 */
@Mixin(targets = "org.mtr.mod.resource.ModelPropertiesPart$PartDetails", remap = false)
public interface PartDetailsAccessor {
    @Accessor("doorway")
    Box jsblock$doorway();

    @Accessor("flipped")
    boolean jsblock$flipped();
}
