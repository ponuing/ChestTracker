package red.jackf.chesttracker.mixins.compat.quickshulker;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import red.jackf.chesttracker.impl.compat.mods.QuickShulkerIntegration;

@Pseudo
@Mixin(targets = "net.kyrptonaught.quickshulker.network.OpenShulkerPacket", remap = false)
public abstract class OpenShulkerPacketMixin {
    @Inject(method = "sendOpenPacket(I)V", at = @At("TAIL"), require = 0)
    private static void chesttracker$onQuickOpen(int menuSlot, CallbackInfo ci) {
        QuickShulkerIntegration.onRequest(menuSlot);
    }
}
