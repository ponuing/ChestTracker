package red.jackf.chesttracker.mixins.compat.quickshulker;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import red.jackf.chesttracker.impl.compat.mods.QuickShulkerIntegration;

@Pseudo
@Mixin(targets = "net.kyrptonaught.quickshulker.api.Util", remap = false)
public abstract class QuickShulkerUtilMixin {
    // The hand-use callback opens the menu on the server without an OpenShulkerPacket.
    @Inject(method = "canOpenInHand", at = @At("RETURN"), require = 0)
    private static void chesttracker$onHandUse(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) QuickShulkerIntegration.onHandUse(stack);
    }
}
