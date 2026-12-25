package red.jackf.chesttracker.mixins.compat.quickshulker;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "net.kyrptonaught.quickshulker.client.ClientUtil", remap = false)
public interface ClientUtilInvoker {
    @Invoker("CheckAndSend")
    static boolean chesttracker$checkAndSend(ItemStack stack, int menuSlot) {
        throw new AssertionError("Mixin not applied");
    }
}
