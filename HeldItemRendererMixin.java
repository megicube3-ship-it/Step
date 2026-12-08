package id.armorpunchjump.mixin;

import id.armorpunchjump.HandVisual;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public abstract class HeldItemRendererMixin {
    @Shadow
    private ItemStack mainHand;
    @Shadow
    private float equipProgressMainHand;
    @Shadow
    private float prevEquipProgressMainHand;

    /** Setelah game memperbarui item tangan tiap tick, timpa dengan item dari urutan visual (kalau aktif). */
    @Inject(method = "updateHeldItems", at = @At("TAIL"))
    private void armorpunchjump$handVisual(CallbackInfo ci) {
        ItemStack show = HandVisual.next();
        if (show != null) {
            this.mainHand = show;
            this.equipProgressMainHand = 1.0F;
            this.prevEquipProgressMainHand = 1.0F;
        }
    }
}
